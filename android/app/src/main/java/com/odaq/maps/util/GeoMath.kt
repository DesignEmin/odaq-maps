package com.odaq.maps.util

import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.GeoPoint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_M = 6371000.0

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

    data class RouteSnapResult(
        val closestIndex: Int,
        val distanceFromRouteMeters: Double,
        val remainingDistanceMeters: Double,
        val snappedPoint: GeoPoint
    )

    /**
     * Projects a GPS position onto the route polyline and computes exact off-route distance & remaining meters.
     */
    fun snapToRoute(current: GeoPoint, route: List<GeoPoint>): RouteSnapResult {
        if (route.isEmpty()) {
            return RouteSnapResult(0, Double.MAX_VALUE, 0.0, current)
        }
        if (route.size == 1) {
            val d = distanceMeters(current, route[0])
            return RouteSnapResult(0, d, d, route[0])
        }

        var bestDist = Double.MAX_VALUE
        var bestSegIdx = 0
        var bestPoint = route[0]

        val cosLat = cos(Math.toRadians(current.lat))
        for (i in 0 until route.lastIndex) {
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
            if (d < bestDist) {
                bestDist = d
                bestSegIdx = i
                bestPoint = GeoPoint(projLat, projLon)
            }
        }

        var remaining = distanceMeters(bestPoint, route[bestSegIdx + 1])
        for (i in (bestSegIdx + 1) until route.lastIndex) {
            remaining += distanceMeters(route[i], route[i + 1])
        }

        return RouteSnapResult(
            closestIndex = bestSegIdx,
            distanceFromRouteMeters = bestDist,
            remainingDistanceMeters = remaining,
            snappedPoint = bestPoint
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

    fun formatDistance(meters: Double, lang: AppLanguage): String {
        return when {
            meters < 1000.0 -> {
                val rounded = if (meters < 100) (meters / 5).roundToInt() * 5 else (meters / 10).roundToInt() * 10
                "${rounded.coerceAtLeast(5)} m"
            }
            meters < 10_000.0 -> String.format(Locale.US, "%.1f km", meters / 1000.0)
            else -> "${(meters / 1000.0).roundToInt()} km"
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
