package com.odaq.maps.data.remote

import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqMapsDao
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.Dispatchers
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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class SearchRepository(
    private val httpClient: OkHttpClient,
    private val dao: OdaqMapsDao
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val nominatimMutex = Mutex()
    private var lastNominatimCallMs = 0L

    private val searchCache = ConcurrentHashMap<String, Pair<Long, List<PlaceResult>>>()
    private val cacheTtlMs = 5 * 60 * 1000L // 5-minute compliant cache

    suspend fun search(
        query: String,
        near: GeoPoint?,
        language: AppLanguage,
        isOnline: Boolean
    ): List<PlaceResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        // 1. Direct coordinate detection (works 100% offline & online)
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

        // 2. Always query offline local Room POI index first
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

        // 3. Check in-memory cache
        val cacheKey = "${trimmed.lowercase(Locale("tr"))}_${near?.let { "${(it.lat * 10).toInt()}_${(it.lon * 10).toInt()}" } ?: "global"}_${language.code}"
        searchCache[cacheKey]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < cacheTtlMs) {
                return@withContext mergeResults(cached, offlineMatches)
            }
        }

        // 4. Online Nominatim search (polite rate limiting, real OSM data with extratags)
        val onlineResults = runCatching {
            queryNominatim(trimmed, near, language)
        }.getOrDefault(emptyList())

        if (onlineResults.isNotEmpty()) {
            searchCache[cacheKey] = System.currentTimeMillis() to onlineResults
        }

        mergeResults(onlineResults, offlineMatches)
    }

    private suspend fun queryNominatim(
        query: String,
        near: GeoPoint?,
        language: AppLanguage
    ): List<PlaceResult> {
        nominatimMutex.withLock {
            val now = System.currentTimeMillis()
            val wait = 1050L - (now - lastNominatimCallMs)
            if (wait > 0) kotlinx.coroutines.delay(wait)
            lastNominatimCallMs = System.currentTimeMillis()
        }

        val urlBuilder = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("addressdetails", "1")
            .addQueryParameter("extratags", "1")
            .addQueryParameter("namedetails", "1")
            .addQueryParameter("limit", "12")
            .addQueryParameter("accept-language", if (language == AppLanguage.TURKISH) "tr,en" else "en,tr")

        if (near != null) {
            val delta = 0.65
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

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string().orEmpty()
            val array = json.parseToJsonElement(body).jsonArray
            return parseNominatimArray(array, near)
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
                val wait = 1050L - (now - lastNominatimCallMs)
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

            httpClient.newCall(request).execute().use { response ->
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
        // Offline search in downloaded POIs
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
            """[out:json][timeout:12];(node["%s"="%s"](around:%d,%.5f,%.5f);way["%s"="%s"](around:%d,%.5f,%.5f););out center 30;""",
            category.osmKey, category.osmValue, radiusMeters, center.lat, center.lon,
            category.osmKey, category.osmValue, radiusMeters, center.lat, center.lon
        )

        val endpoints = listOf(
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass-api.de/api/interpreter"
        )

        for (endpoint in endpoints) {
            val result = runCatching {
                val req = Request.Builder()
                    .url(endpoint)
                    .header("User-Agent", BuildConfig.APP_USER_AGENT)
                    .post(FormBody.Builder().add("data", overpassQuery).build())
                    .build()
                httpClient.newCall(req).execute().use { resp ->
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

        // Fallback to Nominatim bounded search if Overpass is busy
        val nomFallback = runCatching {
            queryNominatim(category.searchQueryTr, center, AppLanguage.TURKISH)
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
                phone = tags["phone"]?.jsonPrimitive?.content
                    ?: tags["contact:phone"]?.jsonPrimitive?.content,
                website = tags["website"]?.jsonPrimitive?.content
                    ?: tags["contact:website"]?.jsonPrimitive?.content,
                distanceMeters = GeoMath.distanceMeters(center.lat, center.lon, lat, lon),
                isOffline = false
            )
        }.sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
    }

    private fun parseNominatimArray(array: JsonArray, near: GeoPoint?): List<PlaceResult> {
        return array.mapNotNull { el ->
            parseNominatimObject(el.jsonObject, near)
        }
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

    private fun mergeResults(primary: List<PlaceResult>, secondary: List<PlaceResult>): List<PlaceResult> {
        val result = ArrayList<PlaceResult>(primary.size + secondary.size)
        result.addAll(primary)
        for (item in secondary) {
            val duplicate = result.any {
                GeoMath.distanceMeters(it.lat, it.lon, item.lat, item.lon) < 40.0 &&
                    it.name.equals(item.name, ignoreCase = true)
            }
            if (!duplicate) result.add(item)
        }
        return result
    }
}
