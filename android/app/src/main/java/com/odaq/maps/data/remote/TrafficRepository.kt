package com.odaq.maps.data.remote

import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqPreferences
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.IncidentType
import com.odaq.maps.data.model.TrafficIncident
import com.odaq.maps.data.model.TrafficProviderStatus
import com.odaq.maps.data.model.TrafficSeverity
import com.odaq.maps.data.model.TrafficState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Real-time Live Traffic integration backed by TomTom Traffic APIs (full Turkey TR/TUR coverage).
 * - Strictly ZERO fabricated/simulated traffic data.
 * - Enforces daily free-tier request cap and caching so the user never auto-upgrades to paid billing.
 * - Gracefully degrades when offline, unconfigured, or quota-reached.
 */
class TrafficRepository(
    private val httpClient: OkHttpClient,
    private val prefs: OdaqPreferences
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val incidentCache = ConcurrentHashMap<String, Pair<Long, List<TrafficIncident>>>()
    private val cacheTtlMs = 3 * 60 * 1000L // 3-minute compliant cache to save free quota

    fun getTrafficFlowTileUrl(): String? {
        val key = prefs.tomTomApiKey
        if (key.isBlank() || !prefs.hasTomTomQuotaRemaining(1)) return null
        // TomTom Raster Flow Tiles (relative0 shows green/orange/red real-time traffic intensity)
        return "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/{z}/{x}/{y}.png?tileSize=256&thickness=5&key=$key"
    }

    suspend fun fetchIncidentsForViewport(
        minLat: Double,
        minLon: Double,
        maxLat: Double,
        maxLon: Double,
        language: AppLanguage,
        isOnline: Boolean
    ): TrafficState = withContext(Dispatchers.IO) {
        val usage = prefs.getDailyTomTomUsage()
        val cap = prefs.dailyTomTomCap

        if (!isOnline) {
            return@withContext TrafficState(
                status = TrafficProviderStatus.OFFLINE,
                dailyRequestsUsed = usage,
                dailyRequestLimit = cap,
                statusMessage = if (language == AppLanguage.TURKISH)
                    "Çevrim dışı mod: Canlı trafik güncellenemiyor"
                else
                    "Offline mode: Live traffic cannot be updated"
            )
        }

        val apiKey = prefs.tomTomApiKey
        if (apiKey.isBlank()) {
            return@withContext TrafficState(
                status = TrafficProviderStatus.NO_API_KEY,
                dailyRequestsUsed = usage,
                dailyRequestLimit = cap,
                statusMessage = if (language == AppLanguage.TURKISH)
                    "Canlı trafik için Ayarlar'dan ücretsiz TomTom API anahtarı ekleyin (kart gerekmez)"
                else
                    "Add a free TomTom API key in Settings for live traffic (no credit card required)"
            )
        }

        if (!prefs.hasTomTomQuotaRemaining(1)) {
            return@withContext TrafficState(
                status = TrafficProviderStatus.QUOTA_EXCEEDED,
                dailyRequestsUsed = usage,
                dailyRequestLimit = cap,
                statusMessage = if (language == AppLanguage.TURKISH)
                    "Günlük ücretsiz trafik kotası doldu — temel navigasyon aktif"
                else
                    "Daily free traffic quota reached — core navigation remains active"
            )
        }

        // Quantize bbox to 0.05 deg grid (~5km) to maximize cache hits & protect free quota
        val qMinLon = (minLon * 20).toInt() / 20.0
        val qMinLat = (minLat * 20).toInt() / 20.0
        val qMaxLon = ((maxLon * 20).toInt() + 1) / 20.0
        val qMaxLat = ((maxLat * 20).toInt() + 1) / 20.0
        val cacheKey = String.format(Locale.US, "%.2f,%.2f,%.2f,%.2f_%s", qMinLon, qMinLat, qMaxLon, qMaxLat, language.code)

        incidentCache[cacheKey]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < cacheTtlMs) {
                return@withContext TrafficState(
                    status = TrafficProviderStatus.ACTIVE_TOMTOM,
                    incidents = cached,
                    lastUpdatedMillis = ts,
                    dailyRequestsUsed = usage,
                    dailyRequestLimit = cap,
                    statusMessage = if (language == AppLanguage.TURKISH) "TomTom Canlı Trafik Aktif" else "TomTom Live Traffic Active"
                )
            }
        }

        val bbox = String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", qMinLon, qMinLat, qMaxLon, qMaxLat)
        val url = "https://api.tomtom.com/traffic/services/5/incidentDetails".toHttpUrl().newBuilder()
            .addQueryParameter("key", apiKey)
            .addQueryParameter("bbox", bbox)
            .addQueryParameter(
                "fields",
                "{incidents{type,geometry{type,coordinates},properties{id,iconCategory,magnitudeOfDelay,events{description},from,to,delay,roadNumbers}}}"
            )
            .addQueryParameter("language", if (language == AppLanguage.TURKISH) "tr-TR" else "en-GB")
            .addQueryParameter("timeValidityFilter", "present")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .build()

        runCatching {
            val newUsage = prefs.incrementTomTomUsage(1)
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 403 || resp.code == 429) {
                    return@withContext TrafficState(
                        status = TrafficProviderStatus.QUOTA_EXCEEDED,
                        dailyRequestsUsed = newUsage,
                        dailyRequestLimit = cap,
                        statusMessage = if (language == AppLanguage.TURKISH)
                            "TomTom API kotası doldu veya anahtar yetkisiz — temel navigasyon aktif"
                        else
                            "TomTom API quota reached or key invalid — core navigation active"
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext TrafficState(
                        status = TrafficProviderStatus.ERROR,
                        dailyRequestsUsed = newUsage,
                        dailyRequestLimit = cap,
                        statusMessage = "HTTP ${resp.code}"
                    )
                }
                val body = resp.body?.string().orEmpty()
                val incidents = parseTomTomIncidents(body, language)
                val now = System.currentTimeMillis()
                incidentCache[cacheKey] = now to incidents
                TrafficState(
                    status = TrafficProviderStatus.ACTIVE_TOMTOM,
                    incidents = incidents,
                    lastUpdatedMillis = now,
                    dailyRequestsUsed = newUsage,
                    dailyRequestLimit = cap,
                    statusMessage = if (language == AppLanguage.TURKISH) "TomTom Canlı Trafik Aktif" else "TomTom Live Traffic Active"
                )
            }
        }.getOrElse { err ->
            TrafficState(
                status = TrafficProviderStatus.ERROR,
                dailyRequestsUsed = prefs.getDailyTomTomUsage(),
                dailyRequestLimit = cap,
                statusMessage = err.message ?: "Traffic network error"
            )
        }
    }

    private fun parseTomTomIncidents(rawJson: String, language: AppLanguage): List<TrafficIncident> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val incidentsArray = root["incidents"]?.jsonArray ?: return emptyList()
        return incidentsArray.mapNotNull { el ->
            val obj = el.jsonObject
            val props = obj["properties"]?.jsonObject ?: return@mapNotNull null
            val geom = obj["geometry"]?.jsonObject ?: return@mapNotNull null
            val coords = extractFirstLatLon(geom["type"]?.jsonPrimitive?.content, geom["coordinates"]?.jsonArray)
                ?: return@mapNotNull null

            val iconCat = props["iconCategory"]?.jsonPrimitive?.intOrNull ?: 0
            val magnitude = props["magnitudeOfDelay"]?.jsonPrimitive?.intOrNull ?: 0
            val delaySec = props["delay"]?.jsonPrimitive?.intOrNull ?: 0
            val from = props["from"]?.jsonPrimitive?.content.orEmpty()
            val to = props["to"]?.jsonPrimitive?.content.orEmpty()
            val road = props["roadNumbers"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content
                ?: from.ifBlank { if (language == AppLanguage.TURKISH) "Yol" else "Road" }
            val eventDesc = props["events"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("description")?.jsonPrimitive?.content.orEmpty()

            val incidentType = when (iconCat) {
                1 -> IncidentType.ACCIDENT
                8 -> IncidentType.ROAD_CLOSED
                9 -> IncidentType.ROAD_WORKS
                6 -> IncidentType.JAM
                else -> IncidentType.HAZARD
            }

            val severity = when {
                incidentType == IncidentType.ROAD_CLOSED -> TrafficSeverity.CLOSED
                magnitude >= 3 -> TrafficSeverity.HEAVY
                magnitude == 2 -> TrafficSeverity.MODERATE
                else -> TrafficSeverity.FREE
            }

            val title = when (incidentType) {
                IncidentType.ACCIDENT -> if (language == AppLanguage.TURKISH) "Trafik Kazası" else "Traffic Accident"
                IncidentType.ROAD_CLOSED -> if (language == AppLanguage.TURKISH) "Yol Kapalı" else "Road Closed"
                IncidentType.ROAD_WORKS -> if (language == AppLanguage.TURKISH) "Yol Çalışması" else "Road Works"
                IncidentType.JAM -> if (language == AppLanguage.TURKISH) "Yoğun Trafik" else "Traffic Jam"
                IncidentType.HAZARD -> if (language == AppLanguage.TURKISH) "Yol Uyarısı" else "Road Hazard"
            }

            val desc = listOf(eventDesc, listOf(from, to).filter { it.isNotBlank() }.joinToString(" → "))
                .filter { it.isNotBlank() }
                .joinToString(" • ")

            TrafficIncident(
                id = props["id"]?.jsonPrimitive?.content ?: "${coords.first}_${coords.second}",
                type = incidentType,
                severity = severity,
                title = title,
                description = desc.ifBlank { title },
                roadName = road,
                delaySeconds = delaySec,
                lat = coords.first,
                lon = coords.second
            )
        }
    }

    private fun extractFirstLatLon(type: String?, coords: JsonArray?): Pair<Double, Double>? {
        if (coords == null || coords.isEmpty()) return null
        return when (type) {
            "Point" -> {
                val lon = coords.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return null
                val lat = coords.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return null
                lat to lon
            }
            "LineString" -> {
                val pt = coords.firstOrNull()?.jsonArray ?: return null
                val lon = pt.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return null
                val lat = pt.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return null
                lat to lon
            }
            else -> null
        }
    }
}
