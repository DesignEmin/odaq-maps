package com.odaq.maps.data.remote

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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Proxy-backed Live Traffic repository powered by server-side TomTom Orbis Maps Traffic API.
 * - Zero API keys stored on client devices.
 * - Zero fake or stale traffic data ever displayed as live.
 * - F15: Exposes clearCache() for verifiable Full Reset.
 */
class TrafficRepository(
    private val proxyClient: OdaqProxyClient
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val incidentCache = ConcurrentHashMap<String, Pair<Long, List<TrafficIncident>>>()
    private val cacheTtlMs = 2 * 60 * 1000L

    fun getTrafficFlowTileUrl(): String? = proxyClient.getTrafficTileUrlTemplate()

    fun clearCache() {
        incidentCache.clear()
    }

    suspend fun fetchIncidentsForViewport(
        minLat: Double,
        minLon: Double,
        maxLat: Double,
        maxLon: Double,
        language: AppLanguage,
        isOnline: Boolean
    ): TrafficState = withContext(Dispatchers.IO) {
        if (!isOnline) {
            return@withContext TrafficState(
                status = TrafficProviderStatus.OFFLINE,
                statusMessage = if (language == AppLanguage.TURKISH)
                    "Çevrim dışı mod: Canlı trafik güncellenemiyor"
                else
                    "Offline mode: Live traffic cannot be updated"
            )
        }

        val cfg = proxyClient.refreshConfig(force = false)
        if (cfg.maintenanceMode) {
            return@withContext TrafficState(
                status = TrafficProviderStatus.ERROR,
                statusMessage = if (language == AppLanguage.TURKISH)
                    cfg.maintenanceMessageTr.ifBlank { "Sistem bakımda — temel harita aktif" }
                else
                    cfg.maintenanceMessageEn.ifBlank { "Maintenance active — core map enabled" }
            )
        }

        if (!cfg.features.liveTraffic) {
            val status = if (cfg.trafficStatus == "QUOTA_EXCEEDED") {
                TrafficProviderStatus.QUOTA_EXCEEDED
            } else {
                TrafficProviderStatus.NO_API_KEY
            }
            return@withContext TrafficState(
                status = status,
                statusMessage = if (language == AppLanguage.TURKISH)
                    "Temel navigasyon aktif"
                else
                    "Core navigation active"
            )
        }

        val qMinLon = (minLon * 20).toInt() / 20.0
        val qMinLat = (minLat * 20).toInt() / 20.0
        val qMaxLon = ((maxLon * 20).toInt() + 1) / 20.0
        val qMaxLat = ((maxLat * 20).toInt() + 1) / 20.0
        val bbox = String.format(Locale.US, "%.2f,%.2f,%.2f,%.2f", qMinLon, qMinLat, qMaxLon, qMaxLat)
        val cacheKey = "${bbox}_${language.code}"

        incidentCache[cacheKey]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < cacheTtlMs) {
                return@withContext TrafficState(
                    status = TrafficProviderStatus.ACTIVE_TOMTOM,
                    incidents = cached,
                    lastUpdatedMillis = ts,
                    statusMessage = if (language == AppLanguage.TURKISH) "Canlı Trafik Aktif" else "Live Traffic Active"
                )
            }
        }

        val url = proxyClient.getIncidentsUrl(bbox, if (language == AppLanguage.TURKISH) "tr-TR" else "en-GB")
        runCatching {
            val (code, body) = proxyClient.executeGetCancellable(url)
            if (code == 429) {
                return@withContext TrafficState(
                    status = TrafficProviderStatus.QUOTA_EXCEEDED,
                    statusMessage = if (language == AppLanguage.TURKISH)
                        "Canlı trafik yoğunluk nedeniyle geçici duraklatıldı — temel navigasyon aktif"
                    else
                        "Live traffic temporarily paused — core navigation active"
                )
            }
            if (code !in 200..299) {
                return@withContext TrafficState(
                    status = TrafficProviderStatus.ERROR,
                    statusMessage = if (language == AppLanguage.TURKISH) "Temel navigasyon aktif" else "Core navigation active"
                )
            }
            val incidents = parseIncidents(body, language)
            val now = System.currentTimeMillis()
            incidentCache[cacheKey] = now to incidents
            TrafficState(
                status = TrafficProviderStatus.ACTIVE_TOMTOM,
                incidents = incidents,
                lastUpdatedMillis = now,
                statusMessage = if (language == AppLanguage.TURKISH) "Canlı Trafik Aktif" else "Live Traffic Active"
            )
        }.getOrElse {
            TrafficState(
                status = TrafficProviderStatus.ERROR,
                statusMessage = if (language == AppLanguage.TURKISH) "Temel navigasyon aktif" else "Core navigation active"
            )
        }
    }

    private fun parseIncidents(rawJson: String, language: AppLanguage): List<TrafficIncident> {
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
