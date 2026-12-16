package com.odaq.maps.data.offline

import android.content.Context
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.RouteManeuver
import com.odaq.maps.data.model.RouteOptions
import com.odaq.maps.data.model.RouteTrafficFreshness
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

@Serializable
data class OfflineRoadNode(
    val id: Long,
    val lat: Double,
    val lon: Double
)

/**
 * F02 / F09: Separates routing speed estimate from genuine OSM posted speed limit,
 * and stores real mode access, toll, ferry, and way identity for turn restrictions.
 */
@Serializable
data class OfflineRoadEdge(
    val from: Long,
    val to: Long,
    val distanceMeters: Double,
    val streetName: String,
    val routingSpeedKmh: Int = 40,
    val highwayType: String = "unclassified",
    val postedSpeedLimitKmh: Int? = null,
    val driveAllowed: Boolean = true,
    val walkAllowed: Boolean = true,
    val bikeAllowed: Boolean = true,
    val isToll: Boolean = false,
    val isFerry: Boolean = false,
    val wayId: Long = 0L
)

/**
 * F09: Real OSM turn restriction relation (fromWay -> viaNode -> toWay).
 * restrictionType examples: "no_left_turn", "no_right_turn", "no_u_turn", "no_straight_on", "only_straight_on", "only_right_turn", "only_left_turn".
 */
@Serializable
data class OfflineTurnRestriction(
    val fromWayId: Long,
    val viaNodeId: Long,
    val toWayId: Long,
    val restrictionType: String
)

@Serializable
data class OfflineRoadGraph(
    val regionId: String,
    val nodes: List<OfflineRoadNode>,
    val edges: List<OfflineRoadEdge>,
    val turnRestrictions: List<OfflineTurnRestriction> = emptyList(),
    val minLat: Double = 0.0,
    val minLon: Double = 0.0,
    val maxLat: Double = 0.0,
    val maxLon: Double = 0.0,
    val schemaVersion: Int = 2
) {
    fun containsPointWithMargin(pt: GeoPoint, marginDeg: Double = 0.015): Boolean {
        if (minLat == 0.0 && maxLat == 0.0 && nodes.isNotEmpty()) return true
        return pt.lat in (minLat - marginDeg)..(maxLat + marginDeg) &&
            pt.lon in (minLon - marginDeg)..(maxLon + marginDeg)
    }
}

data class GraphVerificationResult(
    val isValid: Boolean,
    val nodeCount: Int = 0,
    val edgeCount: Int = 0,
    val sizeBytes: Long = 0L,
    val sha256: String = ""
)

/**
 * F09: Pure JVM on-device A* pathfinder supporting:
 * - Real mode-specific road access (DRIVE vs WALK vs BIKE — never merely scaling speed on motorways!)
 * - Real one-way & reverse one-way edges (built by graph loader)
 * - OSM turn restrictions (no_* and only_* via (nodeId, incomingWayId) state space)
 * - Toll, highway, and ferry avoidance
 * - Ordered multi-waypoint leg chaining
 * - Strict snap distance threshold (<= 500m, rejecting disconnected straight lines)
 * - Admissible heuristic and geometry-consistent distance/duration/maneuver computation
 */
object OfflineGraphPathfinder {
    const val MAX_SNAP_METERS = 500.0

    fun isEdgeAllowed(edge: OfflineRoadEdge, options: RouteOptions): Boolean {
        if (options.avoidFerries && edge.isFerry) return false
        return when (options.mode) {
            TransportMode.DRIVE -> {
                if (!edge.driveAllowed) return false
                if (options.avoidTolls && edge.isToll) return false
                if (options.avoidHighways && edge.highwayType in HIGHWAY_TYPES) return false
                true
            }
            TransportMode.TRANSIT -> false // Public transit schedules require online GTFS
            TransportMode.WALK -> {
                if (!edge.walkAllowed) return false
                if (edge.highwayType in HIGHWAY_TYPES) return false
                true
            }
            TransportMode.BIKE -> {
                if (!edge.bikeAllowed) return false
                if (edge.highwayType in HIGHWAY_TYPES) return false
                true
            }
        }
    }

