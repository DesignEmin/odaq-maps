package com.odaq.maps.navigation

import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.LocationState
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.RouteManeuver
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.data.model.TripStop
import com.odaq.maps.util.GeoMath

/**
 * F03 / F05 / F06 / F07 / F10: Pure JVM active-navigation tick engine.
 * Keeps all core trip calculations deterministic, Android-independent, and directly regression-testable.
 */
object NavigationProgressEngine {

    data class ProgressInput(
        val route: NavigationRoute,
        val mode: TransportMode,
        val stops: List<TripStop>,
        val currentManeuverIndex: Int,
        val lastShapeIndex: Int,
        val distanceAlongRouteMeters: Double,
        val previousSmoothedEtaSeconds: Double,
        val traveledMeters: Double,
        val maxSpeedKmh: Float,
        val offRouteStrikeCount: Int,
        val lastRerouteMs: Long,
        val speedAlertsEnabled: Boolean,
        val lastSpeedWarningMs: Long,
        val lastFix: GpsFix?
    )

    data class ProgressOutput(
        val currentManeuverIndex: Int,
        val lastShapeIndex: Int,
        val distanceAlongRouteMeters: Double,
        val distanceToNextManeuverMeters: Double,
        val remainingDistanceMeters: Double,
        val remainingDurationSeconds: Double,
        val currentSpeedKmh: Int?,
        val speedLimitKmh: Int?,
        val isSpeedExceeded: Boolean,
        val shouldTriggerSpeedWarning: Boolean,
        val updatedStops: List<TripStop>,
        val newlyVisitedStop: TripStop?,
        val hasArrived: Boolean,
        val offRouteStrikeCount: Int,
        val shouldReroute: Boolean,
        val traveledMeters: Double,
        val maxSpeedKmh: Float,
        val snappedPoint: GeoPoint?,
        val distanceFromRouteMeters: Double = Double.MAX_VALUE,
        val isLocationReliable: Boolean
    )

