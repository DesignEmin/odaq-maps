package com.odaq.maps.data.remote

import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqMapsDao
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.cos
import kotlin.math.ln

/**
 * F17: Progressive search emission distinguishing local/streaming results, completion, and network errors.
 */
data class SearchProgressBatch(
    val results: List<PlaceResult>,
    val isComplete: Boolean,
    val hadOnlineError: Boolean = false
)

/**
 * Google Maps-grade automatic multi-engine progressive search repository (zero manual scope buttons):
 * 1. Direct coordinates (instant offline & online)
 * 2. Local Room offline POI index (Turkish-folded & proximity-ordered across multi-city packs)
 * 3. ODAQ Overture Türkiye Places CDN (1.9M+ real Turkish businesses, factories, OSB firms, cafes, shops,
 *    pharmacies, hotels & offices from Meta + Microsoft + TomTom + Amazon open data, CDLA-Permissive-2.0)
 * 4. Server-proxied TomTom Orbis Places & Fuzzy Search (when configured via ODAQ ADMIN)
 * 5. Esri ArcGIS World Geocoder Triple Pass (Suggest+Resolve + Direct Full Address + POI Category + Map Area)
 * 6. Photon (Komoot Elasticsearch OSM autocomplete)
 * 7. Nominatim (Türkiye prioritized + cleaned Turkish address retry + global fallback with extratags)
 * 8. Overpass OSM multi-tag POSIX regex (name/alt_name/brand/operator, 45km metro radius, Turkish-folding)
 * 9. Wikipedia TR/EN Geosearch (landmarks, neighborhoods, districts, universities, hospitals, parks)
 */
