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
import kotlin.math.ln

/**
 * Google Maps-grade automatic multi-engine parallel search repository (zero manual scope buttons):
 * 1. Direct coordinates (instant offline & online)
 * 2. Local Room offline POI index (Turkish diacritic-tolerant)
 * 3. ODAQ Overture Türkiye Places CDN (1.3M+ real Turkish businesses, factories, OSB firms, cafes, shops,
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
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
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

    suspend fun search(
        query: String,
        near: GeoPoint?,
        language: AppLanguage,
        isOnline: Boolean,
        mapCenter: GeoPoint? = null
    ): List<PlaceResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val distanceAnchor = near ?: mapCenter
        val biasPoint = near ?: mapCenter

        // 1. Direct coordinate detection (instant offline & online)
        GeoMath.parseCoordinates(trimmed)?.let { coord ->
            val label = if (language == AppLanguage.TURKISH) "Koordinat Konumu" else "Coordinate Location"
            val reverse = if (isOnline) reverseGeocode(coord.lat, coord.lon, language) else null
            return@withContext listOf(
                PlaceResult(
                    id = "coord_${coord.lat}_${coord.lon}",
                    name = reverse?.name ?: label,
                    address = reverse?.address ?: String.format(Locale.US, "%.5f, %.5f", coord.lat, coord.lon),
                    lat = coord.lat,
                    lon = coord.lon,
                    category = "coordinate",
                    distanceMeters = distanceAnchor?.let { GeoMath.distanceMeters(it, coord) },
                    isOffline = !isOnline
                )
            )
        }

        // 2. Local offline Room POI index (raw + folded query)
        val rawLower = trimmed.lowercase(Locale("tr"))
        val foldedLower = foldTurkish(trimmed)
        val offlineRaw = dao.searchOfflinePois(rawLower, 15)
        val offlineFolded = if (foldedLower != rawLower) dao.searchOfflinePois(foldedLower, 15) else emptyList()
        val offlineMatches = (offlineRaw + offlineFolded)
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

        if (!isOnline) {
            return@withContext offlineMatches
        }

        val cfg = proxyClient.refreshConfig(force = false)
        val orbisEnabled = !cfg.maintenanceMode && cfg.features.orbisSearch

        val cacheKey = "${foldedLower}_${biasPoint?.let { "${(it.lat * 20).toInt()}_${(it.lon * 20).toInt()}" } ?: "w"}_${language.code}_$orbisEnabled"
        searchCache[cacheKey]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < cacheTtlMs) {
                return@withContext rankAndDedupe(trimmed, distanceAnchor, cached, offlineMatches)
            }
        }

        val secondaryMapBias = if (
            near != null &&
            mapCenter != null &&
            GeoMath.distanceMeters(near, mapCenter) > 4_000.0
        ) mapCenter else null

        // 3. Automatic widest-coverage parallel fan-out (Overture 1.3M+ TR + TomTom Orbis + ArcGIS + Photon + Nominatim + Overpass + Wikipedia)
        val combinedOnline = coroutineScope {
            val overtureDef = async {
                if (trimmed.length >= 2) {
                    withTimeoutOrNull(4200L) {
                        runCatching { queryOvertureTurkeyPlaces(trimmed, distanceAnchor) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                } else emptyList()
            }
            val tomtomDef = async {
                if (orbisEnabled) {
                    runCatching { queryProxyOrbisSearch(trimmed, biasPoint, distanceAnchor, language) }
                        .getOrDefault(emptyList())
                } else emptyList()
            }
            val arcgisDef = async {
                runCatching {
                    queryArcGisTriplePass(trimmed, biasPoint, secondaryMapBias, distanceAnchor)
                }.getOrDefault(emptyList())
            }
            val photonDef = async {
                runCatching { queryPhoton(trimmed, biasPoint, distanceAnchor) }
                    .getOrDefault(emptyList())
            }
            val nominatimDef = async {
                runCatching { queryNominatimSmart(trimmed, biasPoint, distanceAnchor, language) }
                    .getOrDefault(emptyList())
            }
            val overpassDef = async {
                val overpassCenter = mapCenter ?: near
                if (trimmed.length >= 3 && overpassCenter != null) {
                    withTimeoutOrNull(4800L) {
                        runCatching { queryOverpassByName(trimmed, overpassCenter, distanceAnchor, 45_000) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                } else emptyList()
            }
            val wikiDef = async {
                if (trimmed.length >= 3) {
                    withTimeoutOrNull(3200L) {
                        runCatching { queryWikipediaGeosearch(trimmed, distanceAnchor, language) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                } else emptyList()
            }

            listOf(overtureDef, tomtomDef, arcgisDef, photonDef, nominatimDef, overpassDef, wikiDef)
                .awaitAll()
                .flatten()
        }

        val ranked = rankAndDedupe(trimmed, distanceAnchor, combinedOnline, offlineMatches)
        if (ranked.isNotEmpty()) {
            searchCache[cacheKey] = System.currentTimeMillis() to ranked
        }
        ranked
    }

    /**
     * Queries ODAQ's hosted Overture Maps 2026-11 Türkiye Places CDN (1.3M+ real Turkish businesses).
     * Automatically fetches the 1-2 matching prefix shards (gzipped ~40-150 KB over Fastly CDN) and caches in memory.
     */
    private suspend fun queryOvertureTurkeyPlaces(
        query: String,
        distanceAnchor: GeoPoint?
    ): List<PlaceResult> = coroutineScope {
        val meta = loadOvertureIndexMeta() ?: return@coroutineScope emptyList()
        val folded = foldTurkish(query)
        val allTokens = folded.split(" ").filter { it.length >= 2 }
        val coreTokens = allTokens.filter { it !in TR_ADMIN_FILLERS }.ifEmpty { allTokens }
        if (coreTokens.isEmpty()) return@coroutineScope emptyList()

        // Resolve up to 2 unique shards (handles both "kessan metal" and reversed "ankara kessan")
        val shardKeys = coreTokens.take(2)
            .mapNotNull { resolveOvertureShard(it, meta.shards, meta.split2) }
            .distinct()
        if (shardKeys.isEmpty()) return@coroutineScope emptyList()

        val shardLines = shardKeys.map { key ->
            async { fetchOvertureShard(key) }
        }.awaitAll().flatten()

        if (shardLines.isEmpty()) return@coroutineScope emptyList()

        val matched = ArrayList<PlaceResult>(64)
        for (line in shardLines) {
            val cols = line.split('\t')
            if (cols.size < 7) continue
            val name = cols[0]
            val addr = cols[1]
            val nameFold = foldTurkish(name)
            val hay = "$nameFold ${foldTurkish(addr)}"
            if (!coreTokens.all { hay.contains(it) }) continue

            val lat = cols[5].toDoubleOrNull() ?: continue
            val lon = cols[6].toDoubleOrNull() ?: continue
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
            if (matched.size >= 120) break
        }

        // Pre-sort Overture matches by proximity + exactness and return top 30 to merger
        matched.sortedBy { p ->
            val nf = foldTurkish(p.name)
            val exactBonus = if (nf == folded || nf.startsWith(folded)) -500.0 else 0.0
            val distKm = (p.distanceMeters ?: 200_000.0) / 1000.0
            exactBonus + ln(distKm + 1.0) * 65.0
        }.take(30)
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
        val offlinePois = dao.searchOfflinePois(category.osmValue, 25)
            .map {
                PlaceResult(
                    id = it.id,
                    name = it.name,
                    address = it.address,
                    lat = it.lat,
                    lon = it.lon,
                    category = it.category,
                    openingHours = it.openingHours,
                    phone = it.phone,
                    website = it.website,
                    distanceMeters = GeoMath.distanceMeters(center.lat, center.lon, it.lat, it.lon),
                    isOffline = true
                )
            }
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
                val cfg = proxyClient.refreshConfig(force = false)
                if (!cfg.maintenanceMode && cfg.features.orbisSearch) {
                    runCatching {
                        val url = proxyClient.getNearbyUrl(category.searchQueryTr, center.lat, center.lon, radiusMeters, "tr-TR")
                        val (code, body) = proxyClient.executeGet(url)
                        if (code in 200..299) parseTomTomSearchResults(body, center) else emptyList()
                    }.getOrDefault(emptyList())
                } else emptyList()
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

        private val TR_ADMIN_FILLERS = setOf(
            "mahallesi", "mahalle", "mah", "mh",
            "caddesi", "cadde", "cad", "cd",
            "sokagi", "sokak", "sok", "sk",
            "bulvari", "bulvar", "blv",
            "no", "kat", "daire"
        )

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
                .filter { it.length >= 2 && it !in TR_ADMIN_FILLERS }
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
         * Exact & multi-token text relevance ALWAYS dominate (even nationwide), while equal-relevance
         * results (like chain stores or generic terms) naturally sort closest-first!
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

                val exactName = if (nameFold == qFolded || nameFold == coreTokens.joinToString(" ")) -1600.0 else 0.0
                val exactPrefix = if (qFolded.isNotEmpty() && nameFold.startsWith(qFolded)) -950.0 else 0.0
                val corePhraseInName = if (coreTokens.size >= 2 && nameFold.contains(coreTokens.joinToString(" "))) -900.0 else 0.0
                val nameTokenHits = coreTokens.count { nameFold.contains(it) }
                val combinedTokenHits = coreTokens.count { combined.contains(it) }
                val allCoreMatched = if (coreTokens.isNotEmpty() && combinedTokenHits == coreTokens.size) -750.0 else 0.0
                val tokenScore = (nameTokenHits * -350.0) + ((combinedTokenHits - nameTokenHits) * -200.0)
                val richMetaBonus = (if (item.phone != null) -40.0 else 0.0) + (if (item.address.isNotBlank()) -30.0 else 0.0)
                val fillerPenalty = if (nameFold in TR_ADMIN_FILLERS && coreTokens.none { nameFold.contains(it) }) 1500.0 else 0.0
                val zeroCorePenalty = if (coreTokens.isNotEmpty() && combinedTokenHits == 0) 1300.0 else 0.0

                val distKm = (item.distanceMeters ?: userOrigin?.let { GeoMath.distanceMeters(it.lat, it.lon, item.lat, item.lon) } ?: 250_000.0) / 1000.0
                val distPenalty = ln(distKm + 1.0) * 85.0

                exactName + exactPrefix + corePhraseInName + allCoreMatched + tokenScore + richMetaBonus + fillerPenalty + zeroCorePenalty + distPenalty
            }.take(30)
        }
    }
}