    fun evaluateTick(
        input: ProgressInput,
        fix: GpsFix,
        locationState: LocationState,
        cumDist: DoubleArray,
        nowMs: Long
    ): ProgressOutput {
        val route = input.route
        val isReliable = locationState == LocationState.RELIABLE

        // F05: On weak/stale/coarse fixes, never snap falsely, never trigger off-route/arrival, never fake speed
        if (!isReliable || route.geometry.size < 2 || cumDist.size != route.geometry.size) {
            return ProgressOutput(
                currentManeuverIndex = input.currentManeuverIndex,
                lastShapeIndex = input.lastShapeIndex,
                distanceAlongRouteMeters = input.distanceAlongRouteMeters,
                distanceToNextManeuverMeters = route.maneuvers.getOrNull(input.currentManeuverIndex + 1)?.let {
                    GeoMath.alongRouteDistanceToManeuver(it, cumDist, input.distanceAlongRouteMeters)
                } ?: (cumDist.lastOrNull()?.minus(input.distanceAlongRouteMeters)?.coerceAtLeast(0.0) ?: route.distanceMeters),
                remainingDistanceMeters = cumDist.lastOrNull()?.minus(input.distanceAlongRouteMeters)?.coerceAtLeast(0.0)
                    ?: route.distanceMeters,
                remainingDurationSeconds = input.previousSmoothedEtaSeconds,
                currentSpeedKmh = null,
                speedLimitKmh = if (input.mode == TransportMode.DRIVE) {
                    route.maneuvers.getOrNull(input.currentManeuverIndex)?.speedLimitKmh
                } else null,
                isSpeedExceeded = false,
                shouldTriggerSpeedWarning = false,
                updatedStops = input.stops,
                newlyVisitedStop = null,
                hasArrived = false,
                offRouteStrikeCount = 0, // Do not accumulate off-route strikes from unreliable GPS!
                shouldReroute = false,
                traveledMeters = input.traveledMeters,
                maxSpeedKmh = input.maxSpeedKmh,
                snappedPoint = null,
                distanceFromRouteMeters = Double.MAX_VALUE,
                isLocationReliable = false
            )
        }

        val currentPt = GeoPoint(fix.lat, fix.lon)
        val stepDist = input.lastFix?.let { prev ->
            if (!prev.isCached) GeoMath.distanceMeters(prev.lat, prev.lon, fix.lat, fix.lon) else 0.0
        } ?: 0.0
        val newTraveled = input.traveledMeters + if (stepDist in 0.0..200.0) stepDist else 0.0

        // F07: Progress-windowed & heading-scored route snapping
        val snap = GeoMath.snapToRouteWithProgress(
            current = currentPt,
            route = route.geometry,
            cumDist = cumDist,
            lastShapeIndex = input.lastShapeIndex,
            userBearingDegrees = fix.bearing
        )

        // F10: Mark intermediate stops visited ONLY on reliable GPS near stop & aligned with route progress
        val stopVisitRadius = when (input.mode) {
            TransportMode.DRIVE -> 65.0
            TransportMode.TRANSIT -> 50.0
            TransportMode.BIKE -> 40.0
            TransportMode.WALK -> 30.0
        }
        var newlyVisited: TripStop? = null
        val updatedStops = input.stops.map { stop ->
            if (stop.visited) {
                stop
            } else {
                val distToStop = GeoMath.distanceMeters(fix.lat, fix.lon, stop.place.lat, stop.place.lon)
                val shapeAligned = stop.routeShapeIndex == null || snap.closestIndex >= (stop.routeShapeIndex - 6)
                if (distToStop <= stopVisitRadius && shapeAligned) {
                    val visitedStop = stop.copy(visited = true, visitedAtMs = nowMs)
                    if (newlyVisited == null) newlyVisited = visitedStop
                    visitedStop
                } else {
                    stop
                }
            }
        }
        val hasUnvisitedStops = updatedStops.any { !it.visited }

        // F07: Mode-aware, route-aligned, accuracy-gated arrival detection
        val destPt = route.geometry.last()
        val crowFliesToDest = GeoMath.distanceMeters(currentPt, destPt)
        val arrived = GeoMath.shouldTriggerArrival(
            mode = input.mode,
            fixAccuracyMeters = fix.accuracyMeters,
            remainingRouteMeters = snap.remainingDistanceMeters,
            crowFliesToDestinationMeters = crowFliesToDest,
            distanceFromRouteMeters = snap.distanceFromRouteMeters,
            hasUnvisitedStops = hasUnvisitedStops
        )

        if (arrived) {
            return ProgressOutput(
                currentManeuverIndex = route.maneuvers.lastIndex.coerceAtLeast(0),
                lastShapeIndex = route.geometry.lastIndex,
                distanceAlongRouteMeters = cumDist.last(),
                distanceToNextManeuverMeters = 0.0,
                remainingDistanceMeters = 0.0,
                remainingDurationSeconds = 0.0,
                currentSpeedKmh = fix.speedKmh?.toInt(),
                speedLimitKmh = null,
                isSpeedExceeded = false,
                shouldTriggerSpeedWarning = false,
                updatedStops = updatedStops,
                newlyVisitedStop = newlyVisited,
                hasArrived = true,
                offRouteStrikeCount = 0,
                shouldReroute = false,
                traveledMeters = newTraveled,
                maxSpeedKmh = maxOf(input.maxSpeedKmh, fix.speedKmh ?: 0f),
                snappedPoint = destPt,
                distanceFromRouteMeters = snap.distanceFromRouteMeters,
                isLocationReliable = true
            )
        }

        // Advance maneuver index cleanly along route progress
        var mIdx = input.currentManeuverIndex.coerceIn(0, (route.maneuvers.lastIndex).coerceAtLeast(0))
        while (mIdx < route.maneuvers.lastIndex) {
            val nextM = route.maneuvers[mIdx + 1]
            if (snap.closestIndex >= nextM.beginShapeIndex) {
                mIdx++
            } else {
                break
            }
        }

        // F07: Along-route distance to next maneuver (NEVER crow-flies!)
        val targetManeuver: RouteManeuver? = route.maneuvers.getOrNull(mIdx + 1) ?: route.maneuvers.getOrNull(mIdx)
        val distToNextAlongRoute = if (targetManeuver != null) {
            GeoMath.alongRouteDistanceToManeuver(targetManeuver, cumDist, snap.distanceAlongRouteMeters)
        } else {
            snap.remainingDistanceMeters
        }

        // F06: Stable along-route ETA (never divides remaining distance by raw instantaneous speed)
        val stableEtaSec = GeoMath.computeStableRemainingSeconds(
            route = route,
            cumDist = cumDist,
            currentManeuverIndex = mIdx,
            distanceAlongRouteMeters = snap.distanceAlongRouteMeters,
            remainingDistanceMeters = snap.remainingDistanceMeters,
            previousSmoothedEtaSeconds = input.previousSmoothedEtaSeconds
        )

        // F02 / F05: Genuine posted speed limit ONLY (DRIVE mode) + nullable real speed
        val currentSpeedInt = fix.speedKmh?.toInt()
        val postedLimit = if (input.mode == TransportMode.DRIVE) {
            route.maneuvers.getOrNull(mIdx)?.speedLimitKmh
        } else null
        val speedExceeded = postedLimit != null && currentSpeedInt != null && currentSpeedInt > postedLimit + 5
        val triggerSpeedWarn = speedExceeded &&
            input.speedAlertsEnabled &&
            (nowMs - input.lastSpeedWarningMs > 20_000L)

        // Off-route detection (> 55m away from polyline for 3 consecutive reliable fixes)
        val offRouteThreshold = if (input.mode == TransportMode.WALK) 40.0 else 55.0
        val newStrikes: Int
        val shouldReroute: Boolean
        if (snap.distanceFromRouteMeters > offRouteThreshold) {
            newStrikes = input.offRouteStrikeCount + 1
            shouldReroute = newStrikes >= 3 && (nowMs - input.lastRerouteMs > 12_000L)
        } else {
            newStrikes = 0
            shouldReroute = false
        }

        return ProgressOutput(
            currentManeuverIndex = mIdx,
            lastShapeIndex = snap.closestIndex,
            distanceAlongRouteMeters = snap.distanceAlongRouteMeters,
            distanceToNextManeuverMeters = distToNextAlongRoute,
            remainingDistanceMeters = snap.remainingDistanceMeters,
            remainingDurationSeconds = stableEtaSec,
            currentSpeedKmh = currentSpeedInt,
            speedLimitKmh = postedLimit,
            isSpeedExceeded = speedExceeded,
            shouldTriggerSpeedWarning = triggerSpeedWarn,
            updatedStops = updatedStops,
            newlyVisitedStop = newlyVisited,
            hasArrived = false,
            offRouteStrikeCount = if (shouldReroute) 0 else newStrikes,
            shouldReroute = shouldReroute,
            traveledMeters = newTraveled,
            maxSpeedKmh = maxOf(input.maxSpeedKmh, fix.speedKmh ?: 0f),
            snappedPoint = snap.snappedPoint,
            distanceFromRouteMeters = snap.distanceFromRouteMeters,
            isLocationReliable = true
        )
    }