    private fun edgeSpeedMps(edge: OfflineRoadEdge, mode: TransportMode): Double {
        return when (mode) {
            TransportMode.DRIVE, TransportMode.TRANSIT -> {
                val baseKmh = (edge.postedSpeedLimitKmh ?: edge.routingSpeedKmh).coerceIn(10, 130)
                baseKmh / 3.6
            }
            TransportMode.BIKE -> {
                val kmh = if (edge.isFerry) 12.0 else 16.0
                kmh / 3.6
            }
            TransportMode.WALK -> {
                val kmh = if (edge.isFerry) 10.0 else 4.8
                kmh / 3.6
            }
        }
    }

    private fun maxAdmissibleSpeedMps(mode: TransportMode): Double = when (mode) {
        TransportMode.DRIVE, TransportMode.TRANSIT -> 36.2 // ~130 km/h
        TransportMode.BIKE -> 6.0   // ~21.6 km/h
        TransportMode.WALK -> 2.8   // ~10 km/h (accounts for ferry)
    }

    private fun connectorSpeedMps(mode: TransportMode): Double = when (mode) {
        TransportMode.DRIVE, TransportMode.TRANSIT -> 5.5  // ~20 km/h local access
        TransportMode.BIKE -> 3.5   // ~12.6 km/h
        TransportMode.WALK -> 1.33  // ~4.8 km/h
    }

    fun computeRoute(
        graph: OfflineRoadGraph,
        waypoints: List<GeoPoint>,
        options: RouteOptions,
        language: AppLanguage
    ): NavigationRoute? {
        if (waypoints.size < 2 || graph.nodes.isEmpty() || graph.edges.isEmpty()) return null

        val nodeMap = graph.nodes.associateBy { it.id }
        val adj = HashMap<Long, MutableList<OfflineRoadEdge>>(graph.nodes.size)
        val accessibleNodes = HashSet<Long>()

        for (edge in graph.edges) {
            if (!isEdgeAllowed(edge, options)) continue
            adj.getOrPut(edge.from) { ArrayList() }.add(edge)
            accessibleNodes.add(edge.from)
            accessibleNodes.add(edge.to)
        }
        if (accessibleNodes.isEmpty()) return null

        // Index turn restrictions by (fromWayId, viaNodeId)
        val forbiddenTurns = HashMap<Pair<Long, Long>, MutableSet<Long>>()
        val mandatoryTurns = HashMap<Pair<Long, Long>, MutableSet<Long>>()
        for (r in graph.turnRestrictions) {
            val key = r.fromWayId to r.viaNodeId
            val lower = r.restrictionType.lowercase()
            when {
                lower.startsWith("no_") -> forbiddenTurns.getOrPut(key) { HashSet() }.add(r.toWayId)
                lower.startsWith("only_") -> mandatoryTurns.getOrPut(key) { HashSet() }.add(r.toWayId)
            }
        }

        val accessibleNodeList = graph.nodes.filter { it.id in accessibleNodes }
        val fullEdges = ArrayList<OfflineRoadEdge>()
        val fullGeometry = ArrayList<GeoPoint>()
        var totalDistance = 0.0
        var totalDuration = 0.0
        var hasToll = false
        var hasFerry = false

        val firstSnap = findNearestNode(waypoints.first(), accessibleNodeList, MAX_SNAP_METERS) ?: return null
        val startConnectorDist = GeoMath.distanceMeters(waypoints.first(), GeoPoint(firstSnap.lat, firstSnap.lon))
        fullGeometry.add(waypoints.first())
        if (startConnectorDist > 2.0) {
            fullGeometry.add(GeoPoint(firstSnap.lat, firstSnap.lon))
            totalDistance += startConnectorDist
            totalDuration += startConnectorDist / connectorSpeedMps(options.mode)
        }

        var legStartNode = firstSnap
        for (wpIdx in 1 until waypoints.size) {
            val legDest = waypoints[wpIdx]
            val legEndNode = findNearestNode(legDest, accessibleNodeList, MAX_SNAP_METERS) ?: return null
            val legEdges = runAStarLeg(
                nodeMap = nodeMap,
                adj = adj,
                forbiddenTurns = forbiddenTurns,
                mandatoryTurns = mandatoryTurns,
                start = legStartNode,
                goal = legEndNode,
                options = options
            ) ?: return null

            for (edge in legEdges) {
                fullEdges.add(edge)
                if (edge.isToll) hasToll = true
                if (edge.isFerry) hasFerry = true
                totalDistance += edge.distanceMeters
                totalDuration += edge.distanceMeters / edgeSpeedMps(edge, options.mode)
                nodeMap[edge.to]?.let { toNode ->
                    val pt = GeoPoint(toNode.lat, toNode.lon)
                    if (fullGeometry.lastOrNull() != pt) fullGeometry.add(pt)
                }
            }
            legStartNode = legEndNode
        }

        val lastWp = waypoints.last()
        val endConnectorDist = GeoMath.distanceMeters(GeoPoint(legStartNode.lat, legStartNode.lon), lastWp)
        if (endConnectorDist > 2.0) {
            fullGeometry.add(lastWp)
            totalDistance += endConnectorDist
            totalDuration += endConnectorDist / connectorSpeedMps(options.mode)
        }
        if (fullGeometry.size < 2) return null

        val maneuvers = buildManeuvers(
            edges = fullEdges,
            nodeMap = nodeMap,
            geometry = fullGeometry,
            language = language,
            mode = options.mode
        )

        val summaryText = if (language == AppLanguage.TURKISH) {
            "Çevrim dışı rota (${graph.regionId})"
        } else {
            "Offline route (${graph.regionId})"
        }

        return NavigationRoute(
            id = "offline_${graph.regionId}_${System.currentTimeMillis()}",
            summary = summaryText,
            distanceMeters = totalDistance,
            durationSeconds = totalDuration.coerceAtLeast(10.0),
            trafficDelaySeconds = 0,
            geometry = fullGeometry,
            maneuvers = maneuvers,
            source = "ODAQ Offline",
            hasToll = hasToll,
            hasFerry = hasFerry,
            fetchedAtMillis = System.currentTimeMillis(),
            hasLiveTrafficData = false,
            trafficFreshness = RouteTrafficFreshness.OFFLINE
        )
    }

