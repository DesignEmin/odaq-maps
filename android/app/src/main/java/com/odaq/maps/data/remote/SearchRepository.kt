package com.odaq.maps.data.remote

import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqMapsDao
import com.odaq.maps.data.local.OdaqPreferences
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
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Multi-engine parallel search repository engineered for rich Türkiye & global POI/address coverage:
 * 1. Direct coordinates (offline & online)
 * 2. Local Room offline POI index
 * 3. TomTom Fuzzy Search v2 (when free TomTom API key is configured — broad commercial Turkish POIs & companies)
 * 4. ArcGIS World Geocoder Suggest + Resolve (forStorage=false, transient interactive display — rich Turkish shops/POIs/addresses)
 * 5. Photon (Elasticsearch prefix/fuzzy autocomplete over OSM)
 * 6. Nominatim (TR-prioritized + global fallback with extratags)
 * 7. Overpass local regex fallback for industrial/OSM business names missed by geocoders
 */
class SearchRepository(
    private val httpClient: OkHttpClient,
    private val dao: OdaqMapsDao,
    private val prefs: OdaqPreferences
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

    suspend fun search(
        query: String,
        near: GeoPoint?,
        language: AppLanguage,
        isOnline: Boolean
    ): List<PlaceResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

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
                    distanceMeters = near?.let { GeoMath.distanceMeters(it, coord) },
                    isOffline = !isOnline
                )
            )
        }

        // 2. Local offline Room POI index
        val offlineMatches = dao.searchOfflinePois(trimmed.lowercase(Locale("tr")), 15).map { entity ->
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
                distanceMeters = near?.let { GeoMath.distanceMeters(it.lat, it.lon, entity.lat, entity.lon) },
                isOffline = true
            )
        }.sortedBy { it.distanceMeters ?: Double.MAX_VALUE }

        if (!isOnline) {
            return@withContext offlineMatches
        }

        val cacheKey = "${trimmed.lowercase(Locale("tr"))}_${near?.let { "${(it.lat * 20).toInt()}_${(it.lon * 20).toInt()}" } ?: "g"}_${language.code}_${prefs.tomTomApiKey.isNotBlank()}"
        searchCache[cacheKey]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < cacheTtlMs) {
                return@withContext mergeAndRank(trimmed, near, cached, offlineMatches)
            }
        }

        // 3. Fan-out parallel multi-engine search
        val combinedOnline = coroutineScope {
            val tomtomDef = async {
                val key = prefs.tomTomApiKey
                if (key.isNotBlank() && prefs.hasTomTomQuotaRemaining(1)) {
                    runCatching { queryTomTomFuzzy(trimmed, near, language, key) }.getOrDefault(emptyList())
                } else emptyList()
            }
            val arcgisDef = async {
                runCatching { queryArcGisSuggestAndResolve(trimmed, near) }.getOrDefault(emptyList())
            }
            val photonDef = async {
                runCatching { queryPhoton(trimmed, near) }.getOrDefault(emptyList())
            }
            val nominatimDef = async {
                runCatching { queryNominatimSmart(trimmed, near, language) }.getOrDefault(emptyList())
            }

            val firstPass = listOf(tomtomDef, arcgisDef, photonDef, nominatimDef).awaitAll().flatten()

            // If multi-word or business query still has few nearby hits, query Overpass local regex (factories/OSB/shops in OSM)
            val overpassExtra = if (trimmed.length >= 3 && firstPass.size < 4 && near != null) {
                runCatching { queryOverpassByName(trimmed, near) }.getOrDefault(emptyList())
            } else emptyList()

            firstPass + overpassExtra
        }

        val ranked = mergeAndRank(trimmed, near, combinedOnline, offlineMatches)
        if (ranked.isNotEmpty()) {
            searchCache[cacheKey] = System.currentTimeMillis() to ranked
        }
        ranked
    }

    /**
     * TomTom Fuzzy Search API v2 (when free TomTom key is entered) — rich Turkish business/industrial/POI directory.
     */
    private fun queryTomTomFuzzy(
        query: String,
        near: GeoPoint?,
        language: AppLanguage,
        apiKey: String
    ): List<PlaceResult> {
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val urlBuilder = "https://api.tomtom.com/search/2/search/$encoded.json".toHttpUrl().newBuilder()
            .addQueryParameter("key", apiKey)
            .addQueryParameter("typeahead", "true")
            .addQueryParameter("limit", "10")
            .addQueryParameter("maxFuzzyLevel", "3")
            .addQueryParameter("language", language.localeTag)

        if (near != null) {
            urlBuilder.addQueryParameter("lat", String.format(Locale.US, "%.5f", near.lat))
            urlBuilder.addQueryParameter("lon", String.format(Locale.US, "%.5f", near.lon))
        }

        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .build()

        prefs.incrementTomTomUsage(1)
        fastClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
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
                    distanceMeters = near?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                    isOffline = false
                )
            }
        }
    }

    /**
     * Esri ArcGIS World Geocoder transient interactive search (forStorage=false, never persisted to offline DB).
     * Excels at Turkish prefix autocomplete & commercial chains/addresses near user's GPS.
     */
    private suspend fun queryArcGisSuggestAndResolve(
        query: String,
        near: GeoPoint?
    ): List<PlaceResult> = coroutineScope {
        val suggestBuilder = "https://geocode.arcgis.com/arcgis/rest/services/World/GeocodeServer/suggest"
            .toHttpUrl().newBuilder()
            .addQueryParameter("text", query)
            .addQueryParameter("f", "json")
            .addQueryParameter("maxSuggestions", "7")

        if (near != null) {
            suggestBuilder.addQueryParameter("location", String.format(Locale.US, "%.5f,%.5f", near.lon, near.lat))
            if (isLikelyInTurkey(near)) {
                suggestBuilder.addQueryParameter("countryCode", "TUR")
            }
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

        if (suggestions.isEmpty()) {
            // Direct candidate fallback if suggest returned empty (e.g. full multi-word query)
            return@coroutineScope queryArcGisCandidates(query, null, near, maxLocations = 6)
        }

        // Resolve top 6 suggestions in parallel using magicKey (forStorage=false by default)
        val resolved = suggestions.take(6).map { el ->
            async {
                val obj = el.jsonObject
                val text = obj["text"]?.jsonPrimitive?.content ?: return@async emptyList()
                val magicKey = obj["magicKey"]?.jsonPrimitive?.content
                runCatching { queryArcGisCandidates(text, magicKey, near, maxLocations = 1) }
                    .getOrDefault(emptyList())
            }
        }.awaitAll().flatten()

        resolved
    }

    private fun queryArcGisCandidates(
        singleLine: String,
        magicKey: String?,
        near: GeoPoint?,
        maxLocations: Int
    ): List<PlaceResult> {
        val urlBuilder = "https://geocode.arcgis.com/arcgis/rest/services/World/GeocodeServer/findAddressCandidates"
            .toHttpUrl().newBuilder()
            .addQueryParameter("SingleLine", singleLine)
            .addQueryParameter("f", "json")
            .addQueryParameter("forStorage", "false")
            .addQueryParameter("maxLocations", maxLocations.toString())
            .addQueryParameter("outFields", "PlaceName,Place_addr,Type,Phone,URL")

        if (!magicKey.isNullOrBlank()) {
            urlBuilder.addQueryParameter("magicKey", magicKey)
        } else if (near != null) {
            urlBuilder.addQueryParameter("location", String.format(Locale.US, "%.5f,%.5f", near.lon, near.lat))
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
                    distanceMeters = near?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                    isOffline = false
                )
            }
        }
    }

    /**
     * Photon (Komoot Elasticsearch OSM autocomplete) — great for prefix & fuzzy OSM search on user phones.
     */
    private fun queryPhoton(query: String, near: GeoPoint?): List<PlaceResult> {
        val urlBuilder = "https://photon.komoot.io/api/".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "10")
        if (near != null) {
            urlBuilder.addQueryParameter("lat", String.format(Locale.US, "%.5f", near.lat))
            urlBuilder.addQueryParameter("lon", String.format(Locale.US, "%.5f", near.lon))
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
                    props["street"]?.jsonPrimitive?.content,
                    props["district"]?.jsonPrimitive?.content,
                    props["city"]?.jsonPrimitive?.content,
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
                    distanceMeters = near?.let { GeoMath.distanceMeters(it.lat, it.lon, lat, lon) },
                    isOffline = false
                )
            }
        }
    }

    /**
     * Nominatim smart dual query: prioritizes Türkiye around user's GPS first, then global if needed.
     */
    private suspend fun queryNominatimSmart(
        query: String,
        near: GeoPoint?,
        language: AppLanguage
    ): List<PlaceResult> {
        val inTr = near == null || isLikelyInTurkey(near)
        val trResults = queryNominatim(query, near, language, countryCodes = if (inTr) "tr" else null)
        if (trResults.size >= 3 || !inTr) return trResults

        // Global fallback (e.g. searching "Londra" or "Paris" from Turkey)
        val global = queryNominatim(query, near, language, countryCodes = null)
        return trResults + global
    }

    private suspend fun queryNominatim(
        query: String,
        near: GeoPoint?,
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
            .addQueryParameter("limit", "10")
            .addQueryParameter("accept-language", if (language == AppLanguage.TURKISH) "tr,en" else "en,tr")

        if (!countryCodes.isNullOrBlank()) {
            urlBuilder.addQueryParameter("countrycodes", countryCodes)
        }
        if (near != null) {
            val delta = 0.45
            val viewbox = String.format(
                Locale.US,
                "%.4f,%.4f,%.4f,%.4f",
                near.lon - delta,
                near.lat + delta,
                near.lon + delta,
                near.lat - delta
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
            return parseNominatimArray(array, near)
        }
    }

    /**
     * Overpass local regex fallback — catches factories, industrial plants, OSB companies, and shops
     * tagged in OSM as building/industrial/office/company that standard geocoders ignore.
     */
    private fun queryOverpassByName(query: String, center: GeoPoint): List<PlaceResult> {
        val safeRegex = Regex.escape(query.trim())
            .replace("\\ ", ".*")
            .replace("\"", "")
        if (safeRegex.length < 3) return emptyList()

        val overpassQuery = String.format(
            Locale.US,
            """[out:json][timeout:8];(nwr["name"~"%s",i](around:25000,%.5f,%.5f););out center 12;""",
            safeRegex, center.lat, center.lon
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
                    parseOverpassGeneric(raw, center)
                }
            }.getOrNull()
            if (!res.isNullOrEmpty()) return res
        }
        return emptyList()
    }

    private fun parseOverpassGeneric(rawJson: String, center: GeoPoint): List<PlaceResult> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val elements = root["elements"]?.jsonArray ?: return emptyList()
        return elements.mapNotNull { elem ->
            val obj = elem.jsonObject
            val tags = obj["tags"]?.jsonObject ?: return@mapNotNull null
            val name = tags["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull
                ?: obj["center"]?.jsonObject?.get("lat")?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null
            val lon = obj["lon"]?.jsonPrimitive?.doubleOrNull
                ?: obj["center"]?.jsonObject?.get("lon")?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null
            val address = listOfNotNull(
                tags["addr:street"]?.jsonPrimitive?.content,
                tags["addr:suburb"]?.jsonPrimitive?.content ?: tags["addr:district"]?.jsonPrimitive?.content,
                tags["addr:city"]?.jsonPrimitive?.content
            ).joinToString(", ").ifBlank {
                String.format(Locale.US, "%.4f, %.4f", lat, lon)
            }
            val cat = tags["shop"]?.jsonPrimitive?.content
                ?: tags["amenity"]?.jsonPrimitive?.content
                ?: tags["industrial"]?.jsonPrimitive?.content
                ?: tags["office"]?.jsonPrimitive?.content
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
                distanceMeters = GeoMath.distanceMeters(center.lat, center.lon, lat, lon),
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
        radiusMeters: Int = 2500,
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

        val overpassQuery = String.format(
            Locale.US,
            """[out:json][timeout:10];(node["%s"="%s"](around:%d,%.5f,%.5f);way["%s"="%s"](around:%d,%.5f,%.5f););out center 30;""",
            category.osmKey, category.osmValue, radiusMeters, center.lat, center.lon,
            category.osmKey, category.osmValue, radiusMeters, center.lat, center.lon
        )

        val endpoints = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
        )

        for (endpoint in endpoints) {
            val result = runCatching {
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

            if (!result.isNullOrEmpty()) {
                searchCache[cacheKey] = System.currentTimeMillis() to result
                return@withContext result
            }
        }

        val nomFallback = runCatching {
            queryNominatim(category.searchQueryTr, center, AppLanguage.TURKISH, "tr")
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

    /**
     * Deduplicates overlapping POIs (< 75m with similar names) and ranks by text relevance + proximity to user GPS.
     */
    private fun mergeAndRank(
        query: String,
        near: GeoPoint?,
        primary: List<PlaceResult>,
        secondary: List<PlaceResult>
    ): List<PlaceResult> {
        val qLower = query.lowercase(Locale("tr"))
        val qTokens = qLower.split(Regex("\\s+")).filter { it.length >= 2 }

        val deduped = ArrayList<PlaceResult>()
        for (item in (primary + secondary)) {
            val isDup = deduped.any { existing ->
                val close = GeoMath.distanceMeters(existing.lat, existing.lon, item.lat, item.lon) < 75.0
                val sameName = existing.name.equals(item.name, ignoreCase = true) ||
                    existing.name.lowercase(Locale("tr")).contains(item.name.lowercase(Locale("tr"))) ||
                    item.name.lowercase(Locale("tr")).contains(existing.name.lowercase(Locale("tr")))
                close && sameName
            }
            if (!isDup) deduped.add(item)
        }

        return deduped.sortedBy { item ->
            val nameLow = item.name.lowercase(Locale("tr"))
            val addrLow = item.address.lowercase(Locale("tr"))
            val exactPrefix = if (nameLow.startsWith(qLower)) -1000.0 else 0.0
            val tokenScore = qTokens.count { nameLow.contains(it) || addrLow.contains(it) } * -250.0
            val distKm = (item.distanceMeters ?: near?.let { GeoMath.distanceMeters(it.lat, it.lon, item.lat, item.lon) } ?: 500_000.0) / 1000.0
            val distPenalty = kotlin.math.ln(distKm + 1.0) * 120.0
            exactPrefix + tokenScore + distPenalty
        }.take(20)
    }
}