    /**
     * F10: Projects each unvisited stop onto the route geometry to assign monotonic routeShapeIndex.
     */
    fun bindStopsToRoute(stops: List<TripStop>, route: NavigationRoute): List<TripStop> {
        if (stops.isEmpty() || route.geometry.size < 2) return stops
        val cumDist = GeoMath.computeCumulativeDistances(route.geometry)
        var cursorIdx = 0
        return stops.map { stop ->
            if (stop.visited) {
                stop
            } else {
                val snap = GeoMath.snapToRouteWithProgress(
                    current = GeoPoint(stop.place.lat, stop.place.lon),
                    route = route.geometry,
                    cumDist = cumDist,
                    lastShapeIndex = cursorIdx,
                    searchBackSegments = 0,
                    searchAheadSegments = route.geometry.size
                )
                cursorIdx = snap.closestIndex
                stop.copy(routeShapeIndex = snap.closestIndex)
            }
        }
    }

    /**
     * Google Maps-grade continuous navigation zoom curve with junction approach zoom-in.
     * - City (<= 30 km/h) -> 17.7, Highway (>= 115 km/h) -> 16.0
     * - Approaching a turn (15m..200m) -> smoothly zooms in up to 18.1 for clear junction view
     * - Low-pass EMA + per-tick clamp prevents any abrupt zoom jump
     */
    fun computeSmoothNavZoom(
        speedKmh: Float?,
        previousZoom: Double?,
        distanceToNextManeuverMeters: Double? = null,
        alpha: Double = 0.16,
        maxStepPerTick: Double = 0.09
    ): Double {
        val baseTarget = if (speedKmh == null || !speedKmh.isFinite() || speedKmh < 0f) {
            (previousZoom ?: 17.5).coerceIn(15.8, 18.2)
        } else {
            val clampedSpeed = speedKmh.toDouble().coerceIn(30.0, 115.0)
            17.7 - ((clampedSpeed - 30.0) / (115.0 - 30.0)) * 1.7
        }
        // Dynamic junction zoom-in when within 200m of an upcoming maneuver
        val junctionBoost = if (distanceToNextManeuverMeters != null &&
            distanceToNextManeuverMeters in 15.0..200.0
        ) {
            val proximity = 1.0 - ((distanceToNextManeuverMeters - 15.0) / 185.0)
            0.55 * proximity.coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val targetZoom = (baseTarget + junctionBoost).coerceIn(15.9, 18.2)
        if (speedKmh == null && junctionBoost == 0.0 && previousZoom != null && previousZoom.isFinite()) {
            return previousZoom.coerceIn(15.8, 18.2)
        }
        if (previousZoom == null || !previousZoom.isFinite()) {
            return targetZoom
        }
        val ema = previousZoom + (targetZoom - previousZoom) * alpha
        val delta = (ema - previousZoom).coerceIn(-maxStepPerTick, maxStepPerTick)
        return (previousZoom + delta).coerceIn(15.8, 18.2)
    }

    /**
     * Computes forward tangent bearing along the route geometry (~30m lookahead) to avoid single-vertex jitter.
     */
    fun routeBearingAt(route: List<GeoPoint>, shapeIndex: Int, lookaheadMeters: Double = 30.0): Double? {
        if (route.size < 2) return null
        val startIdx = shapeIndex.coerceIn(0, route.lastIndex - 1)
        val origin = route[startIdx]
        var acc = 0.0
        var targetIdx = startIdx + 1
        while (targetIdx < route.lastIndex && acc < lookaheadMeters) {
            acc += GeoMath.distanceMeters(route[targetIdx - 1], route[targetIdx])
            if (acc >= lookaheadMeters) break
            targetIdx++
        }
        val target = route[targetIdx]
        if (GeoMath.distanceMeters(origin, target) < 1.0) return null
        return GeoMath.bearingDegrees(origin, target)
    }

    data class DrivingDisplayPose(
        val point: GeoPoint,
        val headingDeg: Float?,
        val isRoadLocked: Boolean
    )

    /**
     * Google Maps Smart Road-Lock (100% F05-compliant):
     * - ONLY locks to the route centerline when GPS is RELIABLE, within 25m of route, and heading agrees within 70°.
     * - When stationary on-route (< 5 km/h), holds the forward route tangent instead of letting car magnetic interference spin the map!
     * - When off-route or GPS is unreliable, returns raw GPS point and raw heading transparently.
     */
    fun resolveDrivingDisplayPose(
        fix: GpsFix,
        locationState: LocationState,
        routeGeometry: List<GeoPoint>,
        snappedPoint: GeoPoint?,
        snappedShapeIndex: Int,
        distanceFromRouteMeters: Double,
        compassAzimuthDeg: Float?
    ): DrivingDisplayPose {
        val rawPoint = GeoPoint(fix.lat, fix.lon)
        val rawHeading = HeadingResolver.resolveHeading(fix, compassAzimuthDeg)

        if (locationState != LocationState.RELIABLE || snappedPoint == null || routeGeometry.size < 2) {
            return DrivingDisplayPose(rawPoint, rawHeading, isRoadLocked = false)
        }
        val routeBearing = routeBearingAt(routeGeometry, snappedShapeIndex)?.toFloat()
            ?: return DrivingDisplayPose(rawPoint, rawHeading, isRoadLocked = false)

        if (distanceFromRouteMeters > 25.0) {
            return DrivingDisplayPose(rawPoint, rawHeading, isRoadLocked = false)
        }

        val speed = fix.speedKmh
        val gpsBearing = fix.bearing
        val isMovingFastEnough = speed != null && speed >= HeadingResolver.MIN_GPS_COURSE_SPEED_KMH && gpsBearing != null

        if (isMovingFastEnough) {
            val angleDiff = kotlin.math.abs(HeadingResolver.shortestAngleDelta(gpsBearing!!, routeBearing))
            if (angleDiff > 70f) {
                // Driver turned off or reversed -> do not falsely lock to route!
                return DrivingDisplayPose(rawPoint, gpsBearing, isRoadLocked = false)
            }
            // Blend 65% route tangent + 35% GPS course for butter-smooth straight-up road alignment
            val blended = HeadingResolver.smoothAzimuth(routeBearing, gpsBearing, alpha = 0.35f, deadbandDeg = 0f)
            return DrivingDisplayPose(snappedPoint, blended, isRoadLocked = true)
        }

        // Stationary or crawling on-route (e.g. red light): lock smoothly to forward route direction
        return DrivingDisplayPose(snappedPoint, routeBearing, isRoadLocked = true)
    }

    data class CleanTurnDisplay(
        val roadShield: String?,
        val primaryTitle: String,
        val subtitle: String?
    )

    private val roadShieldRegex = Regex("""\b(O-\d+|D\d{3}|E\d{2,3}|TEM|A\d{1,3}|M\d{1,3})\b""")

    /**
     * Parses raw Valhalla/TomTom maneuver text into Google Maps-style crisp turn banner fields:
     * extracts highway shield (e.g. "D750"), highlights clean road/street name, and fixes missing spaces after periods.
     */
    fun formatCleanTurnDisplay(maneuver: RouteManeuver?, fallbackSummary: String): CleanTurnDisplay {
        if (maneuver == null) {
            return CleanTurnDisplay(null, fallbackSummary, null)
        }
        val rawStreet = maneuver.streetName.trim()
        val rawInstr = maneuver.instruction
            .replace(Regex("""\.([A-Za-zÇĞİÖŞÜçğıöşü0-9])"""), ". $1")
            .trim()

        val shieldMatch = roadShieldRegex.find(rawStreet) ?: roadShieldRegex.find(rawInstr)
        val shield = shieldMatch?.value

        // Prefer clean street name without duplicating the shield code
        val cleanedStreet = rawStreet
            .split("/", ";")
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals(shield, ignoreCase = true) }
            .joinToString(" / ")

        if (cleanedStreet.isNotBlank()) {
            return CleanTurnDisplay(
                roadShield = shield,
                primaryTitle = cleanedStreet,
                subtitle = null
            )
        }

        // Fallback: first clean sentence of instruction (strips redundant trailing "D750 üzerinde devam edin")
        val firstSentence = rawInstr.substringBefore(". ").trim().trimEnd('.')
        val cleanFirst = if (shield != null) {
            firstSentence.replace("$shield/", "").replace("$shield / ", "").trim()
        } else {
            firstSentence
        }
        return CleanTurnDisplay(
            roadShield = shield,
            primaryTitle = cleanFirst.ifBlank { rawInstr.ifBlank { fallbackSummary } },
            subtitle = null
        )
    }
}
