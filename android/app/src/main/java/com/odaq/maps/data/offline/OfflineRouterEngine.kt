package com.odaq.maps.data.offline

import android.content.Context
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.RouteManeuver
import com.odaq.maps.data.model.RouteOptions
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.PriorityQueue
import kotlin.math.abs

@Serializable
data class OfflineRoadNode(
    val id: Long,
    val lat: Double,
    val lon: Double
)

@Serializable
data class OfflineRoadEdge(
    val from: Long,
    val to: Long,
    val distanceMeters: Double,
    val streetName: String,
    val maxSpeedKmh: Int,
    val highwayType: String
)

@Serializable
data class OfflineRoadGraph(
    val regionId: String,
    val nodes: List<OfflineRoadNode>,
    val edges: List<OfflineRoadEdge>
)

/**
 * Genuine on-device A* road-graph router operating over downloaded OSM highway networks.
 * Used when the device has no internet connection and the user is inside a downloaded region.
 */
class OfflineRouterEngine(context: Context) {
    private val graphsDir = File(context.applicationContext.filesDir, "offline_graphs").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    fun saveGraph(graph: OfflineRoadGraph): File {
        val file = File(graphsDir, "${graph.regionId}.json")
        file.writeText(json.encodeToString(graph))
        return file
    }

    fun deleteGraph(regionId: String) {
        File(graphsDir, "$regionId.json").delete()
    }

    fun getGraphSizeBytes(regionId: String): Long {
        val f = File(graphsDir, "$regionId.json")
        return if (f.exists()) f.length() else 0L
    }