class SearchRepository(
    private val httpClient: OkHttpClient,
    private val dao: OdaqMapsDao,
    private val proxyClient: OdaqProxyClient
) {
    private val fastClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val nominatimMutex = Mutex()
    private var lastNominatimCallMs = 0L

    private val searchCache = ConcurrentHashMap<String, Pair<Long, List<PlaceResult>>>()
    private val cacheTtlMs = 4 * 60 * 1000L

    // In-memory LRU-like cache for ODAQ Overture Türkiye prefix shards (instant repeat lookups!)
    private data class OvertureIndexMeta(val shards: Set<String>, val split2: Set<String>)
    @Volatile
    private var overtureMeta: OvertureIndexMeta? = null
    private val overtureMetaMutex = Mutex()
    private val shardCache = ConcurrentHashMap<String, List<String>>()

    fun clearCaches() {
        searchCache.clear()
        shardCache.clear()
    }

    private suspend fun queryLocalOfflinePois(
        trimmed: String,
        distanceAnchor: GeoPoint?,
        limit: Int = 60
    ): List<PlaceResult> {
        val rawLower = trimmed.lowercase(Locale("tr"))
        val foldedLower = foldTurkish(trimmed)
        val entities = if (distanceAnchor != null) {
            val cosLat = cos(Math.toRadians(distanceAnchor.lat))
            dao.searchOfflinePoisNearest(
                queryFolded = foldedLower,
                queryLower = rawLower,
                refLat = distanceAnchor.lat,
                refLon = distanceAnchor.lon,
                cosLatSq = cosLat * cosLat,
                limit = limit
            )
        } else {
            dao.searchOfflinePois(
                queryFolded = foldedLower,
                queryLower = rawLower,
                limit = limit
            )
        }
        return entities
            .distinctBy { it.id }
            .map { entity ->
                PlaceResult(
                    id = entity.id,
                    name = entity.name,
                    address = entity.address,
                    lat = entity.lat,
                    lon = entity.lon,
                    category = entity.category,
                    openingHours = entity.openingHours,
                    phone = entity.phone,
                    website = entity.website,
                    distanceMeters = distanceAnchor?.let { GeoMath.distanceMeters(it.lat, it.lon, entity.lat, entity.lon) },
                    isOffline = true
                )
            }
            .sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
    }

    /**
     * F17: Streams local results immediately, then merges online providers progressively with
     * per-provider timeouts, failure tracking, and stable deduped ranking.
     */
    fun searchProgressive(
        query: String,
        near: GeoPoint?,
        language: AppLanguage,
        isOnline: Boolean,
        mapCenter: GeoPoint? = null
    ): Flow<SearchProgressBatch> = channelFlow {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            send(SearchProgressBatch(emptyList(), isComplete = true))
            return@channelFlow
        }

        val distanceAnchor = near ?: mapCenter
        val biasPoint = near ?: mapCenter

        // 1. Direct coordinate detection (instant offline & online)
        GeoMath.parseCoordinates(trimmed)?.let { coord ->
            val label = if (language == AppLanguage.TURKISH) "Koordinat Konumu" else "Coordinate Location"
            val immediate = PlaceResult(
                id = "coord_${coord.lat}_${coord.lon}",
                name = label,
                address = String.format(Locale.US, "%.5f, %.5f", coord.lat, coord.lon),
                lat = coord.lat,
                lon = coord.lon,
                category = "coordinate",
                distanceMeters = distanceAnchor?.let { GeoMath.distanceMeters(it, coord) },
                isOffline = !isOnline
            )
            send(SearchProgressBatch(listOf(immediate), isComplete = !isOnline))
            if (isOnline) {
                val reverse = withTimeoutOrNull(2500L) { reverseGeocode(coord.lat, coord.lon, language) }
                send(
                    SearchProgressBatch(
                        results = listOf(
                            immediate.copy(
                                name = reverse?.name ?: label,
                                address = reverse?.address ?: immediate.address
                            )
                        ),
                        isComplete = true
                    )
                )
            }
            return@channelFlow
        }

        // 2. Immediate local Room offline POI emission (never blocked by slow/broken online APIs!)
        val offlineMatches = withContext(Dispatchers.IO) {
            queryLocalOfflinePois(trimmed, distanceAnchor, limit = 60)
        }
        if (offlineMatches.isNotEmpty() || !isOnline) {
            send(SearchProgressBatch(offlineMatches, isComplete = !isOnline))
        }
        if (!isOnline) return@channelFlow

        val foldedLower = foldTurkish(trimmed)
        val cacheKey = "${foldedLower}_${biasPoint?.let { "${(it.lat * 20).toInt()}_${(it.lon * 20).toInt()}" } ?: "w"}_${language.code}"
        searchCache[cacheKey]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < cacheTtlMs) {
                val merged = rankAndDedupe(trimmed, distanceAnchor, cached, offlineMatches)
                send(SearchProgressBatch(merged, isComplete = true))
                return@channelFlow
            }
        }

        val queryGeoHint = detectTurkishGeoHint(trimmed)
        val secondaryMapBias = when {
            queryGeoHint != null -> queryGeoHint.center
            near != null && mapCenter != null && GeoMath.distanceMeters(near, mapCenter) > 4_000.0 -> mapCenter
            else -> null
        }

        val mergeMutex = Mutex()
        val accumulatedOnline = ArrayList<PlaceResult>()
        val attemptedCount = AtomicInteger(0)
        val succeededCount = AtomicInteger(0)
        var lastEmitMs = 0L

        suspend fun publishIfUseful(newHits: List<PlaceResult>) {
            if (newHits.isEmpty()) return
            val ranked = mergeMutex.withLock {
                accumulatedOnline.addAll(newHits)
                val now = System.currentTimeMillis()
                if (now - lastEmitMs < 150L) return
                lastEmitMs = now
                rankAndDedupe(trimmed, distanceAnchor, accumulatedOnline.toList(), offlineMatches)
            }
            send(SearchProgressBatch(ranked, isComplete = false))
        }

        // 3. Concurrent providers with strict per-provider timeouts & non-blocking proxy check
        coroutineScope {
            if (trimmed.length >= 2) {
                launch(Dispatchers.IO) {
                    attemptedCount.incrementAndGet()
                    val hits = withTimeoutOrNull(4200L) {
                        runCatching { queryOvertureTurkeyPlaces(trimmed, distanceAnchor, queryGeoHint) }
                            .onSuccess { succeededCount.incrementAndGet() }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                    publishIfUseful(hits)
                }
            }

            launch(Dispatchers.IO) {
                val cfg = withTimeoutOrNull(2200L) { proxyClient.refreshConfig(force = false) }
                if (cfg != null && !cfg.maintenanceMode && cfg.features.orbisSearch) {
                    attemptedCount.incrementAndGet()
                    val hits = withTimeoutOrNull(3200L) {
                        runCatching { queryProxyOrbisSearch(trimmed, queryGeoHint?.center ?: biasPoint, distanceAnchor, language) }
                            .onSuccess { succeededCount.incrementAndGet() }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                    publishIfUseful(hits)
                }
            }

            launch(Dispatchers.IO) {
                attemptedCount.incrementAndGet()
                val hits = withTimeoutOrNull(3800L) {
                    runCatching { queryArcGisTriplePass(trimmed, biasPoint, secondaryMapBias, distanceAnchor) }
                        .onSuccess { succeededCount.incrementAndGet() }
                        .getOrDefault(emptyList())
                }.orEmpty()
                publishIfUseful(hits)
            }

            launch(Dispatchers.IO) {
                attemptedCount.incrementAndGet()
                val hits = withTimeoutOrNull(3000L) {
                    runCatching { queryPhoton(trimmed, queryGeoHint?.center ?: biasPoint, distanceAnchor) }
                        .onSuccess { succeededCount.incrementAndGet() }
                        .getOrDefault(emptyList())
                }.orEmpty()
                publishIfUseful(hits)
            }

            launch(Dispatchers.IO) {
                attemptedCount.incrementAndGet()
                val hits = withTimeoutOrNull(3800L) {
                    runCatching { queryNominatimSmart(trimmed, queryGeoHint?.center ?: biasPoint, distanceAnchor, language) }
                        .onSuccess { succeededCount.incrementAndGet() }
                        .getOrDefault(emptyList())
                }.orEmpty()
                publishIfUseful(hits)
            }

            val overpassCenter = queryGeoHint?.center ?: mapCenter ?: near
            if (trimmed.length >= 3 && overpassCenter != null) {
                launch(Dispatchers.IO) {
                    attemptedCount.incrementAndGet()
                    val hits = withTimeoutOrNull(4000L) {
                        runCatching { queryOverpassByName(trimmed, overpassCenter, distanceAnchor, 45_000) }
                            .onSuccess { succeededCount.incrementAndGet() }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                    publishIfUseful(hits)
                }
            }

            if (trimmed.length >= 3) {
                launch(Dispatchers.IO) {
                    attemptedCount.incrementAndGet()
                    val hits = withTimeoutOrNull(2800L) {
                        runCatching { queryWikipediaGeosearch(trimmed, distanceAnchor, language) }
                            .onSuccess { succeededCount.incrementAndGet() }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                    publishIfUseful(hits)
                }
            }
        }

        val finalRanked = mergeMutex.withLock {
            rankAndDedupe(trimmed, distanceAnchor, accumulatedOnline.toList(), offlineMatches)
        }
        if (finalRanked.isNotEmpty()) {
            searchCache[cacheKey] = System.currentTimeMillis() to finalRanked
        }
        val hadOnlineError = attemptedCount.get() > 0 && succeededCount.get() == 0
        send(SearchProgressBatch(finalRanked, isComplete = true, hadOnlineError = hadOnlineError))
    }

    suspend fun search(
        query: String,
        near: GeoPoint?,
        language: AppLanguage,
        isOnline: Boolean,
        mapCenter: GeoPoint? = null
    ): List<PlaceResult> {
        var latest = emptyList<PlaceResult>()
        searchProgressive(query, near, language, isOnline, mapCenter).collect { batch ->
            latest = batch.results
        }
        return latest
    }

    /**
     * Queries ODAQ's hosted Overture Maps 2026-11 Türkiye Places CDN (1.9M+ real Turkish businesses).
     * Automatically prioritizes business-name tokens over province/district tokens when choosing shards,
     * scans every shard completely (never truncating west-to-east before Ankara/east), and supports
     * Turkish province/district bounding-box + synonym matching (e.g. "kazan" <-> "kahramankazan").
     */
    private suspend fun queryOvertureTurkeyPlaces(
        query: String,
        distanceAnchor: GeoPoint?,
        queryGeoHint: TrGeoHint? = detectTurkishGeoHint(query)
    ): List<PlaceResult> = coroutineScope {
        val meta = loadOvertureIndexMeta() ?: return@coroutineScope emptyList()
        val folded = foldTurkish(query)
        val allTokens = folded.split(" ").filter { it.length >= 2 }
        val coreTokens = allTokens.filter { it !in TR_ADMIN_FILLERS }.ifEmpty { allTokens }
        if (coreTokens.isEmpty()) return@coroutineScope emptyList()

        // Prioritize non-geographic business-name tokens first so "ankara kazan file metal" loads fi/fil + met shards!
        val shardKeys = selectOvertureShardKeys(coreTokens, meta.shards, meta.split2)
        if (shardKeys.isEmpty()) return@coroutineScope emptyList()

        val shardLines = shardKeys.map { key ->
            async { fetchOvertureShard(key) }
        }.awaitAll().flatten()

        if (shardLines.isEmpty()) return@coroutineScope emptyList()

        val businessTokens = coreTokens.filter { it !in TR_GEO_HINTS }
        val geoTokens = coreTokens.filter { it in TR_GEO_HINTS }
        val rankAnchor = queryGeoHint?.center ?: distanceAnchor

        val matched = ArrayList<PlaceResult>(64)
        for (line in shardLines) {
            val cols = line.split('\t')
            if (cols.size < 7) continue
            val name = cols[0]
            val addr = cols[1]
            val lat = cols[5].toDoubleOrNull() ?: continue
            val lon = cols[6].toDoubleOrNull() ?: continue

            val nameFold = foldTurkish(name)
            val hay = "$nameFold ${foldTurkish(addr)}"

            // Every non-geo business token must match text (or Turkish synonym)
            if (businessTokens.isNotEmpty() && !businessTokens.all { tok -> tokenMatchesText(tok, hay) }) {
                continue
            }
            // Every geo token (city/district) matches if EITHER in text/synonym OR coordinates lie inside that region's bbox!
            if (geoTokens.isNotEmpty() && !geoTokens.all { tok ->
                    tokenMatchesText(tok, hay) || (TR_GEO_HINTS[tok]?.contains(lat, lon) == true)
                }
            ) {
                continue
            }

            val cat = cols[2]
            val phone = cols[3].takeIf { it.isNotBlank() }
            val web = cols[4].takeIf { it.isNotBlank() }

            matched.add(
                PlaceResult(
                    id = "ovt_${(lat * 1e5).toInt()}_${(lon * 1e5).toInt()}_${name.hashCode()}",
                    name = name,
                    address = addr,
                    lat = lat,
                    lon = lon,
                    category = cat,
                    phone = phone,
                    website = web,
                    distanceMeters = distanceAnchor?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                    isOffline = false
                )
            )
        }

        // Rank across the ENTIRE scanned shard (no west-to-east truncation!)
        val bizPhrase = businessTokens.joinToString(" ")
        matched.sortedBy { p ->
            val nf = foldTurkish(p.name)
            val exactBonus = when {
                nf == folded || (bizPhrase.isNotEmpty() && nf == bizPhrase) -> -900.0
                nf.startsWith(folded) || (bizPhrase.isNotEmpty() && nf.startsWith(bizPhrase)) -> -650.0
                bizPhrase.isNotEmpty() && nf.contains(bizPhrase) -> -450.0
                else -> 0.0
            }
            val geoBonus = if (queryGeoHint != null && queryGeoHint.contains(p.lat, p.lon)) -550.0 else 0.0
            val distKm = (rankAnchor?.let { GeoMath.distanceMeters(it.lat, it.lon, p.lat, p.lon) } ?: 200_000.0) / 1000.0
            exactBonus + geoBonus + ln(distKm + 1.0) * 65.0
        }.take(40)
    }

    private suspend fun loadOvertureIndexMeta(): OvertureIndexMeta? {
        overtureMeta?.let { return it }
        return overtureMetaMutex.withLock {
            overtureMeta?.let { return@withLock it }
            runCatching {
                val req = Request.Builder()
                    .url("$OVERTURE_CDN_BASE/index.json")
                    .header("User-Agent", BuildConfig.APP_USER_AGENT)
                    .build()
                fastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val shards = root["shards"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }?.toSet().orEmpty()
                    val split2 = root["split2"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }?.toSet().orEmpty()
                    if (shards.isEmpty()) null else OvertureIndexMeta(shards, split2).also { overtureMeta = it }
                }
            }.getOrNull()
        }
    }

    private fun fetchOvertureShard(shardKey: String): List<String> {
        shardCache[shardKey]?.let { return it }
        val lines = runCatching {
            val req = Request.Builder()
                .url("$OVERTURE_CDN_BASE/$shardKey.tsv")
                .header("User-Agent", BuildConfig.APP_USER_AGENT)
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                resp.body?.string().orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
            }
        }.getOrDefault(emptyList())
        if (lines.isNotEmpty()) {
            if (shardCache.size > 24) shardCache.clear()
            shardCache[shardKey] = lines
        }
        return lines
    }

    private fun queryProxyOrbisSearch(
        query: String,
        biasPoint: GeoPoint?,
        distanceAnchor: GeoPoint?,
        language: AppLanguage
    ): List<PlaceResult> {
        val url = proxyClient.getSearchUrl(query, biasPoint?.lat, biasPoint?.lon, language.localeTag)
        val (code, body) = proxyClient.executeGet(url)
        if (code !in 200..299) return emptyList()
        return parseTomTomSearchResults(body, distanceAnchor)
    }

    private fun parseTomTomSearchResults(body: String, distanceAnchor: GeoPoint?): List<PlaceResult> {
        val root = json.parseToJsonElement(body).jsonObject
        val arr = root["results"]?.jsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.jsonObject
            val pos = obj["position"]?.jsonObject ?: return@mapNotNull null
            val lat = pos["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lon = pos["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val poi = obj["poi"]?.jsonObject
            val addr = obj["address"]?.jsonObject
            val name = poi?.get("name")?.jsonPrimitive?.content
                ?: addr?.get("freeformAddress")?.jsonPrimitive?.content
                ?: return@mapNotNull null
            val address = addr?.get("freeformAddress")?.jsonPrimitive?.content.orEmpty()
            val phone = poi?.get("phone")?.jsonPrimitive?.content
            val website = poi?.get("url")?.jsonPrimitive?.content
            val category = poi?.get("categories")?.jsonArray?.firstOrNull()?.jsonPrimitive?.content
                ?: obj["type"]?.jsonPrimitive?.content
                ?: ""
            PlaceResult(
                id = "tt_${obj["id"]?.jsonPrimitive?.content ?: "${lat}_$lon"}",
                name = name,
                address = address,
                lat = lat,
                lon = lon,
                category = category,
                phone = phone,
                website = website,
                distanceMeters = distanceAnchor?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                isOffline = false
            )
        }
    }

    /**
     * Esri ArcGIS World Geocoder Triple Pass (forStorage=false, transient interactive display):
     * Suggest+Resolve + Direct Full Address + POI Category + Map-Center Secondary Pass.
     */
    private suspend fun queryArcGisTriplePass(
        query: String,
        biasPoint: GeoPoint?,
        secondaryMapBias: GeoPoint?,
        distanceAnchor: GeoPoint?
    ): List<PlaceResult> = coroutineScope {
        val useTurkeyFilter = biasPoint == null || isLikelyInTurkey(biasPoint)
        val cleaned = cleanTurkishAddressQuery(query)

        val suggestDef = async {
            runCatching {
                queryArcGisSuggestAndResolve(query, biasPoint, distanceAnchor, useTurkeyFilter)
            }.getOrDefault(emptyList())
        }
        val directAddressDef = async {
            runCatching {
                queryArcGisCandidates(
                    singleLine = query,
                    magicKey = null,
                    biasPoint = biasPoint,
                    distanceAnchor = distanceAnchor,
                    maxLocations = 10,
                    category = null,
                    useTurkeyFilter = useTurkeyFilter
                )
            }.getOrDefault(emptyList())
        }
        val directPoiDef = async {
            runCatching {
                queryArcGisCandidates(
                    singleLine = query,
                    magicKey = null,
                    biasPoint = biasPoint,
                    distanceAnchor = distanceAnchor,
                    maxLocations = 8,
                    category = "POI",
                    useTurkeyFilter = useTurkeyFilter
                )
            }.getOrDefault(emptyList())
        }
        val cleanedDef = async {
            if (cleaned.length >= 3 && cleaned != foldTurkish(query)) {
                runCatching {
                    queryArcGisCandidates(
                        singleLine = cleaned,
                        magicKey = null,
                        biasPoint = biasPoint,
                        distanceAnchor = distanceAnchor,
                        maxLocations = 6,
                        category = null,
                        useTurkeyFilter = useTurkeyFilter
                    )
                }.getOrDefault(emptyList())
            } else emptyList()
        }
        val mapAreaExtraDef = async {
            if (secondaryMapBias != null) {
                runCatching {
                    queryArcGisCandidates(
                        singleLine = query,
                        magicKey = null,
                        biasPoint = secondaryMapBias,
                        distanceAnchor = distanceAnchor,
                        maxLocations = 6,
                        category = "POI",
                        useTurkeyFilter = isLikelyInTurkey(secondaryMapBias)
                    )
                }.getOrDefault(emptyList())
            } else emptyList()
        }

        listOf(suggestDef, directAddressDef, directPoiDef, cleanedDef, mapAreaExtraDef)
            .awaitAll()
            .flatten()
    }

    private suspend fun queryArcGisSuggestAndResolve(
        query: String,
        biasPoint: GeoPoint?,
        distanceAnchor: GeoPoint?,
        useTurkeyFilter: Boolean
    ): List<PlaceResult> = coroutineScope {
        val suggestBuilder = "https://geocode.arcgis.com/arcgis/rest/services/World/GeocodeServer/suggest"
            .toHttpUrl().newBuilder()
            .addQueryParameter("text", query)
            .addQueryParameter("f", "json")
            .addQueryParameter("maxSuggestions", "8")

        if (biasPoint != null) {
            suggestBuilder.addQueryParameter("location", String.format(Locale.US, "%.5f,%.5f", biasPoint.lon, biasPoint.lat))
        }
        if (useTurkeyFilter) {
            suggestBuilder.addQueryParameter("countryCode", "TUR")
        }

        val sugReq = Request.Builder()
            .url(suggestBuilder.build())
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .build()

        val suggestions = fastClient.newCall(sugReq).execute().use { resp ->
            if (!resp.isSuccessful) return@coroutineScope emptyList()
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            root["suggestions"]?.jsonArray.orEmpty()
        }

        if (suggestions.isEmpty()) return@coroutineScope emptyList()

        suggestions.take(8).map { el ->
            async {
                val obj = el.jsonObject
                val text = obj["text"]?.jsonPrimitive?.content ?: return@async emptyList()
                val magicKey = obj["magicKey"]?.jsonPrimitive?.content
                runCatching {
                    queryArcGisCandidates(
                        singleLine = text,
                        magicKey = magicKey,
                        biasPoint = biasPoint,
                        distanceAnchor = distanceAnchor,
                        maxLocations = 1,
                        category = null,
                        useTurkeyFilter = useTurkeyFilter
                    )
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
    }

    private fun queryArcGisCandidates(
        singleLine: String,
        magicKey: String?,
        biasPoint: GeoPoint?,
        distanceAnchor: GeoPoint?,
        maxLocations: Int,
        category: String?,
        useTurkeyFilter: Boolean
    ): List<PlaceResult> {
        val urlBuilder = "https://geocode.arcgis.com/arcgis/rest/services/World/GeocodeServer/findAddressCandidates"
            .toHttpUrl().newBuilder()
            .addQueryParameter("SingleLine", singleLine)
            .addQueryParameter("f", "json")
            .addQueryParameter("forStorage", "false")
            .addQueryParameter("maxLocations", maxLocations.toString())
            .addQueryParameter("outFields", "PlaceName,Place_addr,Type,Phone,URL")

        if (!category.isNullOrBlank()) {
            urlBuilder.addQueryParameter("category", category)
        }
        if (!magicKey.isNullOrBlank()) {
            urlBuilder.addQueryParameter("magicKey", magicKey)
        } else {
            if (biasPoint != null) {
                urlBuilder.addQueryParameter("location", String.format(Locale.US, "%.5f,%.5f", biasPoint.lon, biasPoint.lat))
            }
            if (useTurkeyFilter) {
                urlBuilder.addQueryParameter("countryCode", "TUR")
            }
        }

        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .build()

        fastClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val candidates = root["candidates"]?.jsonArray ?: return emptyList()
            return candidates.mapNotNull { el ->
                val c = el.jsonObject
                val loc = c["location"]?.jsonObject ?: return@mapNotNull null
                val lat = loc["y"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lon = loc["x"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val attrs = c["attributes"]?.jsonObject
                val rawAddr = c["address"]?.jsonPrimitive?.content.orEmpty()
                val placeName = attrs?.get("PlaceName")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: rawAddr.substringBefore(",").ifBlank { singleLine.substringBefore(",") }
                val placeAddr = attrs?.get("Place_addr")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: rawAddr.ifBlank { singleLine }
                val phone = attrs?.get("Phone")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val website = attrs?.get("URL")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val type = attrs?.get("Type")?.jsonPrimitive?.content.orEmpty()

                PlaceResult(
                    id = "ag_${(lat * 1e5).toInt()}_${(lon * 1e5).toInt()}_${placeName.hashCode()}",
                    name = placeName,
                    address = placeAddr,
                    lat = lat,
                    lon = lon,
                    category = type,
                    phone = phone,
                    website = website,
                    distanceMeters = distanceAnchor?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                    isOffline = false
                )
            }
        }
    }

    private fun queryPhoton(
        query: String,
        biasPoint: GeoPoint?,
        distanceAnchor: GeoPoint?
    ): List<PlaceResult> {
        val urlBuilder = "https://photon.komoot.io/api/".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "15")
            .addQueryParameter("lang", "default")
        if (biasPoint != null) {
            urlBuilder.addQueryParameter("lat", String.format(Locale.US, "%.5f", biasPoint.lat))
            urlBuilder.addQueryParameter("lon", String.format(Locale.US, "%.5f", biasPoint.lon))
        }

        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .build()

        fastClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val features = root["features"]?.jsonArray ?: return emptyList()
            return features.mapNotNull { el ->
                val feat = el.jsonObject
                val coords = feat["geometry"]?.jsonObject?.get("coordinates")?.jsonArray ?: return@mapNotNull null
                val lon = coords.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lat = coords.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val props = feat["properties"]?.jsonObject ?: return@mapNotNull null
                val name = props["name"]?.jsonPrimitive?.content
                    ?: props["street"]?.jsonPrimitive?.content
                    ?: return@mapNotNull null
                val address = listOfNotNull(
                    listOfNotNull(
                        props["street"]?.jsonPrimitive?.content,
                        props["housenumber"]?.jsonPrimitive?.content
                    ).joinToString(" ").takeIf { it.isNotBlank() },
                    props["district"]?.jsonPrimitive?.content ?: props["locality"]?.jsonPrimitive?.content,
                    props["city"]?.jsonPrimitive?.content ?: props["county"]?.jsonPrimitive?.content,
                    props["state"]?.jsonPrimitive?.content,
                    props["country"]?.jsonPrimitive?.content
                ).distinct().joinToString(", ")

                PlaceResult(
                    id = "ph_${props["osm_id"]?.jsonPrimitive?.content ?: "${lat}_$lon"}",
                    name = name,
                    address = address,
                    lat = lat,
                    lon = lon,
                    category = props["osm_value"]?.jsonPrimitive?.content.orEmpty(),
                    distanceMeters = distanceAnchor?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                    isOffline = false
                )
            }
        }
    }

    private suspend fun queryNominatimSmart(
        query: String,
        biasPoint: GeoPoint?,
        distanceAnchor: GeoPoint?,
        language: AppLanguage
    ): List<PlaceResult> {
        val inTr = biasPoint == null || isLikelyInTurkey(biasPoint)
        val trResults = queryNominatim(query, biasPoint, distanceAnchor, language, countryCodes = if (inTr) "tr" else null)

        val extra = ArrayList<PlaceResult>()
        val cleaned = cleanTurkishAddressQuery(query)
        if (trResults.size < 3 && cleaned.length >= 3 && cleaned != foldTurkish(query)) {
            extra.addAll(
                queryNominatim(cleaned, biasPoint, distanceAnchor, language, countryCodes = if (inTr) "tr" else null)
            )
        }
        if ((trResults.size + extra.size) < 3 && inTr) {
            extra.addAll(queryNominatim(query, null, distanceAnchor, language, countryCodes = null))
        }
        return trResults + extra
    }

    private suspend fun queryNominatim(
        query: String,
        viewboxCenter: GeoPoint?,
        distanceAnchor: GeoPoint?,
        language: AppLanguage,
        countryCodes: String?
    ): List<PlaceResult> {
        nominatimMutex.withLock {
            val now = System.currentTimeMillis()
            val wait = 1020L - (now - lastNominatimCallMs)
            if (wait > 0) kotlinx.coroutines.delay(wait)
            lastNominatimCallMs = System.currentTimeMillis()
        }

        val urlBuilder = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("addressdetails", "1")
            .addQueryParameter("extratags", "1")
            .addQueryParameter("namedetails", "1")
            .addQueryParameter("limit", "15")
            .addQueryParameter("accept-language", if (language == AppLanguage.TURKISH) "tr,en" else "en,tr")

        if (!countryCodes.isNullOrBlank()) {
            urlBuilder.addQueryParameter("countrycodes", countryCodes)
        }
        if (viewboxCenter != null) {
            val delta = 0.55
            val viewbox = String.format(
                Locale.US,
                "%.4f,%.4f,%.4f,%.4f",
                viewboxCenter.lon - delta,
                viewboxCenter.lat + delta,
                viewboxCenter.lon + delta,
                viewboxCenter.lat - delta
            )
            urlBuilder.addQueryParameter("viewbox", viewbox)
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .header("Accept", "application/json")
            .build()

        fastClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string().orEmpty()
            val array = json.parseToJsonElement(body).jsonArray
            return parseNominatimArray(array, distanceAnchor)
        }
    }

    private fun queryOverpassByName(
        query: String,
        center: GeoPoint,
        distanceAnchor: GeoPoint?,
        radiusMeters: Int
    ): List<PlaceResult> {
        val posixRegex = buildOverpassPosixRegex(query)
        if (posixRegex.isEmpty()) return emptyList()

        val overpassQuery = String.format(
            Locale.US,
            """[out:json][timeout:6];(nwr["name"~"%1${'$'}s",i](around:%2${'$'}d,%3${'$'}.5f,%4${'$'}.5f);nwr["alt_name"~"%1${'$'}s",i](around:%2${'$'}d,%3${'$'}.5f,%4${'$'}.5f);nwr["brand"~"%1${'$'}s",i](around:%2${'$'}d,%3${'$'}.5f,%4${'$'}.5f);nwr["operator"~"%1${'$'}s",i](around:%2${'$'}d,%3${'$'}.5f,%4${'$'}.5f););out center 18;""",
            posixRegex, radiusMeters, center.lat, center.lon
        )

        val endpoints = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
        )
        for (ep in endpoints) {
            val res = runCatching {
                val req = Request.Builder()
                    .url(ep)
                    .header("User-Agent", BuildConfig.APP_USER_AGENT)
                    .post(FormBody.Builder().add("data", overpassQuery).build())
                    .build()
                fastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val raw = resp.body?.string().orEmpty()
                    if (!raw.trimStart().startsWith("{")) return@use null
                    parseOverpassGeneric(raw, distanceAnchor ?: center)
                }
            }.getOrNull()
            if (!res.isNullOrEmpty()) return res
        }
        return emptyList()
    }

    private fun queryWikipediaGeosearch(
        query: String,
        distanceAnchor: GeoPoint?,
        language: AppLanguage
    ): List<PlaceResult> {
        val host = if (language == AppLanguage.TURKISH) "tr.wikipedia.org" else "en.wikipedia.org"
        val url = "https://$host/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("generator", "search")
            .addQueryParameter("gsrsearch", query)
            .addQueryParameter("gsrlimit", "5")
            .addQueryParameter("prop", "coordinates|description")
            .addQueryParameter("format", "json")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .build()

        fastClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val pages = root["query"]?.jsonObject?.get("pages")?.jsonObject ?: return emptyList()
            return pages.values.mapNotNull { el ->
                val page = el.jsonObject
                val coordsArr = page["coordinates"]?.jsonArray ?: return@mapNotNull null
                val c0 = coordsArr.firstOrNull()?.jsonObject ?: return@mapNotNull null
                val lat = c0["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lon = c0["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val title = page["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val desc = page["description"]?.jsonPrimitive?.content.orEmpty()
                val pageId = page["pageid"]?.jsonPrimitive?.content ?: "${lat}_$lon"
                PlaceResult(
                    id = "wk_$pageId",
                    name = title,
                    address = desc.ifBlank { String.format(Locale.US, "%.4f, %.4f", lat, lon) },
                    lat = lat,
                    lon = lon,
                    category = if (language == AppLanguage.TURKISH) "Önemli Yer" else "Landmark",
                    distanceMeters = distanceAnchor?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                    isOffline = false
                )
            }
        }
    }

    private fun parseOverpassGeneric(rawJson: String, anchor: GeoPoint): List<PlaceResult> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val elements = root["elements"]?.jsonArray ?: return emptyList()
        return elements.mapNotNull { elem ->
            val obj = elem.jsonObject
            val tags = obj["tags"]?.jsonObject ?: return@mapNotNull null
            val name = tags["name"]?.jsonPrimitive?.content
                ?: tags["brand"]?.jsonPrimitive?.content
                ?: tags["operator"]?.jsonPrimitive?.content
                ?: return@mapNotNull null
            val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull
                ?: obj["center"]?.jsonObject?.get("lat")?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null
            val lon = obj["lon"]?.jsonPrimitive?.doubleOrNull
                ?: obj["center"]?.jsonObject?.get("lon")?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null
            val street = tags["addr:street"]?.jsonPrimitive?.content
            val house = tags["addr:housenumber"]?.jsonPrimitive?.content
            val address = listOfNotNull(
                listOfNotNull(street, house).joinToString(" ").takeIf { it.isNotBlank() },
                tags["addr:suburb"]?.jsonPrimitive?.content ?: tags["addr:district"]?.jsonPrimitive?.content,
                tags["addr:city"]?.jsonPrimitive?.content ?: tags["addr:province"]?.jsonPrimitive?.content
            ).joinToString(", ").ifBlank {
                String.format(Locale.US, "%.4f, %.4f", lat, lon)
            }
            val cat = tags["shop"]?.jsonPrimitive?.content
                ?: tags["amenity"]?.jsonPrimitive?.content
                ?: tags["industrial"]?.jsonPrimitive?.content
                ?: tags["office"]?.jsonPrimitive?.content
                ?: tags["craft"]?.jsonPrimitive?.content
                ?: ""
            PlaceResult(
                id = "ov_${obj["type"]?.jsonPrimitive?.content}_${obj["id"]?.jsonPrimitive?.content}",
                name = name,
                address = address,
                lat = lat,
                lon = lon,
                category = cat,
                openingHours = tags["opening_hours"]?.jsonPrimitive?.content,
                phone = tags["phone"]?.jsonPrimitive?.content ?: tags["contact:phone"]?.jsonPrimitive?.content,
                website = tags["website"]?.jsonPrimitive?.content ?: tags["contact:website"]?.jsonPrimitive?.content,
                distanceMeters = GeoMath.distanceMeters(anchor.lat, anchor.lon, lat, lon),
                isOffline = false
            )
        }
    }

    suspend fun reverseGeocode(
        lat: Double,
        lon: Double,
        language: AppLanguage
    ): PlaceResult? = withContext(Dispatchers.IO) {
        runCatching {
            nominatimMutex.withLock {
                val now = System.currentTimeMillis()
                val wait = 1020L - (now - lastNominatimCallMs)
                if (wait > 0) kotlinx.coroutines.delay(wait)
                lastNominatimCallMs = System.currentTimeMillis()
            }
            val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
                .addQueryParameter("lat", String.format(Locale.US, "%.6f", lat))
                .addQueryParameter("lon", String.format(Locale.US, "%.6f", lon))
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("extratags", "1")
                .addQueryParameter("accept-language", if (language == AppLanguage.TURKISH) "tr,en" else "en,tr")
                .build()

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", BuildConfig.APP_USER_AGENT)
                .build()

            fastClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val obj = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                parseNominatimObject(obj, GeoPoint(lat, lon))
            }
        }.getOrNull()
    }

    suspend fun searchNearbyCategory(
        category: PoiCategory,
        center: GeoPoint,
        radiusMeters: Int = 4000,
        isOnline: Boolean
    ): List<PlaceResult> = withContext(Dispatchers.IO) {
        val offlinePois = queryLocalOfflinePois(category.osmValue, center, limit = 60)
            .filter { (it.distanceMeters ?: Double.MAX_VALUE) <= radiusMeters * 2.0 }
            .sortedBy { it.distanceMeters ?: Double.MAX_VALUE }

        if (!isOnline) return@withContext offlinePois

        val cacheKey = "cat_${category.name}_${(center.lat * 100).toInt()}_${(center.lon * 100).toInt()}"
        searchCache[cacheKey]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < cacheTtlMs) return@withContext cached
        }

        // Parallel nearby lookup: TomTom Orbis + Overpass + ArcGIS POI for rich instant map pins!
        val combined = coroutineScope {
            val orbisDef = async {
                withTimeoutOrNull(3200L) {
                    val cfg = proxyClient.refreshConfig(force = false)
                    if (!cfg.maintenanceMode && cfg.features.orbisSearch) {
                        runCatching {
                            val url = proxyClient.getNearbyUrl(category.searchQueryTr, center.lat, center.lon, radiusMeters, "tr-TR")
                            val (code, body) = proxyClient.executeGetCancellable(url)
                            if (code in 200..299) parseTomTomSearchResults(body, center) else emptyList()
                        }.getOrDefault(emptyList())
                    } else emptyList()
                }.orEmpty()
            }
            val overpassDef = async {
                withTimeoutOrNull(4500L) {
                    val overpassQuery = String.format(
                        Locale.US,
                        """[out:json][timeout:8];(node["%s"="%s"](around:%d,%.5f,%.5f);way["%s"="%s"](around:%d,%.5f,%.5f););out center 30;""",
                        category.osmKey, category.osmValue, radiusMeters, center.lat, center.lon,
                        category.osmKey, category.osmValue, radiusMeters, center.lat, center.lon
                    )
                    val endpoints = listOf(
                        "https://overpass-api.de/api/interpreter",
                        "https://overpass.kumi.systems/api/interpreter",
                        "https://overpass.private.coffee/api/interpreter"
                    )
                    for (endpoint in endpoints) {
                        val r = runCatching {
                            val req = Request.Builder()
                                .url(endpoint)
                                .header("User-Agent", BuildConfig.APP_USER_AGENT)
                                .post(FormBody.Builder().add("data", overpassQuery).build())
                                .build()
                            fastClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use null
                                val text = resp.body?.string().orEmpty()
                                if (!text.trimStart().startsWith("{")) return@use null
                                parseOverpassPois(text, center, category)
                            }
                        }.getOrNull()
                        if (!r.isNullOrEmpty()) return@withTimeoutOrNull r
                    }
                    emptyList()
                }.orEmpty()
            }
            val arcDef = async {
                runCatching {
                    queryArcGisCandidates(
                        singleLine = category.searchQueryTr,
                        magicKey = null,
                        biasPoint = center,
                        distanceAnchor = center,
                        maxLocations = 15,
                        category = "POI",
                        useTurkeyFilter = isLikelyInTurkey(center)
                    )
                }.getOrDefault(emptyList())
            }
            listOf(orbisDef, overpassDef, arcDef).awaitAll().flatten()
        }

        val deduped = rankAndDedupe(category.trLabel, center, combined, offlinePois)
            .sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
            .take(25)

        if (deduped.isNotEmpty()) {
            searchCache[cacheKey] = System.currentTimeMillis() to deduped
            return@withContext deduped
        }

        val nomFallback = runCatching {
            queryNominatim(category.searchQueryTr, center, center, AppLanguage.TURKISH, "tr")
        }.getOrDefault(emptyList())
        if (nomFallback.isNotEmpty()) nomFallback else offlinePois
    }

    private fun parseOverpassPois(
        rawJson: String,
        center: GeoPoint,
        category: PoiCategory
    ): List<PlaceResult> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val elements = root["elements"]?.jsonArray ?: return emptyList()
        return elements.mapNotNull { elem ->
            val obj = elem.jsonObject
            val tags = obj["tags"]?.jsonObject ?: return@mapNotNull null
            val name = tags["name"]?.jsonPrimitive?.content
                ?: tags["brand"]?.jsonPrimitive?.content
                ?: return@mapNotNull null
            val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull
                ?: obj["center"]?.jsonObject?.get("lat")?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null
            val lon = obj["lon"]?.jsonPrimitive?.doubleOrNull
                ?: obj["center"]?.jsonObject?.get("lon")?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null

            val street = tags["addr:street"]?.jsonPrimitive?.content
            val house = tags["addr:housenumber"]?.jsonPrimitive?.content
            val district = tags["addr:suburb"]?.jsonPrimitive?.content
                ?: tags["addr:district"]?.jsonPrimitive?.content
            val city = tags["addr:city"]?.jsonPrimitive?.content
            val address = listOfNotNull(
                listOfNotNull(street, house).joinToString(" ").takeIf { it.isNotBlank() },
                district,
                city
            ).joinToString(", ").ifBlank {
                String.format(Locale.US, "%.4f, %.4f", lat, lon)
            }

            PlaceResult(
                id = "osm_${obj["type"]?.jsonPrimitive?.content}_${obj["id"]?.jsonPrimitive?.content}",
                name = name,
                address = address,
                lat = lat,
                lon = lon,
                category = category.trLabel,
                openingHours = tags["opening_hours"]?.jsonPrimitive?.content,
                phone = tags["phone"]?.jsonPrimitive?.content ?: tags["contact:phone"]?.jsonPrimitive?.content,
                website = tags["website"]?.jsonPrimitive?.content ?: tags["contact:website"]?.jsonPrimitive?.content,
                distanceMeters = GeoMath.distanceMeters(center.lat, center.lon, lat, lon),
                isOffline = false
            )
        }.sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
    }

    private fun parseNominatimArray(array: JsonArray, near: GeoPoint?): List<PlaceResult> {
        return array.mapNotNull { el -> parseNominatimObject(el.jsonObject, near) }
    }

    private fun parseNominatimObject(obj: JsonObject, near: GeoPoint?): PlaceResult? {
        val lat = obj["lat"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return null
        val lon = obj["lon"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return null
        val displayName = obj["display_name"]?.jsonPrimitive?.content ?: ""
        val rawName = obj["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: displayName.substringBefore(",").ifBlank { String.format(Locale.US, "%.5f, %.5f", lat, lon) }

        val extratags = obj["extratags"] as? JsonObject
        val openingHours = extratags?.get("opening_hours")?.jsonPrimitive?.content
        val phone = extratags?.get("phone")?.jsonPrimitive?.content
            ?: extratags?.get("contact:phone")?.jsonPrimitive?.content
        val website = extratags?.get("website")?.jsonPrimitive?.content
            ?: extratags?.get("contact:website")?.jsonPrimitive?.content
        val category = obj["type"]?.jsonPrimitive?.content
            ?: obj["category"]?.jsonPrimitive?.content
            ?: ""

        return PlaceResult(
            id = "nom_${obj["place_id"]?.jsonPrimitive?.content ?: "${lat}_$lon"}",
            name = rawName,
            address = displayName,
            lat = lat,
            lon = lon,
            category = category,
            openingHours = openingHours,
            phone = phone,
            website = website,
            distanceMeters = near?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
            isOffline = false
        )
    }

    private fun isLikelyInTurkey(pt: GeoPoint): Boolean {
        return pt.lat in 35.5..42.5 && pt.lon in 25.5..45.0
    }

    companion object {
        private const val OVERTURE_CDN_BASE = "https://designemin.github.io/odaq-maps/places-tr"

        data class TrGeoHint(
            val key: String,
            val center: GeoPoint,
            val minLat: Double,
            val maxLat: Double,
            val minLon: Double,
            val maxLon: Double,
            val isDistrict: Boolean = false
        ) {
            fun contains(lat: Double, lon: Double): Boolean =
                lat in minLat..maxLat && lon in minLon..maxLon
        }

        private val TR_ADMIN_FILLERS = setOf(
            "mahallesi", "mahalle", "mah", "mh",
            "caddesi", "cadde", "cad", "cd",
            "sokagi", "sokak", "sok", "sk",
            "bulvari", "bulvar", "blv",
            "no", "kat", "daire"
        )

        private val TR_SYNONYMS: Map<String, Set<String>> = mapOf(
            "kazan" to setOf("kazan", "kahramankazan"),
            "kahramankazan" to setOf("kahramankazan", "kazan"),
            "icel" to setOf("icel", "mersin"),
            "mersin" to setOf("mersin", "icel"),
            "afyon" to setOf("afyon", "afyonkarahisar"),
            "afyonkarahisar" to setOf("afyonkarahisar", "afyon"),
            "urfa" to setOf("urfa", "sanliurfa"),
            "sanliurfa" to setOf("sanliurfa", "urfa"),
            "antep" to setOf("antep", "gaziantep"),
            "gaziantep" to setOf("gaziantep", "antep"),
            "maras" to setOf("maras", "kahramanmaras"),
            "kahramanmaras" to setOf("kahramanmaras", "maras"),
            "izmit" to setOf("izmit", "kocaeli"),
            "adapazari" to setOf("adapazari", "sakarya")
        )

        private fun provinceHint(key: String, lat: Double, lon: Double, spanLat: Double = 0.75, spanLon: Double = 0.95) =
            key to TrGeoHint(key, GeoPoint(lat, lon), lat - spanLat, lat + spanLat, lon - spanLon, lon + spanLon, isDistrict = false)

        private fun districtHint(key: String, lat: Double, lon: Double, spanLat: Double = 0.16, spanLon: Double = 0.22) =
            key to TrGeoHint(key, GeoPoint(lat, lon), lat - spanLat, lat + spanLat, lon - spanLon, lon + spanLon, isDistrict = true)

        val TR_GEO_HINTS: Map<String, TrGeoHint> = mapOf(
            // Key provinces
            provinceHint("ankara", 39.9208, 32.8541, 1.05, 1.45),
            provinceHint("istanbul", 41.0082, 28.9784, 0.55, 0.95),
            provinceHint("izmir", 38.4237, 27.1428, 0.95, 1.05),
            provinceHint("bursa", 40.1885, 29.0610, 0.65, 0.95),
            provinceHint("antalya", 36.8969, 30.7133, 0.85, 1.65),
            provinceHint("adana", 37.0000, 35.3213, 0.85, 0.95),
            provinceHint("konya", 37.8746, 32.4932, 1.25, 1.55),
            provinceHint("gaziantep", 37.0662, 37.3833, 0.65, 0.85),
            provinceHint("antep", 37.0662, 37.3833, 0.65, 0.85),
            provinceHint("mersin", 36.8121, 34.6415, 0.75, 1.45),
            provinceHint("icel", 36.8121, 34.6415, 0.75, 1.45),
            provinceHint("kocaeli", 40.8533, 29.8815, 0.45, 0.75),
            provinceHint("izmit", 40.7654, 29.9408, 0.35, 0.55),
            provinceHint("kayseri", 38.7312, 35.4787, 0.85, 1.15),
            provinceHint("eskisehir", 39.7767, 30.5206, 0.75, 1.05),
            provinceHint("diyarbakir", 37.9144, 40.2306, 0.85, 1.05),
            provinceHint("samsun", 41.2867, 36.3300, 0.65, 1.05),
            provinceHint("denizli", 37.7765, 29.0864, 0.75, 0.95),
            provinceHint("sanliurfa", 37.1591, 38.7969, 0.85, 1.15),
            provinceHint("urfa", 37.1591, 38.7969, 0.85, 1.15),
            provinceHint("sakarya", 40.7569, 30.3781, 0.55, 0.65),
            provinceHint("tekirdag", 40.9833, 27.5167, 0.55, 0.85),
            provinceHint("mugla", 37.2153, 28.3636, 0.85, 1.25),
            provinceHint("aydin", 37.8560, 27.8416, 0.65, 0.95),
            provinceHint("balikesir", 39.6484, 27.8826, 0.85, 1.15),
            provinceHint("manisa", 38.6191, 27.4289, 0.75, 1.15),
            provinceHint("hatay", 36.4018, 36.3498, 0.65, 0.65),
            provinceHint("trabzon", 41.0027, 39.7168, 0.55, 0.75),
            provinceHint("malatya", 38.3552, 38.3095, 0.75, 0.95),
            provinceHint("erzurum", 39.9043, 41.2679, 0.95, 1.15),
            provinceHint("van", 38.4891, 43.4089, 0.95, 0.95),
            provinceHint("kahramanmaras", 37.5858, 36.9371, 0.75, 0.95),
            provinceHint("maras", 37.5858, 36.9371, 0.75, 0.95),
            provinceHint("afyon", 38.7507, 30.5567, 0.75, 0.95),
            provinceHint("afyonkarahisar", 38.7507, 30.5567, 0.75, 0.95),
            provinceHint("sivas", 39.7477, 37.0179, 0.95, 1.25),
            provinceHint("canakkale", 40.1553, 26.4142, 0.75, 0.95),
            provinceHint("bolu", 40.7350, 31.6061, 0.55, 0.75),
            provinceHint("duzce", 40.8438, 31.1565, 0.45, 0.55),
            provinceHint("edirne", 41.6771, 26.5557, 0.65, 0.65),
            provinceHint("kirikkale", 39.8468, 33.5153, 0.45, 0.55),
            provinceHint("aksaray", 38.3687, 34.0370, 0.55, 0.65),
            provinceHint("nevsehir", 38.6244, 34.7239, 0.55, 0.55),
            provinceHint("corum", 40.5506, 34.9556, 0.65, 0.75),
            provinceHint("tokat", 40.3167, 36.5500, 0.65, 0.85),
            provinceHint("ordu", 40.9839, 37.8764, 0.55, 0.75),
            provinceHint("giresun", 40.9128, 38.3895, 0.55, 0.65),
            provinceHint("rize", 41.0201, 40.5234, 0.45, 0.65),
            provinceHint("elazig", 38.6810, 39.2264, 0.55, 0.75),
            provinceHint("mardin", 37.3212, 40.7245, 0.55, 0.85),
            provinceHint("batman", 37.8812, 41.1351, 0.45, 0.55),
            provinceHint("isparta", 37.7648, 30.5566, 0.55, 0.65),
            provinceHint("kutahya", 39.4167, 29.9833, 0.65, 0.75),
            provinceHint("usak", 38.6823, 29.4082, 0.45, 0.55),
            provinceHint("zonguldak", 41.4564, 31.7987, 0.45, 0.55),
            provinceHint("karabuk", 41.2061, 32.6204, 0.45, 0.55),
            provinceHint("yalova", 40.6500, 29.2667, 0.25, 0.35),
            provinceHint("karaman", 37.1759, 33.2287, 0.55, 0.65),
            provinceHint("nigde", 37.9667, 34.6833, 0.55, 0.65),
            provinceHint("yozgat", 39.8181, 34.8147, 0.65, 0.85),
            provinceHint("kastamonu", 41.3887, 33.7827, 0.65, 0.85),
            provinceHint("amasya", 40.6499, 35.8353, 0.45, 0.65),
            provinceHint("cankiri", 40.6013, 33.6134, 0.55, 0.65),

            // Major Ankara districts & industrial zones
            districtHint("kazan", 40.1350, 32.6400, 0.16, 0.20),
            districtHint("kahramankazan", 40.1350, 32.6400, 0.16, 0.20),
            districtHint("etimesgut", 39.9460, 32.6650, 0.12, 0.15),
            districtHint("sincan", 39.9750, 32.5750, 0.14, 0.18),
            districtHint("yenimahalle", 39.9800, 32.7800, 0.12, 0.15),
            districtHint("cankaya", 39.9000, 32.8600, 0.12, 0.15),
            districtHint("kecioren", 40.0000, 32.8600, 0.12, 0.14),
            districtHint("mamak", 39.9250, 32.9300, 0.12, 0.16),
            districtHint("altindag", 39.9650, 32.8900, 0.12, 0.14),
            districtHint("pursaklar", 40.0400, 32.9050, 0.10, 0.14),
            districtHint("golbasi", 39.7850, 32.8050, 0.16, 0.18),
            districtHint("cubuk", 40.2380, 33.0320, 0.16, 0.18),
            districtHint("polatli", 39.5840, 32.1470, 0.20, 0.25),
            districtHint("ostim", 39.9720, 32.7420, 0.06, 0.08),
            districtHint("ivedik", 39.9920, 32.7450, 0.06, 0.08),
            districtHint("eryaman", 39.9810, 32.6180, 0.06, 0.08),
            districtHint("batikent", 39.9690, 32.7250, 0.06, 0.08),
            districtHint("kizilay", 39.9208, 32.8541, 0.05, 0.06),

            // Major Istanbul / Izmir / Bursa / Antalya districts
            districtHint("kadikoy", 40.9900, 29.0290, 0.08, 0.10),
            districtHint("besiktas", 41.0430, 29.0090, 0.07, 0.08),
            districtHint("sisli", 41.0600, 28.9870, 0.07, 0.08),
            districtHint("uskudar", 41.0230, 29.0150, 0.08, 0.10),
            districtHint("umraniye", 41.0160, 29.1240, 0.09, 0.11),
            districtHint("pendik", 40.8780, 29.2330, 0.12, 0.14),
            districtHint("kartal", 40.8900, 29.1900, 0.09, 0.10),
            districtHint("bakirkoy", 40.9800, 28.8720, 0.08, 0.09),
            districtHint("esenyurt", 41.0330, 28.6780, 0.09, 0.10),
            districtHint("basaksehir", 41.0930, 28.8020, 0.10, 0.12),
            districtHint("beylikduzu", 41.0010, 28.6410, 0.08, 0.09),
            districtHint("tuzla", 40.8420, 29.3010, 0.10, 0.12),
            districtHint("gebze", 40.8028, 29.4307, 0.12, 0.14),
            districtHint("bornova", 38.4697, 27.2137, 0.10, 0.12),
            districtHint("karsiyaka", 38.4602, 27.1100, 0.09, 0.10),
            districtHint("konak", 38.4192, 27.1287, 0.08, 0.09),
            districtHint("buca", 38.3880, 27.1750, 0.10, 0.12),
            districtHint("nilufer", 40.2150, 28.9400, 0.12, 0.15),
            districtHint("osmangazi", 40.2000, 29.0600, 0.12, 0.14),
            districtHint("muratpasa", 36.8840, 30.7130, 0.10, 0.12),
            districtHint("konyaalti", 36.8720, 30.6300, 0.10, 0.12)
        )

        fun detectTurkishGeoHint(query: String): TrGeoHint? {
            val tokens = foldTurkish(query).split(" ").filter { it.length >= 2 }
            val hints = tokens.mapNotNull { TR_GEO_HINTS[it] }
            if (hints.isEmpty()) return null
            // Prefer more specific district hint (e.g. "kazan") over province hint ("ankara")
            return hints.firstOrNull { it.isDistrict } ?: hints.first()
        }

        fun tokenMatchesText(token: String, foldedHaystack: String): Boolean {
            if (foldedHaystack.contains(token)) return true
            val syns = TR_SYNONYMS[token] ?: return false
            return syns.any { foldedHaystack.contains(it) }
        }

        fun selectOvertureShardKeys(
            coreTokens: List<String>,
            shards: Set<String>,
            split2: Set<String>
        ): List<String> {
            val businessTokens = coreTokens.filter { it !in TR_GEO_HINTS }
            val geoTokens = coreTokens.filter { it in TR_GEO_HINTS }
            val ordered = if (businessTokens.isNotEmpty()) {
                businessTokens.take(3) + geoTokens.take(1)
            } else {
                geoTokens.take(2)
            }
            return ordered
                .mapNotNull { resolveOvertureShard(it, shards, split2) }
                .distinct()
                .take(3)
        }

        fun foldTurkish(input: String): String {
            val sb = StringBuilder(input.length)
            for (ch in input) {
                when (ch) {
                    'İ', 'I', 'ı', 'i' -> sb.append('i')
                    'Ş', 'ş' -> sb.append('s')
                    'Ğ', 'ğ' -> sb.append('g')
                    'Ç', 'ç' -> sb.append('c')
                    'Ö', 'ö' -> sb.append('o')
                    'Ü', 'ü' -> sb.append('u')
                    'Â', 'â' -> sb.append('a')
                    'Î', 'î' -> sb.append('i')
                    'Û', 'û' -> sb.append('u')
                    else -> sb.append(ch.lowercaseChar())
                }
            }
            return sb.toString()
                .replace(Regex("[^a-z0-9\\s]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun cleanTurkishAddressQuery(input: String): String {
            val tokens = foldTurkish(input).split(" ").filter { it.isNotBlank() && it !in TR_ADMIN_FILLERS }
            return tokens.joinToString(" ")
        }

        fun resolveOvertureShard(token: String, shards: Set<String>, split2: Set<String>): String? {
            val alnum = foldTurkish(token).replace(" ", "")
            if (alnum.length < 2) return null
            val p2 = alnum.substring(0, 2)
            if (p2 in split2) {
                if (alnum.length >= 3) {
                    val p3 = alnum.substring(0, 3)
                    if (p3 in shards) return p3
                }
                val fb2 = "${p2}_"
                if (fb2 in shards) return fb2
            }
            if (p2 in shards) return p2
            val fb1 = "${alnum[0]}_"
            return if (fb1 in shards) fb1 else null
        }

        fun buildOverpassPosixRegex(query: String): String {
            val tokens = foldTurkish(query)
                .split(" ")
                .filter { it.length >= 2 && it !in TR_ADMIN_FILLERS && it !in TR_GEO_HINTS }
                .ifEmpty {
                    foldTurkish(query).split(" ").filter { it.length >= 2 && it !in TR_ADMIN_FILLERS }
                }
                .ifEmpty { foldTurkish(query).split(" ").filter { it.length >= 2 } }
            if (tokens.isEmpty()) return ""
            return tokens.joinToString(".*") { token ->
                buildString {
                    for (ch in token) {
                        when (ch) {
                            'i' -> append("[iIİı]")
                            's' -> append("[sSŞş]")
                            'g' -> append("[gGĞğ]")
                            'c' -> append("[cCÇç]")
                            'o' -> append("[oOÖö]")
                            'u' -> append("[uUÜü]")
                            '.', '^', '$', '*', '+', '?', '(', ')', '[', ']', '{', '}', '|', '\\' -> {
                                append('\\').append(ch)
                            }
                            else -> append(ch)
                        }
                    }
                }
            }
        }

        /**
         * Google Maps-style automatic ranking:
         * Exact & multi-token text relevance + Turkish province/district geo-matching ALWAYS dominate
         * (even nationwide), while equal-relevance results naturally sort closest-first!
         */
        fun rankAndDedupe(
            query: String,
            userOrigin: GeoPoint?,
            primary: List<PlaceResult>,
            secondary: List<PlaceResult>
        ): List<PlaceResult> {
            val qFolded = foldTurkish(query)
            val allTokens = qFolded.split(" ").filter { it.length >= 2 }
            val coreTokens = allTokens.filter { it !in TR_ADMIN_FILLERS }.ifEmpty { allTokens }
            val businessTokens = coreTokens.filter { it !in TR_GEO_HINTS }
            val geoHint = detectTurkishGeoHint(query)
            val bizPhrase = businessTokens.joinToString(" ")

            val deduped = ArrayList<PlaceResult>()
            for (item in (primary + secondary)) {
                val itemFold = foldTurkish(item.name)
                val existingIdx = deduped.indexOfFirst { existing ->
                    val close = GeoMath.distanceMeters(existing.lat, existing.lon, item.lat, item.lon) < 70.0
                    val exFold = foldTurkish(existing.name)
                    val sameName = exFold == itemFold ||
                        (exFold.length >= 3 && itemFold.length >= 3 && (exFold.contains(itemFold) || itemFold.contains(exFold)))
                    close && sameName
                }
                if (existingIdx < 0) {
                    deduped.add(item)
                } else {
                    val cur = deduped[existingIdx]
                    val curRich = (if (cur.phone != null) 2 else 0) + (if (cur.openingHours != null) 2 else 0) + (if (cur.website != null) 1 else 0) + (if (cur.address.length > item.address.length) 1 else 0)
                    val newRich = (if (item.phone != null) 2 else 0) + (if (item.openingHours != null) 2 else 0) + (if (item.website != null) 1 else 0) + (if (item.address.length > cur.address.length) 1 else 0)
                    if (newRich > curRich) deduped[existingIdx] = item
                }
            }

            return deduped.sortedBy { item ->
                val nameFold = foldTurkish(item.name)
                val addrFold = foldTurkish(item.address)
                val combined = "$nameFold $addrFold"

                val exactName = if (nameFold == qFolded || nameFold == coreTokens.joinToString(" ") || (bizPhrase.isNotEmpty() && nameFold == bizPhrase)) -1600.0 else 0.0
                val exactPrefix = if (qFolded.isNotEmpty() && (nameFold.startsWith(qFolded) || (bizPhrase.isNotEmpty() && nameFold.startsWith(bizPhrase)))) -950.0 else 0.0
                val corePhraseInName = if (
                    (coreTokens.size >= 2 && nameFold.contains(coreTokens.joinToString(" "))) ||
                    (businessTokens.size >= 2 && nameFold.contains(bizPhrase))
                ) -900.0 else 0.0

                val nameTokenHits = coreTokens.count { tokenMatchesText(it, nameFold) }
                val combinedTokenHits = coreTokens.count { tok ->
                    tokenMatchesText(tok, combined) || (TR_GEO_HINTS[tok]?.contains(item.lat, item.lon) == true)
                }
                val allCoreMatched = if (coreTokens.isNotEmpty() && combinedTokenHits == coreTokens.size) -850.0 else 0.0
                val geoBoxBonus = if (geoHint != null && geoHint.contains(item.lat, item.lon)) -550.0 else 0.0
                val tokenScore = (nameTokenHits * -350.0) + ((combinedTokenHits - nameTokenHits) * -220.0)
                val richMetaBonus = (if (item.phone != null) -40.0 else 0.0) + (if (item.address.isNotBlank()) -30.0 else 0.0)
                val fillerPenalty = if (nameFold in TR_ADMIN_FILLERS && coreTokens.none { tokenMatchesText(it, nameFold) }) 1500.0 else 0.0
                val zeroCorePenalty = if (coreTokens.isNotEmpty() && combinedTokenHits == 0) 1300.0 else 0.0

                val rankOrigin = geoHint?.center ?: userOrigin
                val distKm = (rankOrigin?.let { GeoMath.distanceMeters(it.lat, it.lon, item.lat, item.lon) } ?: item.distanceMeters ?: 250_000.0) / 1000.0
                val distPenalty = ln(distKm + 1.0) * 85.0

                exactName + exactPrefix + corePhraseInName + allCoreMatched + geoBoxBonus + tokenScore + richMetaBonus + fillerPenalty + zeroCorePenalty + distPenalty
            }.take(30)
        }
    }
}
