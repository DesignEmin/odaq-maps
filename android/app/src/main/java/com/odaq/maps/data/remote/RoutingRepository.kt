package com.odaq.maps.data.remote

import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqPreferences
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.LaneGuidance
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.RouteManeuver
import com.odaq.maps.data.model.RouteOptions
import com.odaq.maps.data.model.TrafficDelaySegment
import com.odaq.maps.data.model.TrafficSeverity
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.data.offline.OfflineRouterEngine
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale

class RoutingRepository(
    private val httpClient: OkHttpClient,
    private val prefs: OdaqPreferences,
    private val offlineRouter: OfflineRouterEngine
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * Calculates primary + alternative routes:
     * 1. If online + TomTom API key configured + quota available + traffic enabled -> TomTom Traffic-Aware Routing.
     * 2. Otherwise if online -> Valhalla FOSSGIS Open-Source Turn-by-Turn Engine (native Turkish & English).
     * 3. If offline -> On-device ODAQ Offline A* Road Graph Router.
     */
    suspend fun calculateRoutes(
        waypoints: List<PlaceResult>,
        options: RouteOptions,
        language: AppLanguage,
        isOnline: Boolean
    ): List<NavigationRoute> = withContext(Dispatchers.IO) {
        if (waypoints.size < 2) return@withContext emptyList()

        if (!isOnline) {
            val offline = offlineRouter.computeOfflineRoute(
                origin = GeoPoint(waypoints.first().lat, waypoints.first().lon),
                destination = GeoPoint(waypoints.last().lat, waypoints.last().lon),
                options = options,
                language = language
            )
            return@withContext listOfNotNull(offline?.copy(waypoints = waypoints))
        }

        // 1. Try TomTom live traffic-aware routing if API key is present & within free quota
        val apiKey = prefs.tomTomApiKey
        if (options.useLiveTraffic && apiKey.isNotBlank() && prefs.hasTomTomQuotaRemaining(1)) {
            val tomTomRoutes = runCatching {
                fetchTomTomRoutes(waypoints, options, language, apiKey)
            }.getOrDefault(emptyList())
            if (tomTomRoutes.isNotEmpty()) {
                return@withContext tomTomRoutes.map { it.copy(waypoints = waypoints) }
            }
        }

        // 2. Primary free open-source engine: Valhalla (MIT, native Turkish TTS & maneuvers)
        val valhallaRoutes = runCatching {
            fetchValhallaRoutes(waypoints, options, language)
        }.getOrDefault(emptyList())

        if (valhallaRoutes.isNotEmpty()) {
            return@withContext valhallaRoutes.map { it.copy(waypoints = waypoints) }
        }

        // 3. Fallback to offline router if remote APIs are temporarily unreachable
        val fallback = offlineRouter.computeOfflineRoute(
            origin = GeoPoint(waypoints.first().lat, waypoints.first().lon),
            destination = GeoPoint(waypoints.last().lat, waypoints.last().lon),
            options = options,
            language = language
        )
        listOfNotNull(fallback?.copy(waypoints = waypoints))
    }

    private fun fetchValhallaRoutes(
        waypoints: List<PlaceResult>,
        options: RouteOptions,
        language: AppLanguage
    ): List<NavigationRoute> {
        val costingOptions = buildJsonObject {
            put(options.mode.valhallaCosting, buildJsonObject {
                if (options.mode == TransportMode.DRIVE) {
                    if (options.avoidTolls) put("use_tolls", 0.0)
                    if (options.avoidHighways) put("use_highways", 0.0)
                    if (options.avoidFerries) put("use_ferry", 0.0)
                } else {
                    if (options.avoidFerries) put("use_ferry", 0.0)
                }
            })
        }

        val payload = buildJsonObject {
            put("locations", buildJsonArray {
                waypoints.forEachIndexed { index, wp ->
                    add(buildJsonObject {
                        put("lat", wp.lat)
                        put("lon", wp.lon)
                        put("type", if (index == 0 || index == waypoints.lastIndex) "break" else "break_through")
                    })
                }
            })
            put("costing", options.mode.valhallaCosting)
            put("costing_options", costingOptions)
            put("alternates", 2)
            put("directions_options", buildJsonObject {
                put("units", "kilometers")
                put("language", language.localeTag)
            })
        }

        val req = Request.Builder()
            .url("https://valhalla1.openstreetmap.de/route")
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val raw = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(raw).jsonObject
            val routes = ArrayList<NavigationRoute>()

            root["trip"]?.jsonObject?.let { trip ->
                parseValhallaTrip(trip, "valhalla_primary", 0, language)?.let { routes.add(it) }
            }
            root["alternates"]?.jsonArray?.forEachIndexed { idx, alt ->
                alt.jsonObject["trip"]?.jsonObject?.let { altTrip ->
                    parseValhallaTrip(altTrip, "valhalla_alt_$idx", idx + 1, language)?.let { routes.add(it) }
                }
            }
            return routes
        }
    }

    private fun parseValhallaTrip(
        trip: JsonObject,
        id: String,
        altIndex: Int,
        language: AppLanguage
    ): NavigationRoute? {
        val summary = trip["summary"]?.jsonObject ?: return null
        val legs = trip["legs"]?.jsonArray ?: return null
        val fullGeometry = ArrayList<GeoPoint>()
        val allManeuvers = ArrayList<RouteManeuver>()
        var shapeOffset = 0
        var hasToll = summary["has_toll"]?.jsonPrimitive?.content == "true"
        var hasFerry = summary["has_ferry"]?.jsonPrimitive?.content == "true"

        for (legElem in legs) {
            val leg = legElem.jsonObject
            val shape = leg["shape"]?.jsonPrimitive?.content ?: continue
            val legPoints = GeoMath.decodePolyline(shape, precision = 1e6)
            if (legPoints.isEmpty()) continue

            val legManeuvers = leg["maneuvers"]?.jsonArray.orEmpty()
            for (mElem in legManeuvers) {
                val m = mElem.jsonObject
                val beginIdx = (m["begin_shape_index"]?.jsonPrimitive?.intOrNull ?: 0)
                    .coerceIn(0, legPoints.lastIndex)
                val endIdx = (m["end_shape_index"]?.jsonPrimitive?.intOrNull ?: beginIdx)
                    .coerceIn(0, legPoints.lastIndex)
                val pt = legPoints[beginIdx]
                val street = m["street_names"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content.orEmpty()
                val instruction = m["instruction"]?.jsonPrimitive?.content.orEmpty()
                val verbalPre = m["verbal_pre_transition_instruction"]?.jsonPrimitive?.content ?: instruction
                val verbalPost = m["verbal_post_transition_instruction"]?.jsonPrimitive?.content.orEmpty()
                val lengthKm = m["length"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val timeSec = m["time"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val type = m["type"]?.jsonPrimitive?.intOrNull ?: 8
                val roundaboutExit = m["roundabout_exit_count"]?.jsonPrimitive?.intOrNull
                if (m["toll"]?.jsonPrimitive?.content == "true") hasToll = true
                if (m["ferry"]?.jsonPrimitive?.content == "true") hasFerry = true

                // Derive lane hints for complex highway ramps/turns when Valhalla flags turn direction
                val inferredLanes = inferBasicLanesFromManeuver(type)

                allManeuvers.add(
                    RouteManeuver(
                        index = allManeuvers.size,
                        type = type,
                        instruction = instruction,
                        verbalPreInstruction = verbalPre,
                        verbalPostInstruction = verbalPost,
                        streetName = street,
                        lengthMeters = lengthKm * 1000.0,
                        timeSeconds = timeSec,
                        beginShapeIndex = shapeOffset + beginIdx,
                        endShapeIndex = shapeOffset + endIdx,
                        lat = pt.lat,
                        lon = pt.lon,
                        roundaboutExitCount = roundaboutExit,
                        lanes = inferredLanes
                    )
                )
            }
            fullGeometry.addAll(legPoints)
            shapeOffset += legPoints.size
        }

        if (fullGeometry.size < 2) return null

        val distMeters = (summary["length"]?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1000.0
        val durationSec = summary["time"]?.jsonPrimitive?.doubleOrNull ?: 0.0

        val mainStreet = allManeuvers
            .filter { it.streetName.isNotBlank() }
            .maxByOrNull { it.lengthMeters }
            ?.streetName
            .orEmpty()

        val routeLabel = if (mainStreet.isNotBlank()) {
            if (language == AppLanguage.TURKISH) "$mainStreet üzerinden" else "Via $mainStreet"
        } else {
            if (language == AppLanguage.TURKISH) "Rota ${altIndex + 1}" else "Route ${altIndex + 1}"
        }

        return NavigationRoute(
            id = id,
            summary = routeLabel,
            distanceMeters = distMeters,
            durationSeconds = durationSec,
            trafficDelaySeconds = 0,
            geometry = fullGeometry,
            maneuvers = allManeuvers,
            source = "Valhalla",
            hasToll = hasToll,
            hasFerry = hasFerry
        )
    }

    private fun fetchTomTomRoutes(
        waypoints: List<PlaceResult>,
        options: RouteOptions,
        language: AppLanguage,
        apiKey: String
    ): List<NavigationRoute> {
        val locationsPath = waypoints.joinToString(":") {
            String.format(Locale.US, "%.6f,%.6f", it.lat, it.lon)
        }
        val urlBuilder = "https://api.tomtom.com/routing/1/calculateRoute/$locationsPath/json"
            .toHttpUrl().newBuilder()
            .addQueryParameter("key", apiKey)
            .addQueryParameter("traffic", "true")
            .addQueryParameter("travelMode", options.mode.tomtomMode)
            .addQueryParameter("routeType", "fastest")
            .addQueryParameter("maxAlternatives", "2")
            .addQueryParameter("instructionsType", "text")
            .addQueryParameter("language", language.localeTag)
            .addQueryParameter("sectionType", "traffic")
            .addQueryParameter("sectionType", "tollRoad")
            .addQueryParameter("sectionType", "ferry")
            .addQueryParameter("computeTravelTimeFor", "all")

        if (options.avoidTolls) urlBuilder.addQueryParameter("avoid", "tollRoads")
        if (options.avoidHighways) urlBuilder.addQueryParameter("avoid", "motorways")
        if (options.avoidFerries) urlBuilder.addQueryParameter("avoid", "ferries")

        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .build()

        prefs.incrementTomTomUsage(1)
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val routesArr = root["routes"]?.jsonArray ?: return emptyList()

            return routesArr.mapIndexedNotNull { idx, rElem ->
                parseTomTomRoute(rElem.jsonObject, idx, language)
            }
        }
    }

    private fun parseTomTomRoute(
        routeObj: JsonObject,
        idx: Int,
        language: AppLanguage
    ): NavigationRoute? {
        val summary = routeObj["summary"]?.jsonObject ?: return null
        val legs = routeObj["legs"]?.jsonArray ?: return null
        val geometry = ArrayList<GeoPoint>()
        for (leg in legs) {
            val points = leg.jsonObject["points"]?.jsonArray.orEmpty()
            for (pt in points) {
                val p = pt.jsonObject
                val lat = p["latitude"]?.jsonPrimitive?.doubleOrNull ?: continue
                val lon = p["longitude"]?.jsonPrimitive?.doubleOrNull ?: continue
                geometry.add(GeoPoint(lat, lon))
            }
        }
        if (geometry.size < 2) return null

        val instructions = routeObj["guidance"]?.jsonObject?.get("instructions")?.jsonArray.orEmpty()
        val maneuvers = instructions.mapIndexedNotNull { i, instrEl ->
            val instr = instrEl.jsonObject
            val pt = instr["point"]?.jsonObject ?: return@mapIndexedNotNull null
            val lat = pt["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapIndexedNotNull null
            val lon = pt["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapIndexedNotNull null
            val message = instr["message"]?.jsonPrimitive?.content.orEmpty()
            val street = instr["street"]?.jsonPrimitive?.content.orEmpty()
            val rawManeuver = instr["maneuver"]?.jsonPrimitive?.content.orEmpty()
            val mappedType = mapTomTomManeuverType(rawManeuver)
            val exitNumber = instr["roundaboutExitNumber"]?.jsonPrimitive?.intOrNull
            val distOffset = instr["routeOffsetInMeters"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val nextOffset = instructions.getOrNull(i + 1)?.jsonObject
                ?.get("routeOffsetInMeters")?.jsonPrimitive?.doubleOrNull ?: distOffset
            val timeOffset = instr["travelTimeInSeconds"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val nextTime = instructions.getOrNull(i + 1)?.jsonObject
                ?.get("travelTimeInSeconds")?.jsonPrimitive?.doubleOrNull ?: timeOffset

            val shapeIdx = GeoMath.snapToRoute(GeoPoint(lat, lon), geometry).closestIndex
            RouteManeuver(
                index = i,
                type = mappedType,
                instruction = message,
                verbalPreInstruction = message,
                streetName = street,
                lengthMeters = (nextOffset - distOffset).coerceAtLeast(0.0),
                timeSeconds = (nextTime - timeOffset).coerceAtLeast(0.0),
                beginShapeIndex = shapeIdx,
                endShapeIndex = shapeIdx,
                lat = lat,
                lon = lon,
                roundaboutExitCount = exitNumber,
                lanes = inferBasicLanesFromManeuver(mappedType)
            )
        }

        val sections = routeObj["sections"]?.jsonArray.orEmpty()
        val trafficSegments = ArrayList<TrafficDelaySegment>()
        var hasToll = false
        var hasFerry = false

        for (secEl in sections) {
            val sec = secEl.jsonObject
            val secType = sec["sectionType"]?.jsonPrimitive?.content
            val startIdx = sec["startPointIndex"]?.jsonPrimitive?.intOrNull ?: continue
            val endIdx = sec["endPointIndex"]?.jsonPrimitive?.intOrNull ?: continue
            when (secType) {
                "TRAFFIC" -> {
                    val mag = sec["magnitudeOfDelay"]?.jsonPrimitive?.intOrNull ?: 1
                    val delay = sec["delayInSeconds"]?.jsonPrimitive?.intOrNull ?: 0
                    val sev = when {
                        mag >= 3 -> TrafficSeverity.HEAVY
                        mag == 2 -> TrafficSeverity.MODERATE
                        else -> TrafficSeverity.FREE
                    }
                    trafficSegments.add(TrafficDelaySegment(startIdx, endIdx, sev, delay))
                }
                "TOLL_ROAD" -> hasToll = true
                "FERRY" -> hasFerry = true
            }
        }

        val lengthMeters = summary["lengthInMeters"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val travelSec = summary["travelTimeInSeconds"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val delaySec = summary["trafficDelayInSeconds"]?.jsonPrimitive?.intOrNull ?: 0
        val mainRoad = maneuvers.firstOrNull { it.streetName.isNotBlank() }?.streetName.orEmpty()
        val label = if (mainRoad.isNotBlank()) {
            if (language == AppLanguage.TURKISH) "$mainRoad (Canlı Trafik)" else "Via $mainRoad (Live Traffic)"
        } else {
            if (language == AppLanguage.TURKISH) "En Hızlı Rota ${idx + 1}" else "Fastest Route ${idx + 1}"
        }

        return NavigationRoute(
            id = "tomtom_$idx",
            summary = label,
            distanceMeters = lengthMeters,
            durationSeconds = travelSec,
            trafficDelaySeconds = delaySec,
            geometry = geometry,
            maneuvers = maneuvers,
            source = "TomTom Traffic",
            trafficSegments = trafficSegments,
            hasToll = hasToll,
            hasFerry = hasFerry
        )
    }

    private fun mapTomTomManeuverType(raw: String): Int = when {
        raw.contains("ARRIVE") -> 4
        raw.contains("ROUNDABOUT") -> 26
        raw.contains("TURN_RIGHT") || raw.contains("SHARP_RIGHT") -> 10
        raw.contains("BEAR_RIGHT") || raw.contains("KEEP_RIGHT") || raw.contains("EXIT_RIGHT") -> 9
        raw.contains("TURN_LEFT") || raw.contains("SHARP_LEFT") -> 15
        raw.contains("BEAR_LEFT") || raw.contains("KEEP_LEFT") || raw.contains("EXIT_LEFT") -> 16
        raw.contains("MAKE_UTURN") -> 12
        else -> 8
    }

    private fun inferBasicLanesFromManeuver(valhallaType: Int): List<LaneGuidance> = when (valhallaType) {
        10, 11, 20, 23 -> listOf(
            LaneGuidance(listOf("straight"), false),
            LaneGuidance(listOf("straight", "right"), true),
            LaneGuidance(listOf("right"), true)
        )
        14, 15, 21, 24 -> listOf(
            LaneGuidance(listOf("left"), true),
            LaneGuidance(listOf("left", "straight"), true),
            LaneGuidance(listOf("straight"), false)
        )
        else -> emptyList()
    }
}