    private fun runAStarLeg(
        nodeMap: Map<Long, OfflineRoadNode>,
        adj: Map<Long, List<OfflineRoadEdge>>,
        forbiddenTurns: Map<Pair<Long, Long>, Set<Long>>,
        mandatoryTurns: Map<Pair<Long, Long>, Set<Long>>,
        start: OfflineRoadNode,
        goal: OfflineRoadNode,
        options: RouteOptions
    ): List<OfflineRoadEdge>? {
        if (start.id == goal.id) return emptyList()

        val maxSpeed = maxAdmissibleSpeedMps(options.mode)

        // State keyed by (nodeId, incomingWayId) so turn restrictions are exact
        data class StateKey(val nodeId: Long, val incomingWayId: Long)
        data class PQItem(val state: StateKey, val fScore: Double)

        val startState = StateKey(start.id, 0L)
        val openSet = PriorityQueue<PQItem>(compareBy { it.fScore })
        val gScore = HashMap<StateKey, Double>()
        val cameFrom = HashMap<StateKey, Pair<StateKey, OfflineRoadEdge>>()
        val closed = HashSet<StateKey>()

        gScore[startState] = 0.0
        val hStart = GeoMath.distanceMeters(start.lat, start.lon, goal.lat, goal.lon) / maxSpeed
        openSet.add(PQItem(startState, hStart))

        var goalStateReached: StateKey? = null
        var expansions = 0
        val maxExpansions = 180_000

        while (openSet.isNotEmpty() && expansions < maxExpansions) {
            val current = openSet.poll() ?: break
            if (current.state.nodeId == goal.id) {
                goalStateReached = current.state
                break
            }
            if (!closed.add(current.state)) continue
            expansions++

            val currentG = gScore[current.state] ?: continue
            val neighbors = adj[current.state.nodeId].orEmpty()
            val turnKey = if (current.state.incomingWayId != 0L) {
                current.state.incomingWayId to current.state.nodeId
            } else {
                null
            }
            val forbiddenTo = turnKey?.let { forbiddenTurns[it] }
            val mandatoryTo = turnKey?.let { mandatoryTurns[it] }

            for (edge in neighbors) {
                // Enforce OSM turn restrictions for vehicular/bike modes
                if (options.mode != TransportMode.WALK && edge.wayId != 0L && turnKey != null) {
                    if (forbiddenTo != null && edge.wayId in forbiddenTo) continue
                    if (mandatoryTo != null && edge.wayId !in mandatoryTo) continue
                }

                val nextState = StateKey(edge.to, edge.wayId)
                if (nextState in closed) continue

                val speedMps = edgeSpeedMps(edge, options.mode).coerceAtLeast(0.8)
                val tentativeG = currentG + (edge.distanceMeters / speedMps)
                if (tentativeG < (gScore[nextState] ?: Double.POSITIVE_INFINITY)) {
                    cameFrom[nextState] = current.state to edge
                    gScore[nextState] = tentativeG
                    val nextNode = nodeMap[edge.to] ?: continue
                    val h = GeoMath.distanceMeters(nextNode.lat, nextNode.lon, goal.lat, goal.lon) / maxSpeed
                    openSet.add(PQItem(nextState, tentativeG + h))
                }
            }
        }

        val finalState = goalStateReached ?: return null
        val path = ArrayList<OfflineRoadEdge>()
        var cursor = finalState
        while (cursor != startState) {
            val prev = cameFrom[cursor] ?: break
            path.add(prev.second)
            cursor = prev.first
        }
        path.reverse()
        return path
    }

