package com.odaq.maps.util

import com.odaq.maps.data.model.AlongRoutePlace
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.DistanceUnit
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.OpeningHoursState
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.RouteManeuver
import com.odaq.maps.data.model.TransportMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_M = 6371000.0
    private const val METERS_PER_MILE = 1609.344
    private const val FEET_PER_METER = 3.28084

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1.0 - a))
        return EARTH_RADIUS_M * c
    }

    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double = distanceMeters(a.lat, a.lon, b.lat, b.lon)

    fun bearingDegrees(from: GeoPoint, to: GeoPoint): Double {
        val lat1 = Math.toRadians(from.lat)
        val lat2 = Math.toRadians(to.lat)
        val dLon = Math.toRadians(to.lon - from.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /**
     * Decodes a Google/Valhalla encoded polyline. Valhalla uses precision 1e6; OSRM/TomTom often 1e5.
     */
    fun decodePolyline(encoded: String, precision: Double = 1e6): List<GeoPoint> {
        val poly = ArrayList<GeoPoint>(encoded.length / 4)
        var index = 0
        val len = encoded.length
        var lat = 0
        var lng = 0

        while (index < len) {
            var b: Int
            var shift = 0
            var result = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && index < len)
            val dLat = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            lat += dLat

            shift = 0
            result = 0
            if (index >= len) break
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && index < len)
            val dLng = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            lng += dLng

            poly.add(GeoPoint(lat / precision, lng / precision))
        }
        return poly
    }

    /**
     * F02: Strictly parses real OSM `maxspeed` tags into km/h.
     * - Handles numeric km/h ("50", "90 km/h", "120 kph") and mph ("30 mph" -> 48 km/h).
     * - Returns null for missing, conditional ("70 @ (wet)"), multi-value ("50;30"),
     *   non-numeric ("none", "signals", "walk", "TR:urban"), or out-of-range values.
     * Never fabricates a posted speed limit from road class.
     */
    fun parseOsmMaxSpeedKmh(raw: String?): Int? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        // Reject conditional, multi-lane, or composite expressions immediately
        if (trimmed.contains(';') || trimmed.contains('@') || trimmed.contains('|') || trimmed.contains('(')) {
            return null
        }
        val regex = Regex("""^(\d{1,3})\s*(km/h|kmh|kph|mph)?$""", RegexOption.IGNORE_CASE)
        val match = regex.matchEntire(trimmed) ?: return null
        val value = match.groupValues[1].toIntOrNull() ?: return null
        val unit = match.groupValues[2].lowercase(Locale.US)
        val kmh = when (unit) {
            "mph" -> (value * 1.609344).roundToInt()
            "", "km/h", "kmh", "kph" -> value
            else -> return null
        }
        return if (kmh in 5..160) kmh else null
    }

    /**
     * F07: Precomputes cumulative polyline distances in meters for O(1) along-route lookups.
     */
    fun computeCumulativeDistances(route: List<GeoPoint>): DoubleArray {
        val out = DoubleArray(route.size)
        var acc = 0.0
        for (i in 1 until route.size) {
            acc += distanceMeters(route[i - 1], route[i])
            out[i] = acc
        }
        return out
    }

    data class RouteSnapResult(
        val closestIndex: Int,
        val distanceFromRouteMeters: Double,
        val remainingDistanceMeters: Double,
        val snappedPoint: GeoPoint,
        val distanceAlongRouteMeters: Double = 0.0,
        val segmentBearingDegrees: Double = 0.0
    )

    /**
     * Projects a GPS position onto the route polyline (global scan, suitable for static geometry queries).
     */
    fun snapToRoute(current: GeoPoint, route: List<GeoPoint>): RouteSnapResult {
        val cumDist = computeCumulativeDistances(route)
        return snapToRouteRange(
            current = current,
            route = route,
            cumDist = cumDist,
            startSeg = 0,
            endSeg = (route.lastIndex - 1).coerceAtLeast(0),
            userBearingDegrees = null
        )
    }

    /**
     * F07: Progress-aware & heading-scored route snapping for live navigation.
     * Prevents self-intersecting loops, U-turns, and parallel opposite-direction roads from jumping progress.
     */
    fun snapToRouteWithProgress(
        current: GeoPoint,
        route: List<GeoPoint>,
        cumDist: DoubleArray,
        lastShapeIndex: Int = 0,
        userBearingDegrees: Float? = null,
        searchBackSegments: Int = 6,
        searchAheadSegments: Int = 90
    ): RouteSnapResult {
        if (route.size < 2 || cumDist.size != route.size) {
            return snapToRoute(current, route)
        }
        val maxSeg = route.lastIndex - 1
        val clampedLast = lastShapeIndex.coerceIn(0, maxSeg)
        val winStart = (clampedLast - searchBackSegments).coerceAtLeast(0)
        val winEnd = (clampedLast + searchAheadSegments).coerceAtMost(maxSeg)

        val localSnap = snapToRouteRange(current, route, cumDist, winStart, winEnd, userBearingDegrees)
        // If local window has a solid match, trust progress continuity
        if (localSnap.distanceFromRouteMeters <= 55.0) {
            return localSnap
        }
        // Fallback to global scan only if local window is clearly off-route
        val globalSnap = snapToRouteRange(current, route, cumDist, 0, maxSeg, userBearingDegrees)
        return if (globalSnap.distanceFromRouteMeters + 15.0 < localSnap.distanceFromRouteMeters) {
            globalSnap
        } else {
            localSnap
        }
    }

    private fun snapToRouteRange(
        current: GeoPoint,
        route: List<GeoPoint>,
        cumDist: DoubleArray,
        startSeg: Int,
        endSeg: Int,
        userBearingDegrees: Float?
    ): RouteSnapResult {
        if (route.isEmpty()) {
            return RouteSnapResult(0, Double.MAX_VALUE, 0.0, current, 0.0, 0.0)
        }
        if (route.size == 1) {
            val d = distanceMeters(current, route[0])
            return RouteSnapResult(0, d, d, route[0], 0.0, 0.0)
        }

        val totalLen = cumDist.lastOrNull() ?: 0.0
        val lo = startSeg.coerceIn(0, route.lastIndex - 1)
        val hi = endSeg.coerceIn(lo, route.lastIndex - 1)

        var bestScore = Double.MAX_VALUE
        var bestDist = Double.MAX_VALUE
        var bestSegIdx = lo
        var bestPoint = route[lo]
        var bestSegBearing = 0.0

        val cosLat = cos(Math.toRadians(current.lat))
        for (i in lo..hi) {
            val a = route[i]
            val b = route[i + 1]
            val ax = (a.lon - current.lon) * cosLat
            val ay = a.lat - current.lat
            val bx = (b.lon - current.lon) * cosLat
            val by = b.lat - current.lat
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq > 1e-18) ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
            val projLat = a.lat + t * (b.lat - a.lat)
            val projLon = a.lon + t * (b.lon - a.lon)
            val d = distanceMeters(current.lat, current.lon, projLat, projLon)
            val segBearing = bearingDegrees(a, b)

            val headingPenalty = if (userBearingDegrees != null) {
                val delta = abs(angleDiffDegrees(userBearingDegrees.toDouble(), segBearing))
                when {
                    delta > 110.0 -> 40.0 // Opposite carriageway / U-turn branch penalty
                    delta > 65.0 -> 15.0  // Cross street penalty
                    else -> 0.0
                }
            } else {
                0.0
            }
            val score = d + headingPenalty
            if (score < bestScore) {
                bestScore = score
                bestDist = d
                bestSegIdx = i
                bestPoint = GeoPoint(projLat, projLon)
                bestSegBearing = segBearing
            }
        }

        val along = (cumDist[bestSegIdx] + distanceMeters(route[bestSegIdx], bestPoint)).coerceIn(0.0, totalLen)
        val remaining = (totalLen - along).coerceAtLeast(0.0)

        return RouteSnapResult(
            closestIndex = bestSegIdx,
            distanceFromRouteMeters = bestDist,
            remainingDistanceMeters = remaining,
            snappedPoint = bestPoint,
            distanceAlongRouteMeters = along,
            segmentBearingDegrees = bestSegBearing
        )
    }

    /**
     * F07: Distance along the route polyline from current progress to the start of [maneuver].
     * Never uses crow-flies distance across bends/curves for voice or HUD thresholds.
     */
    fun alongRouteDistanceToManeuver(
        maneuver: RouteManeuver,
        cumDist: DoubleArray,
        distanceAlongRouteMeters: Double
    ): Double {
        if (cumDist.isEmpty()) return 0.0
        val idx = maneuver.beginShapeIndex.coerceIn(0, cumDist.lastIndex)
        return (cumDist[idx] - distanceAlongRouteMeters).coerceAtLeast(0.0)
    }

    /**
     * F06: Computes stable remaining travel time from remaining route maneuver durations,
     * smoothed via bounded EMA so stop-and-go speed changes (10 -> 7 -> 6 -> 0 km/h) never
     * produce wild ETA jumps (e.g. 108 -> 154 -> 22 min).
     */
    fun computeStableRemainingSeconds(
        route: NavigationRoute,
        cumDist: DoubleArray,
        currentManeuverIndex: Int,
        distanceAlongRouteMeters: Double,
        remainingDistanceMeters: Double,
        previousSmoothedEtaSeconds: Double? = null
    ): Double {
        if (remainingDistanceMeters <= 1.0) return 0.0
        val totalGeomDist = cumDist.lastOrNull()?.takeIf { it > 1.0 } ?: route.distanceMeters.coerceAtLeast(1.0)

        var segmentBasedSeconds = 0.0
        var hasValidManeuverTimes = false

        if (route.maneuvers.isNotEmpty()) {
            val safeIdx = currentManeuverIndex.coerceIn(0, route.maneuvers.lastIndex)
            val currentM = route.maneuvers[safeIdx]
            val currentStartDist = cumDist.getOrElse(currentM.beginShapeIndex.coerceIn(0, cumDist.lastIndex)) { 0.0 }
            val currentEndDist = cumDist.getOrElse(currentM.endShapeIndex.coerceIn(0, cumDist.lastIndex)) {
                (currentStartDist + currentM.lengthMeters).coerceAtMost(totalGeomDist)
            }
            val currentSpan = (currentEndDist - currentStartDist).coerceAtLeast(currentM.lengthMeters).coerceAtLeast(1.0)
            val remainingInCurrent = (currentEndDist - distanceAlongRouteMeters).coerceIn(0.0, currentSpan)

            if (currentM.timeSeconds > 0.0) {
                segmentBasedSeconds += currentM.timeSeconds * (remainingInCurrent / currentSpan)
                hasValidManeuverTimes = true
            }
            for (i in (safeIdx + 1) until route.maneuvers.size) {
                val t = route.maneuvers[i].timeSeconds
                if (t > 0.0) {
                    segmentBasedSeconds += t
                    hasValidManeuverTimes = true
                }
            }
        }

        val rawEstimate = if (hasValidManeuverTimes && segmentBasedSeconds > 0.0) {
            segmentBasedSeconds
        } else {
            // Fallback: scale route's authoritative duration by remaining distance ratio
            (route.durationSeconds * (remainingDistanceMeters / totalGeomDist)).coerceAtLeast(1.0)
        }

        if (previousSmoothedEtaSeconds == null || previousSmoothedEtaSeconds <= 0.0) {
            return rawEstimate.coerceAtLeast(1.0)
        }
        // Bounded EMA smoothing prevents jitter while tracking genuine progress
        val alpha = 0.25
        return (previousSmoothedEtaSeconds * (1.0 - alpha) + rawEstimate * alpha).coerceAtLeast(1.0)
    }

    /**
     * F07: Evaluates true arrival considering mode, remaining route distance, physical destination distance,
     * route alignment, unvisited stops, and GPS accuracy. Prevents false arrival on parallel roads.
     */
    fun shouldTriggerArrival(
        mode: TransportMode,
        fixAccuracyMeters: Float,
        remainingRouteMeters: Double,
        crowFliesToDestinationMeters: Double,
        distanceFromRouteMeters: Double,
        hasUnvisitedStops: Boolean
    ): Boolean {
        if (hasUnvisitedStops) return false
        if (fixAccuracyMeters <= 0f || fixAccuracyMeters > 35f) return false
        if (distanceFromRouteMeters > 45.0) return false

        return when (mode) {
            TransportMode.DRIVE -> remainingRouteMeters <= 45.0 && crowFliesToDestinationMeters <= 35.0
            TransportMode.TRANSIT -> remainingRouteMeters <= 35.0 && crowFliesToDestinationMeters <= 30.0
            TransportMode.BIKE -> remainingRouteMeters <= 30.0 && crowFliesToDestinationMeters <= 25.0
            TransportMode.WALK -> remainingRouteMeters <= 20.0 && crowFliesToDestinationMeters <= 18.0
        }
    }

    /**
     * F18: Evaluates candidate POIs along the forward portion of the active route polyline.
     * Filters out POIs behind current progress and scores by corridor lateral offset + forward distance.
     */
    fun filterAndRankAlongRoutePlaces(
        candidates: List<PlaceResult>,
        route: List<GeoPoint>,
        cumDist: DoubleArray,
        currentShapeIndex: Int,
        currentDistanceAlongMeters: Double,
        maxCorridorOffsetMeters: Double = 600.0
    ): List<AlongRoutePlace> {
        if (route.size < 2 || cumDist.size != route.size) return emptyList()
        val endSeg = route.lastIndex - 1

        return candidates.mapNotNull { place ->
            val snap = snapToRouteRange(
                current = GeoPoint(place.lat, place.lon),
                route = route,
                cumDist = cumDist,
                startSeg = 0,
                endSeg = endSeg,
                userBearingDegrees = null
            )
            val forwardDist = snap.distanceAlongRouteMeters - currentDistanceAlongMeters
            // Exclude POIs behind the traveler
            if (forwardDist < -30.0) return@mapNotNull null
            val onCorridor = snap.distanceFromRouteMeters <= maxCorridorOffsetMeters
            AlongRoutePlace(
                place = place.copy(distanceMeters = forwardDist.coerceAtLeast(0.0)),
                distanceAlongRouteMeters = forwardDist.coerceAtLeast(0.0),
                lateralOffsetMeters = snap.distanceFromRouteMeters,
                isOnRouteCorridor = onCorridor,
                detourSeconds = null // Never fabricated without actual routing
            )
        }.sortedWith(
            compareByDescending<AlongRoutePlace> { it.isOnRouteCorridor }
                .thenBy { it.lateralOffsetMeters * 3.0 + it.distanceAlongRouteMeters }
        )
    }

    /**
     * Parses decimal coordinate strings like "39.92077, 32.85411" or "41.0082 28.9784" or "geo:38.42,27.14".
     */
    fun parseCoordinates(raw: String): GeoPoint? {
        val cleaned = raw.trim().removePrefix("geo:").substringBefore("?").trim()
        val regex = Regex("""^(-?\d{1,2}(?:\.\d+)?)\s*[,;\s]\s*(-?\d{1,3}(?:\.\d+)?)$""")
        val match = regex.matchEntire(cleaned) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return GeoPoint(lat, lon)
    }

    fun formatDistance(
        meters: Double,
        lang: AppLanguage,
        unit: DistanceUnit = DistanceUnit.KM
    ): String {
        val locale = if (lang == AppLanguage.TURKISH) Locale("tr", "TR") else Locale.US
        if (unit == DistanceUnit.MILES) {
            val miles = meters / METERS_PER_MILE
            return when {
                miles < 0.15 -> {
                    val feet = ((meters * FEET_PER_METER) / 25.0).roundToInt() * 25
                    "${feet.coerceAtLeast(25)} ft"
                }
                miles < 10.0 -> String.format(locale, "%.1f mi", miles)
                else -> "${miles.roundToInt()} mi"
            }
        }
        return when {
            meters < 1000.0 -> {
                val rounded = if (meters < 100) (meters / 5).roundToInt() * 5 else (meters / 10).roundToInt() * 10
                "${rounded.coerceAtLeast(5)} m"
            }
            meters < 10_000.0 -> String.format(locale, "%.1f km", meters / 1000.0)
            else -> "${(meters / 1000.0).roundToInt()} km"
        }
    }

    fun formatSpeedValue(kmh: Int, unit: DistanceUnit): Int {
        return if (unit == DistanceUnit.MILES) (kmh / 1.609344).roundToInt() else kmh
    }

    fun speedUnitLabel(lang: AppLanguage, unit: DistanceUnit): String {
        return when {
            unit == DistanceUnit.MILES -> "mph"
            lang == AppLanguage.TURKISH -> "km/sa"
            else -> "km/h"
        }
    }

    fun formatDuration(seconds: Double, lang: AppLanguage): String {
        val totalMin = (seconds / 60.0).roundToInt().coerceAtLeast(1)
        val hours = totalMin / 60
        val mins = totalMin % 60
        return if (lang == AppLanguage.TURKISH) {
            when {
                hours > 0 && mins > 0 -> "$hours sa $mins dk"
                hours > 0 -> "$hours sa"
                else -> "$mins dk"
            }
        } else {
            when {
                hours > 0 && mins > 0 -> "${hours}h ${mins}m"
                hours > 0 -> "${hours}h"
                else -> "$mins min"
            }
        }
    }

    fun formatEta(remainingSeconds: Double): String {
        val etaMillis = System.currentTimeMillis() + (remainingSeconds * 1000).toLong()
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(etaMillis))
    }

    fun formatTimestamp(millis: Long): String {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
    }

    fun angleDiffDegrees(a: Double, b: Double): Double {
        var diff = (b - a + 540.0) % 360.0 - 180.0
        if (diff < -180.0) diff += 360.0
        return diff
    }

    private data class ParsedHoursRule(
        val days: Set<Int>, // 0=Mo .. 6=Su
        val isOff: Boolean,
        val ranges: List<Pair<Int, Int>> // (startMin, endMin); endMin < startMin means overnight spill to next day
    )

    private val DAY_ORDER = mapOf(
        "mo" to 0, "tu" to 1, "we" to 2, "th" to 3, "fr" to 4, "sa" to 5, "su" to 6
    )
    private val UNSUPPORTED_SELECTOR_REGEX = Regex(
        """\b(ph|sh|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|sunrise|sunset|dawn|dusk|easter|week|appointment|open)\b""",
        RegexOption.IGNORE_CASE
    )
    private val OFF_WORD_REGEX = Regex("""\b(off|closed)\b""", RegexOption.IGNORE_CASE)
    private val TIME_SPAN_REGEX = Regex("""^(\d{1,2}):(\d{2})\s*-\s*(\d{1,2}):(\d{2})$""")

    /**
     * F19: Strict, timezone-aware OSM `opening_hours` evaluator.
     * Supports:
     * - 24/7
     * - Day lists & ranges ("Mo,We,Fr", "Mo-Fr,Sa", wraparound "Fr-Mo")
     * - Multiple time spans ("09:00-12:00, 13:00-18:00")
     * - Proper two-day overnight evaluation ("Fr 20:00-02:00" is closed Fri 01:00 and open Sat 01:00)
     * - Word-boundary off/closed overrides (comments like "coffee" or "office" never false-trigger)
     * - Returns OpeningHoursState.UNKNOWN for unsupported/ambiguous rules (PH, months, sunrise, +, etc.)
     */
    fun evaluateOsmOpeningHours(
        raw: String?,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): OpeningHoursState {
        val trimmed = raw?.trim() ?: return OpeningHoursState.UNKNOWN
        if (trimmed.isEmpty()) return OpeningHoursState.UNKNOWN
        if (trimmed.equals("24/7", ignoreCase = true)) return OpeningHoursState.OPEN

        // Strip quoted comments cleanly before parsing
        val withoutComments = trimmed.replace(Regex("\"[^\"]*\""), " ").trim()
        if (withoutComments.isEmpty()) return OpeningHoursState.UNKNOWN
        if (withoutComments.contains('+') || UNSUPPORTED_SELECTOR_REGEX.containsMatchIn(withoutComments)) {
            return OpeningHoursState.UNKNOWN
        }

        val ruleStrings = withoutComments.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        if (ruleStrings.isEmpty()) return OpeningHoursState.UNKNOWN

        val parsedRules = ArrayList<ParsedHoursRule>(ruleStrings.size)
        for (ruleStr in ruleStrings) {
            val parsed = parseSingleOpeningRule(ruleStr) ?: return OpeningHoursState.UNKNOWN
            parsedRules.add(parsed)
        }

        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val todayIdx = calendarDayToIndex(cal.get(Calendar.DAY_OF_WEEK))
        val yesterdayIdx = (todayIdx + 6) % 7
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

        // Check overnight spill from yesterday's active rules first
        var spillFromYesterday = false
        for (rule in parsedRules) {
            if (yesterdayIdx !in rule.days) continue
            if (rule.isOff) {
                spillFromYesterday = false
            } else {
                spillFromYesterday = rule.ranges.any { (start, end) ->
                    end < start && nowMin < end
                }
            }
        }

        // Check today's rules (later rules override earlier rules per OSM spec)
        var matchedTodayRule = false
        var openFromToday = false
        var explicitOffToday = false
        for (rule in parsedRules) {
            if (todayIdx !in rule.days) continue
            matchedTodayRule = true
            if (rule.isOff) {
                openFromToday = false
                explicitOffToday = true
            } else {
                explicitOffToday = false
                openFromToday = rule.ranges.any { (start, end) ->
                    if (end > start) {
                        nowMin in start until end
                    } else if (end == start) {
                        // e.g. 00:00-00:00 treated as ambiguous
                        false
                    } else {
                        // Overnight span starting today: open from startMin until midnight
                        nowMin >= start
                    }
                }
            }
        }

        val isOpen = if (openFromToday) {
            true
        } else if (spillFromYesterday && !explicitOffToday) {
            true
        } else {
            false
        }

        // If every rule parsed cleanly, days not listed are closed per OSM opening_hours spec
        return if (isOpen) OpeningHoursState.OPEN else OpeningHoursState.CLOSED
    }

    private fun parseSingleOpeningRule(ruleStr: String): ParsedHoursRule? {
        val lower = ruleStr.lowercase(Locale.US).trim()
        if (lower.isEmpty()) return null

        // Split leading day selector (if present) from time/status body
        val tokens = lower.split(Regex("\\s+"), limit = 2)
        val firstToken = tokens[0]
        val startsWithDay = firstToken.length >= 2 && firstToken.substring(0, 2) in DAY_ORDER

        val days: Set<Int>
        val body: String
        if (startsWithDay) {
            // Day selector may have spaces around commas/hyphens, split at first digit or off/closed
            val bodyStartIdx = Regex("""(\d{1,2}:\d{2}|\boff\b|\bclosed\b)""").find(lower)?.range?.first
                ?: return null
            val dayPart = lower.substring(0, bodyStartIdx).trim()
            body = lower.substring(bodyStartIdx).trim()
            days = parseDaySelector(dayPart) ?: return null
        } else {
            days = setOf(0, 1, 2, 3, 4, 5, 6)
            body = lower
        }

        if (body.isEmpty()) return null
        if (OFF_WORD_REGEX.matches(body)) {
            return ParsedHoursRule(days = days, isOff = true, ranges = emptyList())
        }

        val parts = body.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val ranges = ArrayList<Pair<Int, Int>>(parts.size)
        for (part in parts) {
            val m = TIME_SPAN_REGEX.matchEntire(part) ?: return null
            val sh = m.groupValues[1].toIntOrNull() ?: return null
            val sm = m.groupValues[2].toIntOrNull() ?: return null
            val eh = m.groupValues[3].toIntOrNull() ?: return null
            val em = m.groupValues[4].toIntOrNull() ?: return null
            if (sh !in 0..23 || sm !in 0..59) return null
            if (eh !in 0..24 || em !in 0..59 || (eh == 24 && em != 0)) return null
            val startMin = sh * 60 + sm
            val endMin = if (eh == 24 && em == 0) 24 * 60 else eh * 60 + em
            ranges.add(startMin to endMin)
        }
        return ParsedHoursRule(days = days, isOff = false, ranges = ranges)
    }

    private fun parseDaySelector(dayPart: String): Set<Int>? {
        val cleaned = dayPart.trim().trimEnd(',', ':')
        if (cleaned.isEmpty()) return null
        val out = LinkedHashSet<Int>()
        for (segment in cleaned.split(",")) {
            val seg = segment.trim()
            if (seg.isEmpty()) return null
            if (seg.contains('-')) {
                val bounds = seg.split("-").map { it.trim() }
                if (bounds.size != 2) return null
                val s = DAY_ORDER[bounds[0]] ?: return null
                val e = DAY_ORDER[bounds[1]] ?: return null
                var cur = s
                while (true) {
                    out.add(cur)
                    if (cur == e) break
                    cur = (cur + 1) % 7
                }
            } else {
                val d = DAY_ORDER[seg] ?: return null
                out.add(d)
            }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun calendarDayToIndex(calDay: Int): Int = when (calDay) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        else -> 6
    }

    /**
     * Backwards-compatible helper returning true (open), false (closed), or null (unknown/ambiguous).
     */
    fun parseOsmOpeningHoursStatus(
        raw: String?,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean? = when (evaluateOsmOpeningHours(raw, nowMillis, timeZone)) {
        OpeningHoursState.OPEN -> true
        OpeningHoursState.CLOSED -> false
        OpeningHoursState.UNKNOWN -> null
    }

    /**
     * Estimates tile count for a bounding box across zoom levels to obey OpenFreeMap offline limits.
     */
    fun estimateTileCount(
        minLat: Double,
        minLon: Double,
        maxLat: Double,
        maxLon: Double,
        minZoom: Int,
        maxZoom: Int
    ): Int {
        var total = 0
        for (z in minZoom..maxZoom) {
            val n = 1 shl z
            val xMin = ((minLon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
            val xMax = ((maxLon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
            val yMin = latToTileY(maxLat, z).coerceIn(0, n - 1)
            val yMax = latToTileY(minLat, z).coerceIn(0, n - 1)
            total += (xMax - xMin + 1) * (yMax - yMin + 1)
        }
        return total
    }

    private fun latToTileY(lat: Double, zoom: Int): Int {
        val latRad = Math.toRadians(lat)
        val n = 1 shl zoom
        return ((1.0 - kotlin.math.ln(kotlin.math.tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt()
    }
}
