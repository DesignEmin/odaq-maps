package com.odaq.maps.data.remote

import com.odaq.maps.BuildConfig
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.LaneGuidance
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.RouteManeuver
import com.odaq.maps.data.model.RouteOptions
import com.odaq.maps.data.model.RouteTrafficFreshness
import com.odaq.maps.data.model.TrafficDelaySegment
import com.odaq.maps.data.model.TrafficSeverity
import com.odaq.maps.data.model.TransitLeg
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.data.offline.OfflineRouterEngine
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.pow

class RoutingRepository(
    private val httpClient: OkHttpClient,
    private val proxyClient: OdaqProxyClient,
    private val offlineRouter: OfflineRouterEngine
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val localClockFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    /**
     * Calculates primary + alternative routes:
     * 0. If mode == TRANSIT -> Real GTFS public transit (Bus, Metro, Tram, Rail, Ferry) via Transitous (MOTIS).
     * 1. If online + ODAQ Proxy TomTom Orbis Routing active + options.useLiveTraffic -> TomTom Orbis Traffic-Aware Routing.
     * 2. Otherwise if online -> Valhalla FOSSGIS Open-Source Turn-by-Turn Engine (native Turkish & English).
     * 3. If offline (or online failure) -> On-device ODAQ Offline Router across full ordered waypoints (F09).
     */
    suspend fun calculateRoutes(
        waypoints: List<PlaceResult>,
        options: RouteOptions,
        language: AppLanguage,
        isOnline: Boolean
    ): List<NavigationRoute> = withContext(Dispatchers.IO) {
        if (waypoints.size < 2) return@withContext emptyList()
        val geoWaypoints = waypoints.map { GeoPoint(it.lat, it.lon) }

        // 0. Public Transit / Bus (real GTFS schedules via open-source Transitous / MOTIS — Ankara EGO, Istanbul IETT, Izmir ESHOT & worldwide)
        if (options.mode == TransportMode.TRANSIT) {
            if (!isOnline) return@withContext emptyList()
            val transitRoutes = runCatching {
                fetchTransitousRoutes(waypoints.first(), waypoints.last(), language)
            }.getOrDefault(emptyList())
            return@withContext transitRoutes.map { it.copy(waypoints = waypoints) }
        }

        if (!isOnline) {
            val offline = offlineRouter.computeOfflineRoute(
                waypoints = geoWaypoints,
                options = options,
                language = language
            )
            return@withContext listOfNotNull(offline?.copy(waypoints = waypoints))
        }

        // 1. Try server-proxied TomTom Orbis live traffic-aware routing (independent of map traffic overlay! F11)
        val cfg = proxyClient.refreshConfig(force = false)
        if (options.useLiveTraffic && !cfg.maintenanceMode && cfg.features.orbisRouting) {
            val tomTomRoutes = runCatching {
                fetchProxyOrbisRoutes(waypoints, options, language)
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

        // 3. Fallback to verified offline router if remote APIs are temporarily unreachable
        val fallback = offlineRouter.computeOfflineRoute(
            waypoints = geoWaypoints,
            options = options,
            language = language
        )
        listOfNotNull(fallback?.copy(waypoints = waypoints))
    }

    private suspend fun executeCancellable(req: Request): Pair<Int, String> {
        val call = httpClient.newCall(req)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val body = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                        if (cont.isActive) cont.resume(resp.code to body)
                    }
                }
            })
        }
    }

    private suspend fun fetchValhallaRoutes(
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

        val (code, raw) = executeCancellable(req)
        if (code !in 200..299 || raw.isBlank()) return emptyList()
        return parseValhallaResponse(raw, language)
    }

    internal fun parseValhallaResponse(raw: String, language: AppLanguage): List<NavigationRoute> {
        val root = json.parseToJsonElement(raw).jsonObject
        val routes = ArrayList<NavigationRoute>()
        val now = System.currentTimeMillis()

        root["trip"]?.jsonObject?.let { trip ->
            parseValhallaTrip(trip, "valhalla_primary_$now", 0, language, now)?.let { routes.add(it) }
        }
        root["alternates"]?.jsonArray?.forEachIndexed { idx, alt ->
            alt.jsonObject["trip"]?.jsonObject?.let { altTrip ->
                parseValhallaTrip(altTrip, "valhalla_alt_${idx}_$now", idx + 1, language, now)?.let { routes.add(it) }
            }
        }
        return routes
    }

    private fun parseValhallaTrip(
        trip: JsonObject,
        id: String,
        altIndex: Int,
        language: AppLanguage,
        fetchedAtMillis: Long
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

                // F01: Parse ONLY genuine provider lane arrays; never fabricate lanes from maneuver type
                val realLanes = parseProviderLanes(m["lanes"] as? JsonArray)
                // F02: Parse ONLY genuine posted speed limits if provided
                val speedLimit = m["speed_limit"]?.jsonPrimitive?.intOrNull?.takeIf { it in 5..160 }
                    ?: GeoMath.parseOsmMaxSpeedKmh(m["max_speed"]?.jsonPrimitive?.content)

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
                        lanes = realLanes,
                        speedLimitKmh = speedLimit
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
            hasFerry = hasFerry,
            fetchedAtMillis = fetchedAtMillis,
            hasLiveTrafficData = false,
            trafficFreshness = RouteTrafficFreshness.ESTIMATED
        )
    }

    private suspend fun fetchProxyOrbisRoutes(
        waypoints: List<PlaceResult>,
        options: RouteOptions,
        language: AppLanguage
    ): List<NavigationRoute> {
        val locationsPath = waypoints.joinToString(":") {
            String.format(Locale.US, "%.6f,%.6f", it.lat, it.lon)
        }
        val url = proxyClient.getRouteUrl(
            locations = locationsPath,
            mode = options.mode.tomtomMode,
            langTag = language.localeTag,
            avoidTolls = options.avoidTolls,
            avoidHighways = options.avoidHighways,
            avoidFerries = options.avoidFerries
        )

        val (code, body) = proxyClient.executeGetCancellable(url)
        if (code !in 200..299 || body.isBlank()) return emptyList()
        return parseTomTomResponse(body, language)
    }

    internal fun parseTomTomResponse(body: String, language: AppLanguage): List<NavigationRoute> {
        val root = json.parseToJsonElement(body).jsonObject
        val routesArr = root["routes"]?.jsonArray ?: return emptyList()
        val now = System.currentTimeMillis()
        return routesArr.mapIndexedNotNull { idx, rElem ->
            parseTomTomRoute(rElem.jsonObject, idx, language, now)
        }
    }

    private fun parseTomTomRoute(
        routeObj: JsonObject,
        idx: Int,
        language: AppLanguage,
        fetchedAtMillis: Long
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
        val cumDist = GeoMath.computeCumulativeDistances(geometry)
        var lastIdx = 0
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

            val snap = GeoMath.snapToRouteWithProgress(GeoPoint(lat, lon), geometry, cumDist, lastIdx)
            val shapeIdx = snap.closestIndex
            lastIdx = shapeIdx

            // F01: Only genuine provider lane guidance arrays
            val realLanes = parseProviderLanes(instr["lanes"] as? JsonArray)
            // F02: Only genuine posted speed limit if TomTom returns speedLimitInKmh
            val speedLimit = instr["speedLimitInKmh"]?.jsonPrimitive?.intOrNull?.takeIf { it in 5..160 }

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
                lanes = realLanes,
                speedLimitKmh = speedLimit
            )
        }.let { list ->
            // Populate endShapeIndex from next maneuver's beginShapeIndex for accurate ETA proration
            list.mapIndexed { i, m ->
                val endIdx = list.getOrNull(i + 1)?.beginShapeIndex ?: geometry.lastIndex
                m.copy(endShapeIndex = endIdx.coerceAtLeast(m.beginShapeIndex))
            }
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
            id = "tomtom_${idx}_$fetchedAtMillis",
            summary = label,
            distanceMeters = lengthMeters,
            durationSeconds = travelSec,
            trafficDelaySeconds = delaySec,
            geometry = geometry,
            maneuvers = maneuvers,
            source = "TomTom Traffic",
            trafficSegments = trafficSegments,
            hasToll = hasToll,
            hasFerry = hasFerry,
            fetchedAtMillis = fetchedAtMillis,
            hasLiveTrafficData = true,
            trafficFreshness = RouteTrafficFreshness.LIVE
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

    companion object {
        /**
         * F01: Parses real provider lane guidance arrays (TomTom / Valhalla / OSRM-compatible schemas).
         * Preserves all painted directions per lane and the active/valid subset without fabricating anything.
         */
        fun parseProviderLanes(lanesArray: JsonArray?): List<LaneGuidance> {
            if (lanesArray == null || lanesArray.isEmpty()) return emptyList()
            val result = ArrayList<LaneGuidance>(lanesArray.size)
            for (el in lanesArray) {
                val obj = el as? JsonObject ?: continue
                val rawDirs = (obj["directions"] as? JsonArray ?: obj["indications"] as? JsonArray)
                    ?.mapNotNull { normalizeLaneDirection(it.jsonPrimitive.content) }
                    ?.distinct()
                    .orEmpty()
                if (rawDirs.isEmpty()) continue

                val recommendedSingle = obj["recommendedDirection"]?.jsonPrimitive?.content
                    ?.let { normalizeLaneDirection(it) }
                val activeList = (obj["activeDirections"] as? JsonArray ?: obj["active"] as? JsonArray)
                    ?.mapNotNull { normalizeLaneDirection(it.jsonPrimitive.content) }
                    ?.distinct()
                    .orEmpty()
                    .ifEmpty { listOfNotNull(recommendedSingle) }

                val validFlag = obj["valid"]?.jsonPrimitive?.booleanOrNull
                    ?: obj["isValid"]?.jsonPrimitive?.booleanOrNull
                    ?: activeList.isNotEmpty()

                val effectiveActive = when {
                    activeList.isNotEmpty() -> activeList.filter { it in rawDirs }.ifEmpty { activeList }
                    validFlag -> rawDirs
                    else -> emptyList()
                }
                result.add(
                    LaneGuidance(
                        directions = rawDirs,
                        isValid = validFlag || effectiveActive.isNotEmpty(),
                        activeDirections = effectiveActive
                    )
                )
            }
            return result
        }

        fun normalizeLaneDirection(raw: String): String? = when (raw.trim().lowercase(Locale.US)) {
            "straight", "through", "go_straight", "none" -> "straight"
            "slight_left", "slight left", "bear_left", "keep_left" -> "slight_left"
            "left", "turn_left" -> "left"
            "sharp_left", "sharp left" -> "sharp_left"
            "slight_right", "slight right", "bear_right", "keep_right" -> "slight_right"
            "right", "turn_right" -> "right"
            "sharp_right", "sharp right" -> "sharp_right"
            "uturn_left", "u_turn_left", "uturn", "u_turn", "reverse" -> "uturn_left"
            "uturn_right", "u_turn_right" -> "uturn_right"
            else -> null
        }

        private val transitJson = Json { ignoreUnknownKeys = true; isLenient = true }
        private val localTimeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

        private fun formatIsoToLocalTime(iso: String?, zoneId: ZoneId): String {
            if (iso.isNullOrBlank()) return ""
            return runCatching {
                Instant.parse(iso).atZone(zoneId).format(localTimeFmt)
            }.getOrDefault("")
        }

        /**
         * Parses real MOTIS / Transitous GTFS itineraries (Bus, Metro, Tram, Rail, Ferry + Walk transfers)
         * into ODAQ NavigationRoute models with exact line numbers, stop names, local times, and decoded geometry.
         */
        fun parseTransitousResponse(
            raw: String,
            language: AppLanguage,
            zoneId: ZoneId = ZoneId.systemDefault()
        ): List<NavigationRoute> {
            val root = transitJson.parseToJsonElement(raw).jsonObject
            val itineraries = root["itineraries"]?.jsonArray.orEmpty()
            if (itineraries.isEmpty()) return emptyList()

            val tr = language == AppLanguage.TURKISH
            val now = System.currentTimeMillis()
            val results = ArrayList<NavigationRoute>()

            itineraries.take(4).forEachIndexed { idx, elem ->
                val it = elem.jsonObject
                val durationSec = it["duration"]?.jsonPrimitive?.doubleOrNull ?: return@forEachIndexed
                val transfers = it["transfers"]?.jsonPrimitive?.intOrNull ?: 0
                val rawLegs = it["legs"]?.jsonArray.orEmpty()
                if (rawLegs.isEmpty()) return@forEachIndexed

                val fullGeometry = ArrayList<GeoPoint>()
                val maneuvers = ArrayList<RouteManeuver>()
                val transitLegs = ArrayList<TransitLeg>()
                var totalDistanceMeters = 0.0
                var hasFerry = false

                for (legElem in rawLegs) {
                    val lg = legElem.jsonObject
                    val mode = lg["mode"]?.jsonPrimitive?.content?.uppercase(Locale.US) ?: "WALK"
                    val lineName = lg["routeShortName"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val headsign = lg["headsign"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val legDurSec = lg["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val fromObj = lg["from"]?.jsonObject
                    val toObj = lg["to"]?.jsonObject
                    val fromName = fromObj?.get("name")?.jsonPrimitive?.content?.trim().orEmpty()
                    val toName = toObj?.get("name")?.jsonPrimitive?.content?.trim().orEmpty()
                    val depLabel = formatIsoToLocalTime(fromObj?.get("departure")?.jsonPrimitive?.content, zoneId)
                    val arrLabel = formatIsoToLocalTime(toObj?.get("arrival")?.jsonPrimitive?.content, zoneId)
                    val colorHex = lg["routeColor"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotBlank() }
                    val intermediateCount = lg["intermediateStops"]?.jsonArray?.size ?: 0
                    val stopCount = if (mode == "WALK") 0 else intermediateCount + 1
                    if (mode == "FERRY") hasFerry = true

                    val legGeomObj = lg["legGeometry"]?.jsonObject
                    val encodedPts = legGeomObj?.get("points")?.jsonPrimitive?.content.orEmpty()
                    val precisionDigits = legGeomObj?.get("precision")?.jsonPrimitive?.intOrNull ?: 7
                    val precisionScale = 10.0.pow(precisionDigits.coerceIn(5, 7))
                    val decoded = if (encodedPts.isNotBlank()) {
                        GeoMath.decodePolyline(encodedPts, precision = precisionScale)
                    } else emptyList()

                    val legPoints = if (decoded.size >= 2) {
                        decoded
                    } else {
                        val fLat = fromObj?.get("lat")?.jsonPrimitive?.doubleOrNull
                        val fLon = fromObj?.get("lon")?.jsonPrimitive?.doubleOrNull
                        val tLat = toObj?.get("lat")?.jsonPrimitive?.doubleOrNull
                        val tLon = toObj?.get("lon")?.jsonPrimitive?.doubleOrNull
                        if (fLat != null && fLon != null && tLat != null && tLon != null) {
                            listOf(GeoPoint(fLat, fLon), GeoPoint(tLat, tLon))
                        } else emptyList()
                    }
                    if (legPoints.isEmpty()) continue

                    val legDist = lg["distance"]?.jsonPrimitive?.doubleOrNull
                        ?: GeoMath.computeCumulativeDistances(legPoints).lastOrNull()
                        ?: 0.0
                    totalDistanceMeters += legDist

                    val beginShapeIdx = fullGeometry.size
                    fullGeometry.addAll(legPoints)
                    val endShapeIdx = (fullGeometry.size - 1).coerceAtLeast(beginShapeIdx)

                    val cleanFrom = when {
                        fromName.equals("START", ignoreCase = true) -> if (tr) "Başlangıç" else "Start"
                        else -> fromName
                    }
                    val cleanTo = when {
                        toName.equals("END", ignoreCase = true) -> if (tr) "Hedef" else "Destination"
                        else -> toName
                    }

                    transitLegs.add(
                        TransitLeg(
                            mode = mode,
                            lineName = lineName,
                            headsign = headsign,
                            fromName = cleanFrom,
                            toName = cleanTo,
                            departureTimeLabel = depLabel,
                            arrivalTimeLabel = arrLabel,
                            durationSeconds = legDurSec,
                            distanceMeters = legDist,
                            stopCount = stopCount,
                            colorHex = colorHex
                        )
                    )

                    val modeLabelTr = when (mode) {
                        "SUBWAY" -> "metro"
                        "TRAM" -> "tramvay"
                        "RAIL", "REGIONAL_RAIL", "SUBURBAN" -> "banliyö/tren"
                        "FERRY" -> "vapur"
                        else -> "otobüs"
                    }
                    val modeLabelEn = when (mode) {
                        "SUBWAY" -> "metro"
                        "TRAM" -> "tram"
                        "RAIL", "REGIONAL_RAIL", "SUBURBAN" -> "rail"
                        "FERRY" -> "ferry"
                        else -> "bus"
                    }

                    val instr = if (mode == "WALK") {
                        if (toName.equals("END", ignoreCase = true)) {
                            if (tr) "Hedefe yürüyün" else "Walk to destination"
                        } else {
                            if (tr) "$cleanTo durağına yürüyün" else "Walk to $cleanTo"
                        }
                    } else {
                        val badge = lineName.ifBlank { if (tr) modeLabelTr.replaceFirstChar { c -> c.uppercase() } else modeLabelEn.replaceFirstChar { c -> c.uppercase() } }
                        if (tr) {
                            "$badge ($modeLabelTr) — $cleanFrom → $cleanTo ($stopCount durak)"
                        } else {
                            "Take $badge $modeLabelEn — $cleanFrom → $cleanTo ($stopCount stops)"
                        }
                    }
                    val streetTitle = if (mode == "WALK") {
                        cleanTo
                    } else {
                        if (lineName.isNotBlank()) "$lineName • $cleanTo" else cleanTo
                    }

                    maneuvers.add(
                        RouteManeuver(
                            index = maneuvers.size,
                            type = if (mode == "WALK") 8 else 1,
                            instruction = instr,
                            verbalPreInstruction = instr,
                            streetName = streetTitle,
                            lengthMeters = legDist,
                            timeSeconds = legDurSec,
                            beginShapeIndex = beginShapeIdx,
                            endShapeIndex = endShapeIdx,
                            lat = legPoints.first().lat,
                            lon = legPoints.first().lon
                        )
                    )
                }

                if (fullGeometry.size < 2 || transitLegs.isEmpty()) return@forEachIndexed
                // Require at least one real transit leg (not walk-only when user asked for Bus/Transit)
                val ridingLegs = transitLegs.filter { it.mode != "WALK" }
                if (ridingLegs.isEmpty()) return@forEachIndexed

                maneuvers.add(
                    RouteManeuver(
                        index = maneuvers.size,
                        type = 4,
                        instruction = if (tr) "Hedefe ulaştınız" else "You have arrived",
                        verbalPreInstruction = if (tr) "Hedefinize ulaştınız" else "You have arrived",
                        streetName = "",
                        lengthMeters = 0.0,
                        timeSeconds = 0.0,
                        beginShapeIndex = fullGeometry.lastIndex,
                        endShapeIndex = fullGeometry.lastIndex,
                        lat = fullGeometry.last().lat,
                        lon = fullGeometry.last().lon
                    )
                )

                val lineChain = ridingLegs.joinToString(" › ") { lg ->
                    lg.lineName.ifBlank { lg.mode }
                }
                val transferText = when {
                    transfers <= 0 -> if (tr) "Aktarmasız" else "Direct"
                    else -> if (tr) "$transfers aktarma" else "$transfers transfer${if (transfers > 1) "s" else ""}"
                }
                val depClock = transitLegs.firstOrNull { it.departureTimeLabel.isNotBlank() }?.departureTimeLabel
                val arrClock = transitLegs.lastOrNull { it.arrivalTimeLabel.isNotBlank() }?.arrivalTimeLabel
                val timeSpan = if (!depClock.isNullOrBlank() && !arrClock.isNullOrBlank()) " ($depClock–$arrClock)" else ""

                results.add(
                    NavigationRoute(
                        id = "transitous_${idx}_$now",
                        summary = "$lineChain • $transferText$timeSpan",
                        distanceMeters = totalDistanceMeters,
                        durationSeconds = durationSec,
                        trafficDelaySeconds = 0,
                        geometry = fullGeometry,
                        maneuvers = maneuvers,
                        source = "Transitous GTFS",
                        hasFerry = hasFerry,
                        fetchedAtMillis = now,
                        hasLiveTrafficData = false,
                        trafficFreshness = RouteTrafficFreshness.ESTIMATED,
                        transitLegs = transitLegs,
                        transfers = transfers
                    )
                )
            }
            return results
        }
    }

    private suspend fun fetchTransitousRoutes(
        origin: PlaceResult,
        destination: PlaceResult,
        language: AppLanguage
    ): List<NavigationRoute> {
        val fromPlace = String.format(Locale.US, "%.6f,%.6f", origin.lat, origin.lon)
        val toPlace = String.format(Locale.US, "%.6f,%.6f", destination.lat, destination.lon)
        val url = "https://api.transitous.org/api/v1/plan?fromPlace=$fromPlace&toPlace=$toPlace&numItineraries=4&detailedTransfers=true"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BuildConfig.APP_USER_AGENT)
            .get()
            .build()
        val (code, raw) = executeCancellable(req)
        if (code !in 200..299 || raw.isBlank()) return emptyList()
        return parseTransitousResponse(raw, language)
    }
}