    private fun findNearestNode(point: GeoPoint, nodes: List<OfflineRoadNode>, maxMeters: Double): OfflineRoadNode? {
        var best: OfflineRoadNode? = null
        var bestDist = maxMeters
        for (node in nodes) {
            val d = GeoMath.distanceMeters(point.lat, point.lon, node.lat, node.lon)
            if (d <= bestDist) {
                bestDist = d
                best = node
            }
        }
        return best
    }

    private fun buildManeuvers(
        edges: List<OfflineRoadEdge>,
        nodeMap: Map<Long, OfflineRoadNode>,
        geometry: List<GeoPoint>,
        language: AppLanguage,
        mode: TransportMode
    ): List<RouteManeuver> {
        val maneuvers = ArrayList<RouteManeuver>()
        if (edges.isEmpty()) {
            val lastPt = geometry.last()
            val arriveText = if (language == AppLanguage.TURKISH) "Hedefinize ulaştınız" else "You have arrived at your destination"
            maneuvers.add(
                RouteManeuver(
                    index = 0,
                    type = 4,
                    instruction = arriveText,
                    verbalPreInstruction = arriveText,
                    lengthMeters = 0.0,
                    timeSeconds = 0.0,
                    beginShapeIndex = geometry.lastIndex,
                    endShapeIndex = geometry.lastIndex,
                    lat = lastPt.lat,
                    lon = lastPt.lon
                )
            )
            return maneuvers
        }

        val geomOffset = if (geometry.size > edges.size + 1) 1 else 0
        var segDist = 0.0
        var segTime = 0.0
        var prevStreet = edges.first().streetName
        var prevBearing: Double? = null

        for (i in edges.indices) {
            val edge = edges[i]
            val fromNode = nodeMap[edge.from] ?: continue
            val toNode = nodeMap[edge.to] ?: continue
            val bearing = GeoMath.bearingDegrees(
                GeoPoint(fromNode.lat, fromNode.lon),
                GeoPoint(toNode.lat, toNode.lon)
            )
            val edgeTime = edge.distanceMeters / edgeSpeedMps(edge, mode).coerceAtLeast(0.8)
            val turnAngle = prevBearing?.let { GeoMath.angleDiffDegrees(it, bearing) } ?: 0.0
            val streetChanged = edge.streetName.isNotBlank() && edge.streetName != prevStreet
            val sharpTurn = abs(turnAngle) >= 35.0
            val shapeIdx = (i + geomOffset).coerceIn(0, geometry.lastIndex)

            // F02: Only attach genuine posted speed limit (never inferred road-class routing speed!)
            val genuineSpeedLimit = if (mode == TransportMode.DRIVE) edge.postedSpeedLimitKmh else null

            if (i == 0) {
                val startText = if (language == AppLanguage.TURKISH) {
                    if (edge.streetName.isNotBlank()) "${edge.streetName} üzerinden ilerleyin" else "Rotayı takip edin"
                } else {
                    if (edge.streetName.isNotBlank()) "Proceed on ${edge.streetName}" else "Follow the route"
                }
                maneuvers.add(
                    RouteManeuver(
                        index = 0,
                        type = 1,
                        instruction = startText,
                        verbalPreInstruction = startText,
                        streetName = edge.streetName,
                        lengthMeters = edge.distanceMeters,
                        timeSeconds = edgeTime,
                        beginShapeIndex = shapeIdx,
                        endShapeIndex = (shapeIdx + 1).coerceAtMost(geometry.lastIndex),
                        lat = fromNode.lat,
                        lon = fromNode.lon,
                        speedLimitKmh = genuineSpeedLimit
                    )
                )
            } else if (sharpTurn || streetChanged) {
                val (mType, dirTr, dirEn) = when {
                    turnAngle > 135.0 || turnAngle < -135.0 -> Triple(12, "U dönüşü yapın", "make a U-turn")
                    turnAngle > 35.0 -> Triple(10, "sağa dönün", "turn right")
                    turnAngle < -35.0 -> Triple(15, "sola dönün", "turn left")
                    else -> Triple(8, "düz devam edin", "continue straight")
                }
                val roadPart = edge.streetName.takeIf { it.isNotBlank() }
                val text = if (language == AppLanguage.TURKISH) {
                    if (roadPart != null) "$roadPart yönüne $dirTr" else dirTr.replaceFirstChar { it.uppercase() }
                } else {
                    if (roadPart != null) "${dirEn.replaceFirstChar { it.uppercase() }} onto $roadPart" else dirEn.replaceFirstChar { it.uppercase() }
                }

                if (maneuvers.isNotEmpty()) {
                    val last = maneuvers.removeAt(maneuvers.lastIndex)
                    maneuvers.add(last.copy(lengthMeters = segDist, timeSeconds = segTime, endShapeIndex = shapeIdx))
                }

                maneuvers.add(
                    RouteManeuver(
                        index = maneuvers.size,
                        type = mType,
                        instruction = text,
                        verbalPreInstruction = text,
                        streetName = edge.streetName,
                        lengthMeters = edge.distanceMeters,
                        timeSeconds = edgeTime,
                        beginShapeIndex = shapeIdx,
                        endShapeIndex = (shapeIdx + 1).coerceAtMost(geometry.lastIndex),
                        lat = fromNode.lat,
                        lon = fromNode.lon,
                        speedLimitKmh = genuineSpeedLimit
                    )
                )
                segDist = 0.0
                segTime = 0.0
                prevStreet = edge.streetName
            }

            segDist += edge.distanceMeters
            segTime += edgeTime
            prevBearing = bearing
        }

        // F09: Finalize the last driving maneuver before Arrival with its true accumulated distance/time/endShapeIndex
        if (maneuvers.isNotEmpty()) {
            val last = maneuvers.removeAt(maneuvers.lastIndex)
            maneuvers.add(
                last.copy(
                    lengthMeters = segDist.coerceAtLeast(last.lengthMeters),
                    timeSeconds = segTime.coerceAtLeast(last.timeSeconds),
                    endShapeIndex = geometry.lastIndex
                )
            )
        }

        val lastPt = geometry.last()
        val arriveText = if (language == AppLanguage.TURKISH) "Hedefinize ulaştınız" else "You have arrived at your destination"
        maneuvers.add(
            RouteManeuver(
                index = maneuvers.size,
                type = 4,
                instruction = arriveText,
                verbalPreInstruction = arriveText,
                streetName = "",
                lengthMeters = 0.0,
                timeSeconds = 0.0,
                beginShapeIndex = geometry.lastIndex,
                endShapeIndex = geometry.lastIndex,
                lat = lastPt.lat,
                lon = lastPt.lon
            )
        )
        return maneuvers
    }

