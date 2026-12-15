package com.odaq.maps.data.offline

import android.content.Context
import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqMapsDao
import com.odaq.maps.data.local.OfflinePoiEntity
import com.odaq.maps.data.local.OfflineRegionMetaEntity
import com.odaq.maps.data.model.OfflineRegionSpec
import com.odaq.maps.data.model.OfflineRegionStatus
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus as MlOfflineStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Manages real offline maps for Turkey & cities:
 * 1. Downloads real vector tiles via MapLibre Native OfflineManager (respecting OpenFreeMap ToS <= 3,000 tiles/pack).
 * 2. Downloads real OSM POIs for the region into Room SQLite for 100% offline search.
 * 3. Downloads real OSM main/arterial road network into local JSON for 100% offline A* GPS routing.
 */
class OfflineMapManager(
    private val context: Context,
    private val dao: OdaqMapsDao,
    private val httpClient: OkHttpClient,
    private val offlineRouter: OfflineRouterEngine
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(Dispatchers.IO)

    val catalog: List<OfflineRegionSpec> = listOf(
        OfflineRegionSpec(
            id = "turkiye_genel",
            nameTr = "Türkiye — Genel Ana Yollar",
            nameEn = "Türkiye — National Overview",
            minLat = 35.80, minLon = 25.60, maxLat = 42.15, maxLon = 44.85,
            minZoom = 4.0, maxZoom = 9.0, estimatedMb = 28,
            centerLat = 39.0, centerLon = 35.2
        ),
        OfflineRegionSpec(
            id = "ankara",
            nameTr = "Ankara (Merkez & Çevre)",
            nameEn = "Ankara (Metro)",
            minLat = 39.78, minLon = 32.60, maxLat = 40.06, maxLon = 33.04,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 26,
            centerLat = 39.9208, centerLon = 32.8541
        ),
        OfflineRegionSpec(
            id = "istanbul_avrupa",
            nameTr = "İstanbul — Avrupa Yakası",
            nameEn = "Istanbul — European Side",
            minLat = 40.95, minLon = 28.68, maxLat = 41.22, maxLon = 29.06,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 34,
            centerLat = 41.0370, centerLon = 28.9850
        ),
        OfflineRegionSpec(
            id = "istanbul_anadolu",
            nameTr = "İstanbul — Anadolu Yakası",
            nameEn = "Istanbul — Asian Side",
            minLat = 40.84, minLon = 29.01, maxLat = 41.15, maxLon = 29.36,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 32,
            centerLat = 40.9909, centerLon = 29.0293
        ),
        OfflineRegionSpec(
            id = "izmir",
            nameTr = "İzmir (Merkez & Körfez)",
            nameEn = "Izmir (Metro & Bay)",
            minLat = 38.30, minLon = 26.96, maxLat = 38.55, maxLon = 27.32,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 24,
            centerLat = 38.4192, centerLon = 27.1287
        ),
        OfflineRegionSpec(
            id = "antalya",
            nameTr = "Antalya (Merkez & Sahil)",
            nameEn = "Antalya (Metro & Coast)",
            minLat = 36.78, minLon = 30.52, maxLat = 37.02, maxLon = 30.92,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 20,
            centerLat = 36.8969, centerLon = 30.7133
        ),
        OfflineRegionSpec(
            id = "bursa",
            nameTr = "Bursa (Merkez)",
            nameEn = "Bursa (Metro)",
            minLat = 40.10, minLon = 28.86, maxLat = 40.30, maxLon = 29.22,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 18,
            centerLat = 40.1885, centerLon = 29.0610
        ),
        OfflineRegionSpec(
            id = "adana",
            nameTr = "Adana (Merkez)",
            nameEn = "Adana (Metro)",
            minLat = 36.90, minLon = 35.16, maxLat = 37.10, maxLon = 35.46,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 16,
            centerLat = 37.0000, centerLon = 35.3213
        ),
        OfflineRegionSpec(
            id = "konya",
            nameTr = "Konya (Merkez)",
            nameEn = "Konya (Metro)",
            minLat = 37.78, minLon = 32.38, maxLat = 38.00, maxLon = 32.64,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 16,
            centerLat = 37.8746, centerLon = 32.4932
        ),
        OfflineRegionSpec(
            id = "trabzon",
            nameTr = "Trabzon (Merkez & Sahil)",
            nameEn = "Trabzon (Metro)",
            minLat = 40.92, minLon = 39.56, maxLat = 41.05, maxLon = 39.88,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 14,
            centerLat = 41.0027, centerLon = 39.7168
        )
    )

    private val _regionsState = MutableStateFlow<List<OfflineRegionStatus>>(
        catalog.map { OfflineRegionStatus(spec = it) }
    )
    val regionsState: StateFlow<List<OfflineRegionStatus>> = _regionsState.asStateFlow()

    init {
        scope.launch {
            refreshRegionStatuses()
        }
    }

    suspend fun refreshRegionStatuses() {
        val savedMetas = dao.observeOfflineRegions().first().associateBy { it.regionId }
        val currentMap = _regionsState.value.associateBy { it.spec.id }
        _regionsState.value = catalog.map { spec ->
            val meta = savedMetas[spec.id]
            val existing = currentMap[spec.id]
            if (existing?.isDownloading == true) {
                existing
            } else {
                OfflineRegionStatus(
                    spec = spec,
                    isDownloaded = meta != null,
                    isDownloading = false,
                    progressPercent = if (meta != null) 100 else 0,
                    sizeBytes = (meta?.sizeBytes ?: 0L) + offlineRouter.getGraphSizeBytes(spec.id),
                    poiCount = meta?.poiCount ?: 0,
                    roadNodesCount = meta?.roadNodesCount ?: 0,
                    lastUpdatedMillis = meta?.updatedAt
                )
            }
        }
    }

    fun downloadRegion(spec: OfflineRegionSpec, styleUrl: String, pixelRatio: Float) {
        updateRegionState(spec.id) {
            it.copy(isDownloading = true, progressPercent = 2)
        }

        scope.launch {
            // 1. Download MapLibre vector tile pack (0% -> 70%)
            val (mlRegionId, tileBytes) = downloadMapLibreTiles(spec, styleUrl, pixelRatio)

            // 2. Download real OSM POIs for offline search (70% -> 85%)
            updateRegionState(spec.id) { it.copy(progressPercent = 72) }
            val poiCount = downloadRegionPois(spec)

            // 3. Download real OSM arterial road graph for offline A* navigation (85% -> 100%)
            updateRegionState(spec.id) { it.copy(progressPercent = 86) }
            val nodeCount = if (spec.id != "turkiye_genel") downloadRegionRoadGraph(spec) else 0

            val totalBytes = tileBytes + offlineRouter.getGraphSizeBytes(spec.id)
            dao.upsertOfflineRegion(
                OfflineRegionMetaEntity(
                    regionId = spec.id,
                    mapLibreRegionId = mlRegionId,
                    sizeBytes = totalBytes,
                    poiCount = poiCount,
                    roadNodesCount = nodeCount,
                    updatedAt = System.currentTimeMillis()
                )
            )
            updateRegionState(spec.id) {
                it.copy(
                    isDownloaded = true,
                    isDownloading = false,
                    progressPercent = 100,
                    sizeBytes = totalBytes,
                    poiCount = poiCount,
                    roadNodesCount = nodeCount,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            }
        }
    }

    private suspend fun downloadMapLibreTiles(
        spec: OfflineRegionSpec,
        styleUrl: String,
        pixelRatio: Float
    ): Pair<Long, Long> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            try {
                val manager = OfflineManager.getInstance(context)
                // Respect OpenFreeMap ToS: enforce <= 3000 tiles cap
                manager.setOfflineMapboxTileCountLimit(3000L)
                val bounds = LatLngBounds.Builder()
                    .include(LatLng(spec.maxLat, spec.maxLon))
                    .include(LatLng(spec.minLat, spec.minLon))
                    .build()
                val definition = OfflineTilePyramidRegionDefinition(
                    styleUrl,
                    bounds,
                    spec.minZoom,
                    spec.maxZoom,
                    pixelRatio
                )
                val metadata = spec.id.toByteArray(Charsets.UTF_8)

                manager.createOfflineRegion(
                    definition,
                    metadata,
                    object : OfflineManager.CreateOfflineRegionCallback {
                        override fun onCreate(offlineRegion: OfflineRegion) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                            offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                                override fun onStatusChanged(status: MlOfflineStatus) {
                                    val pct = if (status.requiredResourceCount > 0) {
                                        ((status.completedResourceCount.toDouble() / status.requiredResourceCount) * 70.0)
                                            .toInt().coerceIn(5, 70)
                                    } else 10
                                    updateRegionState(spec.id) { it.copy(progressPercent = pct) }
                                    if (status.isComplete) {
                                        offlineRegion.setObserver(null)
                                        if (cont.isActive) {
                                            cont.resume(offlineRegion.id to status.completedResourceSize)
                                        }
                                    }
                                }

                                override fun onError(error: OfflineRegionError) {
                                    offlineRegion.setObserver(null)
                                    if (cont.isActive) cont.resume(-1L to 0L)
                                }

                                override fun mapboxTileCountLimitExceeded(limit: Long) {
                                    offlineRegion.setObserver(null)
                                    if (cont.isActive) cont.resume(offlineRegion.id to 0L)
                                }
                            })
                        }

                        override fun onError(error: String) {
                            if (cont.isActive) cont.resume(-1L to 0L)
                        }
                    }
                )
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(-1L to 0L)
            }
        }
    }

    private suspend fun downloadRegionPois(spec: OfflineRegionSpec): Int = withContext(Dispatchers.IO) {
        val query = String.format(
            Locale.US,
            """[out:json][timeout:18];(node["name"]["amenity"~"restaurant|cafe|pharmacy|hospital|fuel|bank|parking"](%.4f,%.4f,%.4f,%.4f);node["name"]["shop"~"mall|supermarket"](%.4f,%.4f,%.4f,%.4f);node["name"]["place"~"suburb|neighbourhood|town|city"](%.4f,%.4f,%.4f,%.4f););out body 600;""",
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon,
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon,
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon
        )

        val raw = queryOverpass(query) ?: return@withContext 0
        val elements = runCatching {
            json.parseToJsonElement(raw).jsonObject["elements"]?.jsonArray
        }.getOrNull() ?: return@withContext 0

        val pois = elements.mapNotNull { elem ->
            val obj = elem.jsonObject
            val tags = obj["tags"]?.jsonObject ?: return@mapNotNull null
            val name = tags["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lon = obj["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val cat = tags["amenity"]?.jsonPrimitive?.content
                ?: tags["shop"]?.jsonPrimitive?.content
                ?: tags["place"]?.jsonPrimitive?.content
                ?: "place"
            val street = tags["addr:street"]?.jsonPrimitive?.content.orEmpty()
            val suburb = tags["addr:suburb"]?.jsonPrimitive?.content.orEmpty()
            val address = listOf(street, suburb, spec.nameTr.substringBefore(" "))
                .filter { it.isNotBlank() }.joinToString(", ")

            OfflinePoiEntity(
                id = "${spec.id}_poi_${obj["id"]?.jsonPrimitive?.content}",
                regionId = spec.id,
                name = name,
                nameLower = name.lowercase(Locale("tr")),
                address = address,
                category = cat,
                lat = lat,
                lon = lon,
                openingHours = tags["opening_hours"]?.jsonPrimitive?.content,
                phone = tags["phone"]?.jsonPrimitive?.content ?: tags["contact:phone"]?.jsonPrimitive?.content,
                website = tags["website"]?.jsonPrimitive?.content
            )
        }

        dao.deleteOfflinePoisForRegion(spec.id)
        if (pois.isNotEmpty()) dao.insertOfflinePois(pois)
        pois.size
    }

    private suspend fun downloadRegionRoadGraph(spec: OfflineRegionSpec): Int = withContext(Dispatchers.IO) {
        // Download real arterial & primary road network around city core for compact on-device A* routing
        val dLat = 0.09
        val dLon = 0.11
        val query = String.format(
            Locale.US,
            """[out:json][timeout:20];way["highway"~"motorway|trunk|primary|secondary|tertiary"](%.4f,%.4f,%.4f,%.4f);(._;>;);out body;""",
            spec.centerLat - dLat, spec.centerLon - dLon,
            spec.centerLat + dLat, spec.centerLon + dLon
        )

        val raw = queryOverpass(query) ?: return@withContext 0
        val elements = runCatching {
            json.parseToJsonElement(raw).jsonObject["elements"]?.jsonArray
        }.getOrNull() ?: return@withContext 0

        val nodes = HashMap<Long, OfflineRoadNode>()
        val edges = ArrayList<OfflineRoadEdge>()

        for (el in elements) {
            val obj = el.jsonObject
            if (obj["type"]?.jsonPrimitive?.content == "node") {
                val id = obj["id"]?.jsonPrimitive?.longOrNull ?: continue
                val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull ?: continue
                val lon = obj["lon"]?.jsonPrimitive?.doubleOrNull ?: continue
                nodes[id] = OfflineRoadNode(id, lat, lon)
            }
        }

        for (el in elements) {
            val obj = el.jsonObject
            if (obj["type"]?.jsonPrimitive?.content != "way") continue
            val tags = obj["tags"]?.jsonObject ?: continue
            val hw = tags["highway"]?.jsonPrimitive?.content ?: continue
            val name = tags["name"]?.jsonPrimitive?.content
                ?: tags["ref"]?.jsonPrimitive?.content
                ?: ""
            val oneway = tags["oneway"]?.jsonPrimitive?.content == "yes" || hw == "motorway"
            val maxSpeed = tags["maxspeed"]?.jsonPrimitive?.content?.filter { it.isDigit() }?.toIntOrNull()
                ?: when (hw) {
                    "motorway" -> 120
                    "trunk" -> 90
                    "primary" -> 70
                    "secondary" -> 50
                    else -> 40
                }

            val nds = obj["nodes"]?.jsonArray?.mapNotNull { it.jsonPrimitive.longOrNull }.orEmpty()
            for (i in 0 until nds.lastIndex) {
                val a = nodes[nds[i]] ?: continue
                val b = nodes[nds[i + 1]] ?: continue
                val dist = GeoMath.distanceMeters(a.lat, a.lon, b.lat, b.lon)
                edges.add(OfflineRoadEdge(a.id, b.id, dist, name, maxSpeed, hw))
                if (!oneway) {
                    edges.add(OfflineRoadEdge(b.id, a.id, dist, name, maxSpeed, hw))
                }
            }
        }

        if (nodes.isNotEmpty() && edges.isNotEmpty()) {
            offlineRouter.saveGraph(OfflineRoadGraph(spec.id, nodes.values.toList(), edges))
        }
        nodes.size
    }

    private fun queryOverpass(query: String): String? {
        val endpoints = listOf(
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass-api.de/api/interpreter"
        )
        for (url in endpoints) {
            val result = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", BuildConfig.APP_USER_AGENT)
                    .post(FormBody.Builder().add("data", query).build())
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val text = resp.body?.string().orEmpty()
                    if (text.trimStart().startsWith("{")) text else null
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    fun deleteRegion(spec: OfflineRegionSpec) {
        scope.launch {
            val meta = dao.getOfflineRegion(spec.id)
            dao.deleteOfflinePoisForRegion(spec.id)
            dao.deleteOfflineRegion(spec.id)
            offlineRouter.deleteGraph(spec.id)

            if (meta != null && meta.mapLibreRegionId >= 0) {
                withContext(Dispatchers.Main) {
                    runCatching {
                        OfflineManager.getInstance(context).listOfflineRegions(
                            object : OfflineManager.ListOfflineRegionsCallback {
                                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                                    offlineRegions?.firstOrNull { it.id == meta.mapLibreRegionId }
                                        ?.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                                            override fun onDelete() {}
                                            override fun onError(error: String) {}
                                        })
                                }

                                override fun onError(error: String) {}
                            }
                        )
                    }
                }
            }
            refreshRegionStatuses()
        }
    }

    fun totalStorageBytes(): Long = _regionsState.value.sumOf { it.sizeBytes }

    private fun updateRegionState(regionId: String, transform: (OfflineRegionStatus) -> OfflineRegionStatus) {
        _regionsState.value = _regionsState.value.map {
            if (it.spec.id == regionId) transform(it) else it
        }
    }
}
