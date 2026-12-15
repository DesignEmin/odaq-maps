package com.odaq.maps.data.offline

import android.content.Context
import android.os.StatFs
import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqMapsDao
import com.odaq.maps.data.local.OfflinePoiEntity
import com.odaq.maps.data.local.OfflineRegionMetaEntity
import com.odaq.maps.data.model.OfflineComponentState
import com.odaq.maps.data.model.OfflineRegionSpec
import com.odaq.maps.data.model.OfflineRegionStatus
import com.odaq.maps.data.remote.SearchRepository
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * F08 / F09: Verified offline pack manager for Türkiye & major metro regions.
 * - Tracks Tiles, POI Index, and Road Graph verification states independently.
 * - Never marks failed, zero-byte, tile-limit-exceeded, or partial downloads as 100% ready.
 * - Preserves an existing valid pack while updating until the new pack passes full verification.
 * - Reconciles stored metadata against actual MapLibre regions, Room POIs, and graph checksums on startup.
 * - Explicitly marks `turkiye_genel` as map/overview + search only (no offline routing).
 */
class OfflineMapManager(
    private val context: Context,
    private val dao: OdaqMapsDao,
    private val httpClient: OkHttpClient,
    private val offlineRouter: OfflineRouterEngine
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    val catalog: List<OfflineRegionSpec> = listOf(
        OfflineRegionSpec(
            id = "turkiye_genel",
            nameTr = "Türkiye — Genel Görünüm (Sadece Harita)",
            nameEn = "Türkiye — National Overview (Map Only)",
            minLat = 35.80, minLon = 25.60, maxLat = 42.15, maxLon = 44.85,
            minZoom = 4.0, maxZoom = 9.0, estimatedMb = 28,
            centerLat = 39.0, centerLon = 35.2,
            supportsOfflineRouting = false
        ),
        OfflineRegionSpec(
            id = "ankara",
            nameTr = "Ankara (Merkez & Çevre)",
            nameEn = "Ankara (Metro)",
            minLat = 39.78, minLon = 32.60, maxLat = 40.06, maxLon = 33.04,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 26,
            centerLat = 39.9208, centerLon = 32.8541,
            supportsOfflineRouting = true
        ),
        OfflineRegionSpec(
            id = "istanbul_avrupa",
            nameTr = "İstanbul — Avrupa Yakası",
            nameEn = "Istanbul — European Side",
            minLat = 40.95, minLon = 28.68, maxLat = 41.22, maxLon = 29.06,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 34,
            centerLat = 41.0370, centerLon = 28.9850,
            supportsOfflineRouting = true
        ),
        OfflineRegionSpec(
            id = "istanbul_anadolu",
            nameTr = "İstanbul — Anadolu Yakası",
            nameEn = "Istanbul — Asian Side",
            minLat = 40.84, minLon = 29.01, maxLat = 41.15, maxLon = 29.36,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 32,
            centerLat = 40.9909, centerLon = 29.0293,
            supportsOfflineRouting = true
        ),
        OfflineRegionSpec(
            id = "izmir",
            nameTr = "İzmir (Merkez & Körfez)",
            nameEn = "Izmir (Metro & Bay)",
            minLat = 38.30, minLon = 26.96, maxLat = 38.55, maxLon = 27.32,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 24,
            centerLat = 38.4192, centerLon = 27.1287,
            supportsOfflineRouting = true
        ),
        OfflineRegionSpec(
            id = "antalya",
            nameTr = "Antalya (Merkez & Sahil)",
            nameEn = "Antalya (Metro & Coast)",
            minLat = 36.78, minLon = 30.52, maxLat = 37.02, maxLon = 30.92,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 20,
            centerLat = 36.8969, centerLon = 30.7133,
            supportsOfflineRouting = true
        ),
        OfflineRegionSpec(
            id = "bursa",
            nameTr = "Bursa (Merkez)",
            nameEn = "Bursa (Metro)",
            minLat = 40.10, minLon = 28.86, maxLat = 40.30, maxLon = 29.22,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 18,
            centerLat = 40.1885, centerLon = 29.0610,
            supportsOfflineRouting = true
        ),
        OfflineRegionSpec(
            id = "adana",
            nameTr = "Adana (Merkez)",
            nameEn = "Adana (Metro)",
            minLat = 36.90, minLon = 35.16, maxLat = 37.10, maxLon = 35.46,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 16,
            centerLat = 37.0000, centerLon = 35.3213,
            supportsOfflineRouting = true
        ),
        OfflineRegionSpec(
            id = "konya",
            nameTr = "Konya (Merkez)",
            nameEn = "Konya (Metro)",
            minLat = 37.78, minLon = 32.38, maxLat = 38.00, maxLon = 32.64,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 16,
            centerLat = 37.8746, centerLon = 32.4932,
            supportsOfflineRouting = true
        ),
        OfflineRegionSpec(
            id = "trabzon",
            nameTr = "Trabzon (Merkez & Sahil)",
            nameEn = "Trabzon (Metro)",
            minLat = 40.92, minLon = 39.56, maxLat = 41.05, maxLon = 39.88,
            minZoom = 9.0, maxZoom = 14.0, estimatedMb = 14,
            centerLat = 41.0027, centerLon = 39.7168,
            supportsOfflineRouting = true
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

    /**
     * F08: Reconciles database metadata against REAL on-disk MapLibre regions, Room POIs,
     * and verified road-graph files. Never trusts stale DB rows alone.
     */
    suspend fun refreshRegionStatuses() {
        val savedMetas = dao.getAllOfflineRegions().associateBy { it.regionId }
        val mlRegionIds = listMapLibreRegionIds()
        val currentMap = _regionsState.value.associateBy { it.spec.id }

        _regionsState.value = catalog.map { spec ->
            val existing = currentMap[spec.id]
            if (existing?.isDownloading == true && activeJobs[spec.id]?.isActive == true) {
                return@map existing
            }
            val meta = savedMetas[spec.id]
            if (meta == null) {
                return@map OfflineRegionStatus(spec = spec)
            }

            // Reconcile actual stored artifacts
            val tilesOk = meta.mapLibreRegionId >= 0L &&
                (mlRegionIds == null || meta.mapLibreRegionId in mlRegionIds) &&
                (meta.tilesSizeBytes > 0L || meta.sizeBytes > 0L)
            val actualPoiCount = dao.countOfflinePoisForRegion(spec.id)
            val poiOk = actualPoiCount > 0

            val graphCheck = if (spec.supportsOfflineRouting) {
                offlineRouter.verifyGraph(spec.id, meta.graphChecksum.ifBlank { null })
            } else {
                null
            }
            val graphState = when {
                !spec.supportsOfflineRouting -> OfflineComponentState.NOT_APPLICABLE
                graphCheck?.isValid == true -> OfflineComponentState.VERIFIED
                meta.graphState == OfflineComponentState.FAILED.name -> OfflineComponentState.FAILED
                else -> OfflineComponentState.NOT_INSTALLED
            }
            val tilesState = when {
                tilesOk -> OfflineComponentState.VERIFIED
                meta.tilesState == OfflineComponentState.FAILED.name -> OfflineComponentState.FAILED
                else -> OfflineComponentState.NOT_INSTALLED
            }
            val poiState = when {
                poiOk -> OfflineComponentState.VERIFIED
                meta.poiState == OfflineComponentState.FAILED.name -> OfflineComponentState.FAILED
                else -> OfflineComponentState.NOT_INSTALLED
            }

            val allRequiredVerified = tilesState == OfflineComponentState.VERIFIED &&
                poiState == OfflineComponentState.VERIFIED &&
                (!spec.supportsOfflineRouting || graphState == OfflineComponentState.VERIFIED)

            val tilesBytes = if (meta.tilesSizeBytes > 0L) meta.tilesSizeBytes else (meta.sizeBytes - (graphCheck?.sizeBytes ?: 0L)).coerceAtLeast(0L)
            val graphBytes = graphCheck?.sizeBytes ?: 0L
            val totalBytes = tilesBytes + graphBytes

            OfflineRegionStatus(
                spec = spec,
                isDownloaded = allRequiredVerified,
                isDownloading = false,
                progressPercent = if (allRequiredVerified) 100 else 0,
                sizeBytes = totalBytes,
                poiCount = actualPoiCount,
                roadNodesCount = graphCheck?.nodeCount ?: 0,
                lastUpdatedMillis = meta.updatedAt,
                tilesState = tilesState,
                poiState = poiState,
                graphState = graphState,
                tilesSizeBytes = tilesBytes,
                graphSizeBytes = graphBytes,
                errorMessage = meta.errorMessage.ifBlank { null }
            )
        }
    }

    fun cancelDownload(regionId: String) {
        activeJobs.remove(regionId)?.cancel()
        scope.launch {
            refreshRegionStatuses()
        }
    }

    fun downloadRegion(spec: OfflineRegionSpec, styleUrl: String, pixelRatio: Float) {
        if (activeJobs[spec.id]?.isActive == true) return // Single-flight per region

        val job = scope.launch {
            val previousMeta = dao.getOfflineRegion(spec.id)
            val hadPreviousValidPack = _regionsState.value.firstOrNull { it.spec.id == spec.id }?.isDownloaded == true

            // Pre-check available device storage before starting download
            val requiredBytes = (spec.estimatedMb.toLong() + 25L) * 1024L * 1024L
            val availableBytes = availableStorageBytes()
            if (availableBytes in 1 until requiredBytes) {
                updateRegionState(spec.id) {
                    it.copy(
                        isDownloading = false,
                        progressPercent = if (hadPreviousValidPack) 100 else 0,
                        errorMessage = "Yetersiz depolama alanı (en az ${spec.estimatedMb + 25} MB gerekli)"
                    )
                }
                return@launch
            }

            updateRegionState(spec.id) {
                it.copy(
                    isDownloading = true,
                    progressPercent = 2,
                    tilesState = OfflineComponentState.DOWNLOADING,
                    poiState = OfflineComponentState.NOT_INSTALLED,
                    graphState = if (spec.supportsOfflineRouting) OfflineComponentState.NOT_INSTALLED else OfflineComponentState.NOT_APPLICABLE,
                    errorMessage = null
                )
            }

            var newMlRegionId = -1L
            try {
                // 1. Download & verify MapLibre vector tiles (0% -> 65%)
                val tileResult = downloadMapLibreTiles(spec, styleUrl, pixelRatio)
                newMlRegionId = tileResult.regionId
                if (!tileResult.success || tileResult.regionId < 0L || tileResult.bytes <= 0L) {
                    if (newMlRegionId >= 0L) deleteMapLibreRegionById(newMlRegionId)
                    recordFailure(
                        spec = spec,
                        hadPreviousValidPack = hadPreviousValidPack,
                        tilesState = OfflineComponentState.FAILED,
                        poiState = OfflineComponentState.NOT_INSTALLED,
                        graphState = if (spec.supportsOfflineRouting) OfflineComponentState.NOT_INSTALLED else OfflineComponentState.NOT_APPLICABLE,
                        error = tileResult.error ?: "Harita karoları indirilemedi"
                    )
                    return@launch
                }

                updateRegionState(spec.id) {
                    it.copy(
                        progressPercent = 68,
                        tilesState = OfflineComponentState.VERIFIED,
                        poiState = OfflineComponentState.DOWNLOADING
                    )
                }

                // 2. Download & verify OSM POIs (staged in memory before atomic DB swap) (68% -> 82%)
                val fetchedPois = fetchRegionPois(spec)
                if (fetchedPois == null || fetchedPois.isEmpty()) {
                    deleteMapLibreRegionById(newMlRegionId)
                    recordFailure(
                        spec = spec,
                        hadPreviousValidPack = hadPreviousValidPack,
                        tilesState = OfflineComponentState.VERIFIED,
                        poiState = OfflineComponentState.FAILED,
                        graphState = if (spec.supportsOfflineRouting) OfflineComponentState.NOT_INSTALLED else OfflineComponentState.NOT_APPLICABLE,
                        error = "Çevrim dışı yer dizini indirilemedi"
                    )
                    return@launch
                }

                updateRegionState(spec.id) {
                    it.copy(
                        progressPercent = 84,
                        poiState = OfflineComponentState.VERIFIED,
                        graphState = if (spec.supportsOfflineRouting) OfflineComponentState.DOWNLOADING else OfflineComponentState.NOT_APPLICABLE
                    )
                }

                // 3. Download, build & atomically verify road graph for routable regions (84% -> 98%)
                var graphNodeCount = 0
                var graphSizeBytes = 0L
                var graphSha256 = ""
                if (spec.supportsOfflineRouting) {
                    val builtGraph = fetchRegionRoadGraph(spec)
                    if (builtGraph == null || builtGraph.nodes.isEmpty() || builtGraph.edges.isEmpty()) {
                        deleteMapLibreRegionById(newMlRegionId)
                        recordFailure(
                            spec = spec,
                            hadPreviousValidPack = hadPreviousValidPack,
                            tilesState = OfflineComponentState.VERIFIED,
                            poiState = OfflineComponentState.VERIFIED,
                            graphState = OfflineComponentState.FAILED,
                            error = "Çevrim dışı yol ağı indirilemedi"
                        )
                        return@launch
                    }
                    val (savedFile, sha) = offlineRouter.saveGraphAtomic(builtGraph)
                    graphNodeCount = builtGraph.nodes.size
                    graphSizeBytes = savedFile.length()
                    graphSha256 = sha
                }

                // 4. Atomic commit: swap POIs inside Room transaction, commit meta, then delete superseded MapLibre pack
                dao.replaceOfflinePoisForRegion(spec.id, fetchedPois)
                val now = System.currentTimeMillis()
                val totalBytes = tileResult.bytes + graphSizeBytes
                val finalGraphState = if (spec.supportsOfflineRouting) {
                    OfflineComponentState.VERIFIED
                } else {
                    OfflineComponentState.NOT_APPLICABLE
                }

                dao.upsertOfflineRegion(
                    OfflineRegionMetaEntity(
                        regionId = spec.id,
                        mapLibreRegionId = newMlRegionId,
                        sizeBytes = totalBytes,
                        poiCount = fetchedPois.size,
                        roadNodesCount = graphNodeCount,
                        updatedAt = now,
                        tilesState = OfflineComponentState.VERIFIED.name,
                        poiState = OfflineComponentState.VERIFIED.name,
                        graphState = finalGraphState.name,
                        tilesSizeBytes = tileResult.bytes,
                        graphSizeBytes = graphSizeBytes,
                        graphChecksum = graphSha256,
                        schemaVersion = 2,
                        errorMessage = ""
                    )
                )

                // Remove old MapLibre pack only AFTER the new pack is fully verified & committed
                if (previousMeta != null && previousMeta.mapLibreRegionId >= 0L && previousMeta.mapLibreRegionId != newMlRegionId) {
                    deleteMapLibreRegionById(previousMeta.mapLibreRegionId)
                }

                updateRegionState(spec.id) {
                    it.copy(
                        isDownloaded = true,
                        isDownloading = false,
                        progressPercent = 100,
                        sizeBytes = totalBytes,
                        poiCount = fetchedPois.size,
                        roadNodesCount = graphNodeCount,
                        lastUpdatedMillis = now,
                        tilesState = OfflineComponentState.VERIFIED,
                        poiState = OfflineComponentState.VERIFIED,
                        graphState = finalGraphState,
                        tilesSizeBytes = tileResult.bytes,
                        graphSizeBytes = graphSizeBytes,
                        errorMessage = null
                    )
                }
            } catch (ce: CancellationException) {
                if (newMlRegionId >= 0L) deleteMapLibreRegionById(newMlRegionId)
                refreshRegionStatuses()
                throw ce
            } catch (t: Throwable) {
                if (newMlRegionId >= 0L) deleteMapLibreRegionById(newMlRegionId)
                recordFailure(
                    spec = spec,
                    hadPreviousValidPack = hadPreviousValidPack,
                    tilesState = OfflineComponentState.FAILED,
                    poiState = OfflineComponentState.FAILED,
                    graphState = if (spec.supportsOfflineRouting) OfflineComponentState.FAILED else OfflineComponentState.NOT_APPLICABLE,
                    error = t.message ?: "İndirme hatası"
                )
            } finally {
                activeJobs.remove(spec.id)
            }
        }
        activeJobs[spec.id] = job
    }

    private suspend fun recordFailure(
        spec: OfflineRegionSpec,
        hadPreviousValidPack: Boolean,
        tilesState: OfflineComponentState,
        poiState: OfflineComponentState,
        graphState: OfflineComponentState,
        error: String
    ) {
        if (hadPreviousValidPack) {
            // Preserve previous valid pack intact while surfacing update failure message!
            refreshRegionStatuses()
            updateRegionState(spec.id) {
                it.copy(isDownloading = false, errorMessage = error)
            }
        } else {
            updateRegionState(spec.id) {
                it.copy(
                    isDownloaded = false,
                    isDownloading = false,
                    progressPercent = 0,
                    tilesState = tilesState,
                    poiState = poiState,
                    graphState = graphState,
                    errorMessage = error
                )
            }
        }
    }

    private data class TileDownloadOutcome(
        val success: Boolean,
        val regionId: Long,
        val bytes: Long,
        val error: String? = null
    )

    private suspend fun downloadMapLibreTiles(
        spec: OfflineRegionSpec,
        styleUrl: String,
        pixelRatio: Float
    ): TileDownloadOutcome = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            try {
                val manager = OfflineManager.getInstance(context)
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
                            cont.invokeOnCancellation {
                                runCatching {
                                    offlineRegion.setObserver(null)
                                    offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                    offlineRegion.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                                        override fun onDelete() {}
                                        override fun onError(error: String) {}
                                    })
                                }
                            }
                            offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                            offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                                override fun onStatusChanged(status: MlOfflineStatus) {
                                    val pct = if (status.requiredResourceCount > 0) {
                                        ((status.completedResourceCount.toDouble() / status.requiredResourceCount) * 65.0)
                                            .toInt().coerceIn(5, 65)
                                    } else 8
                                    updateRegionState(spec.id) { it.copy(progressPercent = pct) }
                                    if (status.isComplete) {
                                        offlineRegion.setObserver(null)
                                        if (cont.isActive) {
                                            val ok = status.completedResourceSize > 0L
                                            cont.resume(
                                                TileDownloadOutcome(
                                                    success = ok,
                                                    regionId = offlineRegion.id,
                                                    bytes = status.completedResourceSize,
                                                    error = if (ok) null else "Boş harita paketi"
                                                )
                                            )
                                        }
                                    }
                                }

                                override fun onError(error: OfflineRegionError) {
                                    offlineRegion.setObserver(null)
                                    if (cont.isActive) {
                                        cont.resume(
                                            TileDownloadOutcome(
                                                success = false,
                                                regionId = offlineRegion.id,
                                                bytes = 0L,
                                                error = error.message
                                            )
                                        )
                                    }
                                }

                                override fun mapboxTileCountLimitExceeded(limit: Long) {
                                    offlineRegion.setObserver(null)
                                    if (cont.isActive) {
                                        cont.resume(
                                            TileDownloadOutcome(
                                                success = false,
                                                regionId = offlineRegion.id,
                                                bytes = 0L,
                                                error = "Karo limiti aşıldı ($limit)"
                                            )
                                        )
                                    }
                                }
                            })
                        }

                        override fun onError(error: String) {
                            if (cont.isActive) {
                                cont.resume(TileDownloadOutcome(false, -1L, 0L, error))
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(TileDownloadOutcome(false, -1L, 0L, e.message))
            }
        }
    }

    private suspend fun fetchRegionPois(spec: OfflineRegionSpec): List<OfflinePoiEntity>? = withContext(Dispatchers.IO) {
        val query = String.format(
            Locale.US,
            """[out:json][timeout:18];(node["name"]["amenity"~"restaurant|cafe|pharmacy|hospital|fuel|bank|parking"](%.4f,%.4f,%.4f,%.4f);node["name"]["shop"~"mall|supermarket"](%.4f,%.4f,%.4f,%.4f);node["name"]["place"~"suburb|neighbourhood|town|city"](%.4f,%.4f,%.4f,%.4f););out body 800;""",
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon,
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon,
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon
        )

        val raw = queryOverpass(query) ?: return@withContext null
        val elements = runCatching {
            json.parseToJsonElement(raw).jsonObject["elements"]?.jsonArray
        }.getOrNull() ?: return@withContext null

        elements.mapNotNull { elem ->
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
                website = tags["website"]?.jsonPrimitive?.content,
                nameFolded = SearchRepository.foldTurkish(name),
                addressFolded = SearchRepository.foldTurkish(address),
                categoryFolded = SearchRepository.foldTurkish(cat)
            )
        }
    }

    /**
     * F09: Downloads full-bbox road network (highways, links, unclassified, residential, footway, cycleway,
     * ferries) plus OSM turn-restriction relations; parses oneway=-1, mode access, tolls, ferries, and genuine maxspeed.
     */
    private suspend fun fetchRegionRoadGraph(spec: OfflineRegionSpec): OfflineRoadGraph? = withContext(Dispatchers.IO) {
        val query = String.format(
            Locale.US,
            """[out:json][timeout:25];(way["highway"~"motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street|service|pedestrian|footway|cycleway"](%.4f,%.4f,%.4f,%.4f);way["route"="ferry"](%.4f,%.4f,%.4f,%.4f);relation["type"="restriction"](%.4f,%.4f,%.4f,%.4f););(._;>;);out body;""",
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon,
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon,
            spec.minLat, spec.minLon, spec.maxLat, spec.maxLon
        )

        val raw = queryOverpass(query) ?: return@withContext null
        val elements = runCatching {
            json.parseToJsonElement(raw).jsonObject["elements"]?.jsonArray
        }.getOrNull() ?: return@withContext null

        val nodes = HashMap<Long, OfflineRoadNode>()
        val edges = ArrayList<OfflineRoadEdge>()
        val restrictions = ArrayList<OfflineTurnRestriction>()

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
            when (obj["type"]?.jsonPrimitive?.content) {
                "way" -> {
                    val wayId = obj["id"]?.jsonPrimitive?.longOrNull ?: 0L
                    val tags = obj["tags"]?.jsonObject ?: continue
                    val isFerry = tags["route"]?.jsonPrimitive?.content == "ferry"
                    val hw = tags["highway"]?.jsonPrimitive?.content ?: if (isFerry) "ferry" else continue
                    val name = tags["name"]?.jsonPrimitive?.content
                        ?: tags["ref"]?.jsonPrimitive?.content
                        ?: ""

                    val access = tags["access"]?.jsonPrimitive?.content
                    if (access == "no" || access == "private") continue

                    val motorAccess = tags["motor_vehicle"]?.jsonPrimitive?.content ?: tags["vehicle"]?.jsonPrimitive?.content
                    val footTag = tags["foot"]?.jsonPrimitive?.content
                    val bikeTag = tags["bicycle"]?.jsonPrimitive?.content

                    val driveAllowed = when {
                        motorAccess == "no" || motorAccess == "private" -> false
                        hw in setOf("footway", "pedestrian", "steps", "cycleway", "path") -> false
                        else -> true
                    }
                    val walkAllowed = when {
                        footTag == "no" || footTag == "private" -> false
                        hw in setOf("motorway", "motorway_link", "trunk", "trunk_link") -> false
                        else -> true
                    }
                    val bikeAllowed = when {
                        bikeTag == "no" || bikeTag == "private" -> false
                        hw in setOf("motorway", "motorway_link", "trunk", "trunk_link", "steps") -> false
                        else -> true
                    }

                    val onewayTag = tags["oneway"]?.jsonPrimitive?.content?.lowercase(Locale.US)
                    val isRoundabout = tags["junction"]?.jsonPrimitive?.content == "roundabout"
                    val isReverseOneway = onewayTag == "-1" || onewayTag == "reverse"
                    val isForwardOneway = onewayTag in setOf("yes", "1", "true") ||
                        isRoundabout ||
                        hw in setOf("motorway", "motorway_link")

                    val isToll = tags["toll"]?.jsonPrimitive?.content == "yes"
                    // F02: Genuine posted speed limit ONLY (null when tag missing or conditional/ambiguous)
                    val postedSpeedLimit = GeoMath.parseOsmMaxSpeedKmh(tags["maxspeed"]?.jsonPrimitive?.content)
                    val routingSpeed = postedSpeedLimit ?: when (hw) {
                        "motorway" -> 110
                        "motorway_link", "trunk" -> 80
                        "trunk_link", "primary" -> 60
                        "primary_link", "secondary" -> 50
                        "secondary_link", "tertiary", "tertiary_link" -> 40
                        "unclassified", "residential" -> 30
                        "living_street", "service" -> 20
                        "ferry" -> 18
                        else -> 25
                    }

                    val nds = obj["nodes"]?.jsonArray?.mapNotNull { it.jsonPrimitive.longOrNull }.orEmpty()
                    for (i in 0 until nds.lastIndex) {
                        val a = nodes[nds[i]] ?: continue
                        val b = nodes[nds[i + 1]] ?: continue
                        val dist = GeoMath.distanceMeters(a.lat, a.lon, b.lat, b.lon)
                        if (dist <= 0.1) continue

                        val forwardEdge = OfflineRoadEdge(
                            from = a.id,
                            to = b.id,
                            distanceMeters = dist,
                            streetName = name,
                            routingSpeedKmh = routingSpeed,
                            highwayType = hw,
                            postedSpeedLimitKmh = postedSpeedLimit,
                            driveAllowed = driveAllowed && !isReverseOneway,
                            walkAllowed = walkAllowed,
                            bikeAllowed = bikeAllowed && !isReverseOneway,
                            isToll = isToll,
                            isFerry = isFerry,
                            wayId = wayId
                        )
                        val reverseEdge = OfflineRoadEdge(
                            from = b.id,
                            to = a.id,
                            distanceMeters = dist,
                            streetName = name,
                            routingSpeedKmh = routingSpeed,
                            highwayType = hw,
                            postedSpeedLimitKmh = postedSpeedLimit,
                            driveAllowed = driveAllowed && !isForwardOneway,
                            walkAllowed = walkAllowed,
                            bikeAllowed = bikeAllowed && !isForwardOneway,
                            isToll = isToll,
                            isFerry = isFerry,
                            wayId = wayId
                        )
                        if (forwardEdge.driveAllowed || forwardEdge.walkAllowed || forwardEdge.bikeAllowed) {
                            edges.add(forwardEdge)
                        }
                        if (reverseEdge.driveAllowed || reverseEdge.walkAllowed || reverseEdge.bikeAllowed) {
                            edges.add(reverseEdge)
                        }
                    }
                }
                "relation" -> {
                    val tags = obj["tags"]?.jsonObject ?: continue
                    val rType = tags["restriction"]?.jsonPrimitive?.content ?: continue
                    val members = obj["members"]?.jsonArray ?: continue
                    var fromWay = 0L
                    var viaNode = 0L
                    var toWay = 0L
                    for (mEl in members) {
                        val m = mEl.jsonObject
                        val role = m["role"]?.jsonPrimitive?.content
                        val type = m["type"]?.jsonPrimitive?.content
                        val ref = m["ref"]?.jsonPrimitive?.longOrNull ?: continue
                        when {
                            role == "from" && type == "way" -> fromWay = ref
                            role == "via" && type == "node" -> viaNode = ref
                            role == "to" && type == "way" -> toWay = ref
                        }
                    }
                    if (fromWay != 0L && viaNode != 0L && toWay != 0L) {
                        restrictions.add(OfflineTurnRestriction(fromWay, viaNode, toWay, rType))
                    }
                }
            }
        }

        if (nodes.isEmpty() || edges.isEmpty()) return@withContext null
        OfflineRoadGraph(
            regionId = spec.id,
            nodes = nodes.values.toList(),
            edges = edges,
            turnRestrictions = restrictions,
            minLat = spec.minLat,
            minLon = spec.minLon,
            maxLat = spec.maxLat,
            maxLon = spec.maxLon,
            schemaVersion = 2
        )
    }

    private fun queryOverpass(query: String): String? {
        val endpoints = listOf(
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"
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

    private fun availableStorageBytes(): Long = runCatching {
        StatFs(context.filesDir.absolutePath).availableBytes
    }.getOrDefault(Long.MAX_VALUE)

    private suspend fun listMapLibreRegionIds(): Set<Long>? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                OfflineManager.getInstance(context).listOfflineRegions(
                    object : OfflineManager.ListOfflineRegionsCallback {
                        override fun onList(offlineRegions: Array<OfflineRegion>?) {
                            if (cont.isActive) cont.resume(offlineRegions?.map { it.id }?.toSet() ?: emptySet())
                        }

                        override fun onError(error: String) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private suspend fun deleteMapLibreRegionById(regionId: Long) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                OfflineManager.getInstance(context).listOfflineRegions(
                    object : OfflineManager.ListOfflineRegionsCallback {
                        override fun onList(offlineRegions: Array<OfflineRegion>?) {
                            val match = offlineRegions?.firstOrNull { it.id == regionId }
                            if (match == null) {
                                if (cont.isActive) cont.resume(Unit)
                                return
                            }
                            match.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                                override fun onDelete() {
                                    if (cont.isActive) cont.resume(Unit)
                                }

                                override fun onError(error: String) {
                                    if (cont.isActive) cont.resume(Unit)
                                }
                            })
                        }

                        override fun onError(error: String) {
                            if (cont.isActive) cont.resume(Unit)
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }

    fun deleteRegion(spec: OfflineRegionSpec) {
        activeJobs.remove(spec.id)?.cancel()
        scope.launch {
            val meta = dao.getOfflineRegion(spec.id)
            dao.deleteOfflinePoisForRegion(spec.id)
            dao.deleteOfflineRegion(spec.id)
            offlineRouter.deleteGraph(spec.id)
            if (meta != null && meta.mapLibreRegionId >= 0) {
                deleteMapLibreRegionById(meta.mapLibreRegionId)
            }
            refreshRegionStatuses()
        }
    }

    /**
     * F15: Completely removes all offline packs, POIs, road graphs, and MapLibre cached regions.
     */
    suspend fun deleteAllRegions(): Boolean {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        val allMetas = dao.getAllOfflineRegions()
        for (meta in allMetas) {
            if (meta.mapLibreRegionId >= 0L) {
                deleteMapLibreRegionById(meta.mapLibreRegionId)
            }
        }
        dao.clearAllOfflinePois()
        dao.clearAllOfflineRegions()
        val graphsCleared = offlineRouter.clearAllGraphs()
        refreshRegionStatuses()
        return graphsCleared
    }

    fun totalStorageBytes(): Long = _regionsState.value.sumOf { it.sizeBytes }

    private fun updateRegionState(regionId: String, transform: (OfflineRegionStatus) -> OfflineRegionStatus) {
        _regionsState.value = _regionsState.value.map {
            if (it.spec.id == regionId) transform(it) else it
        }
    }
}