    private val HIGHWAY_TYPES = setOf("motorway", "motorway_link", "trunk", "trunk_link")
}

/**
 * Genuine on-device A* road-graph router operating over verified downloaded OSM highway networks.
 * F08: Atomic temp-file write + integrity SHA-256 verification.
 * F09: Bounded memory cache, bbox pre-check, multi-waypoint & cross-adjacent-region merging.
 */
class OfflineRouterEngine(context: Context) {
    private val graphsDir = File(context.applicationContext.filesDir, "offline_graphs").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val graphCache = ConcurrentHashMap<String, Pair<Long, OfflineRoadGraph>>()

    /**
     * F08: Writes to temporary file, verifies decode & non-empty integrity, computes SHA-256,
     * and atomically swaps into place so previous valid graph is preserved on failure.
     */
    fun saveGraphAtomic(graph: OfflineRoadGraph): Pair<File, String> {
        require(graph.nodes.isNotEmpty() && graph.edges.isNotEmpty()) {
            "Offline graph must contain non-empty nodes and edges"
        }
        val target = File(graphsDir, "${graph.regionId}.json")
        val tmp = File(graphsDir, "${graph.regionId}.json.tmp")
        try {
            val encoded = json.encodeToString(graph)
            tmp.writeText(encoded)
            val checksum = sha256Of(tmp)
            // Verify readability before atomic swap
            val roundTrip = json.decodeFromString<OfflineRoadGraph>(tmp.readText())
            check(roundTrip.nodes.isNotEmpty() && roundTrip.edges.isNotEmpty()) { "Corrupt offline graph" }

            if (target.exists() && !tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            } else if (!target.exists() && !tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            graphCache[graph.regionId] = target.lastModified() to graph
            return target to checksum
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    fun verifyGraph(regionId: String, expectedSha256: String? = null): GraphVerificationResult {
        val file = File(graphsDir, "$regionId.json")
        if (!file.exists() || file.length() <= 0L) {
            return GraphVerificationResult(isValid = false)
        }
        return runCatching {
            val actualSha = sha256Of(file)
            if (!expectedSha256.isNullOrBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
                return GraphVerificationResult(isValid = false, sizeBytes = file.length(), sha256 = actualSha)
            }
            val graph = loadGraphCached(file) ?: return GraphVerificationResult(isValid = false)
            val valid = graph.nodes.isNotEmpty() && graph.edges.isNotEmpty()
            GraphVerificationResult(
                isValid = valid,
                nodeCount = graph.nodes.size,
                edgeCount = graph.edges.size,
                sizeBytes = file.length(),
                sha256 = actualSha
            )
        }.getOrElse { GraphVerificationResult(isValid = false) }
    }

    fun deleteGraph(regionId: String) {
        graphCache.remove(regionId)
        File(graphsDir, "$regionId.json").delete()
        File(graphsDir, "$regionId.json.tmp").delete()
    }

    fun clearAllGraphs(): Boolean {
        graphCache.clear()
        val files = graphsDir.listFiles().orEmpty()
        return files.all { it.delete() }
    }

    fun getGraphSizeBytes(regionId: String): Long {
        val f = File(graphsDir, "$regionId.json")
        return if (f.exists()) f.length() else 0L
    }

    suspend fun computeOfflineRoute(
        waypoints: List<GeoPoint>,
        options: RouteOptions,
        language: AppLanguage
    ): NavigationRoute? = withContext(Dispatchers.Default) {
        if (waypoints.size < 2) return@withContext null
        val files = graphsDir.listFiles()?.filter { it.extension == "json" }.orEmpty()
        if (files.isEmpty()) return@withContext null

        val loaded = files.mapNotNull { loadGraphCached(it) }
        // 1. Try single region graph containing all waypoints
        for (graph in loaded) {
            if (waypoints.all { graph.containsPointWithMargin(it) }) {
                val route = OfflineGraphPathfinder.computeRoute(graph, waypoints, options, language)
                if (route != null) return@withContext route
            }
        }

        // 2. If waypoints span multiple adjacent downloaded regions (e.g. Istanbul Europe + Asia),
        //    merge matching downloaded graphs seamlessly
        val relevant = loaded.filter { g -> waypoints.any { g.containsPointWithMargin(it) } }
        if (relevant.size >= 2) {
            val mergedNodes = HashMap<Long, OfflineRoadNode>()
            val mergedEdges = ArrayList<OfflineRoadEdge>()
            val mergedRestrictions = ArrayList<OfflineTurnRestriction>()
            for (g in relevant) {
                g.nodes.forEach { mergedNodes[it.id] = it }
                mergedEdges.addAll(g.edges)
                mergedRestrictions.addAll(g.turnRestrictions)
            }
            val mergedGraph = OfflineRoadGraph(
                regionId = relevant.joinToString("+") { it.regionId },
                nodes = mergedNodes.values.toList(),
                edges = mergedEdges,
                turnRestrictions = mergedRestrictions,
                minLat = relevant.minOf { it.minLat },
                minLon = relevant.minOf { it.minLon },
                maxLat = relevant.maxOf { it.maxLat },
                maxLon = relevant.maxOf { it.maxLon }
            )
            return@withContext OfflineGraphPathfinder.computeRoute(mergedGraph, waypoints, options, language)
        }
        null
    }

    private fun loadGraphCached(file: File): OfflineRoadGraph? {
        val regionId = file.nameWithoutExtension
        val mtime = file.lastModified()
        graphCache[regionId]?.let { (cachedMtime, graph) ->
            if (cachedMtime == mtime) return graph
        }
        val parsed = runCatching {
            json.decodeFromString<OfflineRoadGraph>(file.readText())
        }.getOrNull() ?: return null
        if (graphCache.size >= 4) graphCache.clear()
        graphCache[regionId] = mtime to parsed
        return parsed
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            var n: Int
            while (input.read(buf).also { n = it } != -1) {
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