    suspend fun computeOfflineRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        options: RouteOptions,
        language: AppLanguage
    ): NavigationRoute? = withContext(Dispatchers.Default) {
        val files = graphsDir.listFiles()?.filter { it.extension == "json" }.orEmpty()
        for (file in files) {
            val graph = runCatching {
                json.decodeFromString<OfflineRoadGraph>(file.readText())
            }.getOrNull() ?: continue

            if (graph.nodes.isEmpty() || graph.edges.isEmpty()) continue
            val nodeMap = graph.nodes.associateBy { it.id }
            val startNode = findNearestNode(origin, graph.nodes, 5000.0) ?: continue
            val endNode = findNearestNode(destination, graph.nodes, 5000.0) ?: continue

            val route = runAStar(graph, nodeMap, startNode, endNode, origin, destination, options, language)
            if (route != null) return@withContext route
        }
        null
    }

    private fun findNearestNode(point: GeoPoint, nodes: List<OfflineRoadNode>, maxMeters: Double): OfflineRoadNode? {
        var best: OfflineRoadNode? = null
        var bestDist = maxMeters
        for (node in nodes) {
            val d = GeoMath.distanceMeters(point.lat, point.lon, node.lat, node.lon)
            if (d < bestDist) {
                bestDist = d
                best = node
            }
        }
        return best
    }

    private fun runAStar(
        graph: OfflineRoadGraph,
        nodeMap: Map<Long, OfflineRoadNode>,
        start: OfflineRoadNode,
        goal: OfflineRoadNode,
        rawOrigin: GeoPoint,
        rawDest: GeoPoint,
        options: RouteOptions,
        language: AppLanguage
    ): NavigationRoute? {
        val adj = HashMap<Long, MutableList<OfflineRoadEdge>>(graph.nodes.size)
        for (edge in graph.edges) {
            if (options.avoidHighways && edge.highwayType in setOf("motorway", "motorway_link", "trunk")) continue
            adj.getOrPut(edge.from) { ArrayList() }.add(edge)
        }

        val speedMultiplier = when (options.mode) {
            TransportMode.DRIVE -> 1.0
            TransportMode.BIKE -> 0.35
            TransportMode.WALK -> 0.12
        }

        data class PQItem(val nodeId: Long, val fScore: Double)
        val openSet = PriorityQueue<PQItem>(compareBy { it.fScore })
        val gScore = HashMap<Long, Double>()
        val cameFrom = HashMap<Long, Pair<Long, OfflineRoadEdge>>()
        val closed = HashSet<Long>()

        gScore[start.id] = 0.0
        val hStart = GeoMath.distanceMeters(start.lat, start.lon, goal.lat, goal.lon) / (25.0 * speedMultiplier)
        openSet.add(PQItem(start.id, hStart))

        while (openSet.isNotEmpty()) {
            val current = openSet.poll() ?: break
            if (current.nodeId == goal.id) break
            if (!closed.add(current.nodeId)) continue

            val neighbors = adj[current.nodeId].orEmpty()
            val currentG = gScore[current.nodeId] ?: continue

            for (edge in neighbors) {
                if (edge.to in closed) continue
                val speedMps = ((edge.maxSpeedKmh.coerceAtLeast(15)) / 3.6) * speedMultiplier
                val tentativeG = currentG + (edge.distanceMeters / speedMps)
                if (tentativeG < (gScore[edge.to] ?: Double.POSITIVE_INFINITY)) {
                    cameFrom[edge.to] = current.nodeId to edge
                    gScore[edge.to] = tentativeG
                    val nextNode = nodeMap[edge.to] ?: continue
                    val h = GeoMath.distanceMeters(nextNode.lat, nextNode.lon, goal.lat, goal.lon) / (25.0 * speedMultiplier)
                    openSet.add(PQItem(edge.to, tentativeG + h))
                }
            }
        }

        if (goal.id != start.id && !cameFrom.containsKey(goal.id)) return null

        val pathEdges = ArrayList<OfflineRoadEdge>()
        var cursor = goal.id
        while (cursor != start.id) {
            val prev = cameFrom[cursor] ?: break
            pathEdges.add(prev.second)
            cursor = prev.first
        }
        pathEdges.reverse()

        val geometry = ArrayList<GeoPoint>()
        geometry.add(rawOrigin)
        geometry.add(GeoPoint(start.lat, start.lon))
        for (edge in pathEdges) {
            nodeMap[edge.to]?.let { geometry.add(GeoPoint(it.lat, it.lon)) }
        }
        geometry.add(rawDest)

        val totalDist = pathEdges.sumOf { it.distanceMeters } +
            GeoMath.distanceMeters(rawOrigin.lat, rawOrigin.lon, start.lat, start.lon) +
            GeoMath.distanceMeters(goal.lat, goal.lon, rawDest.lat, rawDest.lon)
        val totalTime = gScore[goal.id] ?: (totalDist / 11.0)

        val maneuvers = buildManeuvers(pathEdges, nodeMap, geometry, language, speedMultiplier)

        val summaryText = if (language == AppLanguage.TURKISH) {
            "Çevrim dışı rota (${graph.regionId})"
        } else {
            "Offline route (${graph.regionId})"
        }

        return NavigationRoute(
            id = "offline_${System.currentTimeMillis()}",
            summary = summaryText,
            distanceMeters = totalDist,
            durationSeconds = totalTime.coerceAtLeast(30.0),
            trafficDelaySeconds = 0,
            geometry = geometry,
            maneuvers = maneuvers,
            source = "ODAQ Offline"
        )
    }

    private fun buildManeuvers(
        edges: List<OfflineRoadEdge>,
        nodeMap: Map<Long, OfflineRoadNode>,
        geometry: List<GeoPoint>,
        language: AppLanguage,
        speedMultiplier: Double
    ): List<RouteManeuver> {
        val maneuvers = ArrayList<RouteManeuver>()
        if (edges.isEmpty()) return maneuvers

        var segDist = 0.0
        var segTime = 0.0
        var segStartIndex = 1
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

            val turnAngle = prevBearing?.let { GeoMath.angleDiffDegrees(it, bearing) } ?: 0.0
            val streetChanged = edge.streetName.isNotBlank() && edge.streetName != prevStreet
            val sharpTurn = abs(turnAngle) >= 35.0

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
                        timeSeconds = edge.distanceMeters / (((edge.maxSpeedKmh / 3.6) * speedMultiplier).coerceAtLeast(1.2)),
                        beginShapeIndex = 1,
                        endShapeIndex = 2,
                        lat = fromNode.lat,
                        lon = fromNode.lon,
                        speedLimitKmh = edge.maxSpeedKmh
                    )
                )
            } else if (sharpTurn || streetChanged) {
                val (mType, dirTr, dirEn) = when {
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

                // Update previous maneuver length
                if (maneuvers.isNotEmpty()) {
                    val last = maneuvers.removeAt(maneuvers.lastIndex)
                    maneuvers.add(last.copy(lengthMeters = segDist, timeSeconds = segTime, endShapeIndex = i + 1))
                }

                maneuvers.add(
                    RouteManeuver(
                        index = maneuvers.size,
                        type = mType,
                        instruction = text,
                        verbalPreInstruction = text,
                        streetName = edge.streetName,
                        lengthMeters = edge.distanceMeters,
                        timeSeconds = edge.distanceMeters / (((edge.maxSpeedKmh / 3.6) * speedMultiplier).coerceAtLeast(1.2)),
                        beginShapeIndex = i + 1,
                        endShapeIndex = (i + 2).coerceAtMost(geometry.lastIndex),
                        lat = fromNode.lat,
                        lon = fromNode.lon,
                        speedLimitKmh = edge.maxSpeedKmh
                    )
                )
                segDist = 0.0
                segTime = 0.0
                segStartIndex = i + 1
                prevStreet = edge.streetName
            }

            segDist += edge.distanceMeters
            segTime += edge.distanceMeters / (((edge.maxSpeedKmh / 3.6) * speedMultiplier).coerceAtLeast(1.2))
            prevBearing = bearing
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
}
