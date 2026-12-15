package com.odaq.maps

import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.DistanceUnit
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.remote.SearchRepository
import com.odaq.maps.map.OdaqMapStyleBuilder
import com.odaq.maps.util.GeoMath
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathTest {

    @Test
    fun distanceBetweenAnkaraAndIstanbulIsRealistic() {
        val ankara = GeoPoint(39.92077, 32.85411)
        val istanbul = GeoPoint(41.00824, 28.97836)
        val km = GeoMath.distanceMeters(ankara, istanbul) / 1000.0
        assertTrue("Expected ~350km straight line, got $km", km in 340.0..365.0)
    }

    @Test
    fun coordinateParserHandlesDecimalAndGeoUris() {
        val p1 = GeoMath.parseCoordinates("39.92077, 32.85411")
        assertNotNull(p1)
        assertEquals(39.92077, p1!!.lat, 0.0001)
        assertEquals(32.85411, p1.lon, 0.0001)

        val p2 = GeoMath.parseCoordinates("geo:38.4192,27.1287?z=15")
        assertNotNull(p2)
        assertEquals(38.4192, p2!!.lat, 0.0001)
        assertEquals(27.1287, p2.lon, 0.0001)

        assertNull(GeoMath.parseCoordinates("Kızılay Ankara"))
    }

    @Test
    fun routeSnappingDetectsOnRouteAndOffRouteAccurately() {
        val route = listOf(
            GeoPoint(39.9200, 32.8500),
            GeoPoint(39.9200, 32.8600),
            GeoPoint(39.9200, 32.8700)
        )
        val onRoute = GeoMath.snapToRoute(GeoPoint(39.92005, 32.8550), route)
        assertTrue("Expected < 10m off-route, got ${onRoute.distanceFromRouteMeters}", onRoute.distanceFromRouteMeters < 10.0)
        assertTrue("Expected remaining > 1000m", onRoute.remainingDistanceMeters > 1000.0)

        val offRoute = GeoMath.snapToRoute(GeoPoint(39.9210, 32.8550), route)
        assertTrue("Expected > 80m off-route, got ${offRoute.distanceFromRouteMeters}", offRoute.distanceFromRouteMeters > 80.0)
    }

    @Test
    fun formattingWorksInTurkishAndEnglish() {
        assertEquals("450 m", GeoMath.formatDistance(452.0, AppLanguage.TURKISH))
        assertEquals("2,4 km", GeoMath.formatDistance(2410.0, AppLanguage.TURKISH))
        assertEquals("2.4 km", GeoMath.formatDistance(2410.0, AppLanguage.ENGLISH))
        assertEquals("1 sa 25 dk", GeoMath.formatDuration(5100.0, AppLanguage.TURKISH))
        assertEquals("1h 25m", GeoMath.formatDuration(5100.0, AppLanguage.ENGLISH))
    }

    @Test
    fun milesAndSpeedUnitsAreConvertedCorrectly() {
        assertEquals("2.0 mi", GeoMath.formatDistance(3218.7, AppLanguage.ENGLISH, DistanceUnit.MILES))
        assertTrue(GeoMath.formatDistance(100.0, AppLanguage.ENGLISH, DistanceUnit.MILES).endsWith("ft"))
        assertEquals(62, GeoMath.formatSpeedValue(100, DistanceUnit.MILES))
        assertEquals(100, GeoMath.formatSpeedValue(100, DistanceUnit.KM))
        assertEquals("km/sa", GeoMath.speedUnitLabel(AppLanguage.TURKISH, DistanceUnit.KM))
        assertEquals("km/h", GeoMath.speedUnitLabel(AppLanguage.ENGLISH, DistanceUnit.KM))
        assertEquals("mph", GeoMath.speedUnitLabel(AppLanguage.TURKISH, DistanceUnit.MILES))
    }

    private fun wednesdayAt(hour: Int): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 16, hour, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun openingHoursNeverFabricateStatus() {
        assertEquals(true, GeoMath.parseOsmOpeningHoursStatus("24/7"))
        assertNull(GeoMath.parseOsmOpeningHoursStatus(null))
        assertNull(GeoMath.parseOsmOpeningHoursStatus(""))
        assertEquals(true, GeoMath.parseOsmOpeningHoursStatus("Mo-Fr 09:00-18:00", wednesdayAt(10)))
        assertEquals(false, GeoMath.parseOsmOpeningHoursStatus("Mo-Fr 09:00-18:00", wednesdayAt(20)))
        assertEquals(true, GeoMath.parseOsmOpeningHoursStatus("18:00-02:00", wednesdayAt(23)))
        assertEquals(false, GeoMath.parseOsmOpeningHoursStatus("Mo-Su 09:00-18:00; We off", wednesdayAt(10)))
    }

    @Test
    fun turkishSearchFoldingOverpassRegexAndOvertureShardResolutionWork() {
        assertEquals("kizilay ankara", SearchRepository.foldTurkish("Kızılay, Ankara"))
        assertEquals("file metal yapi sanayii", SearchRepository.foldTurkish("FİLE METAL YAPI SANAYİİ"))
        assertEquals("saray kahramankazan", SearchRepository.cleanTurkishAddressQuery("Saray Mahallesi Kahramankazan"))

        val regex = SearchRepository.buildOverpassPosixRegex("file metal")
        assertFalse("POSIX regex must never contain Java \\Q", regex.contains("\\Q"))
        assertFalse("POSIX regex must never contain Java \\E", regex.contains("\\E"))
        assertTrue(Regex(regex, RegexOption.IGNORE_CASE).containsMatchIn("FİLE METAL YAPI SANAYİİ"))

        val shards = setOf("kes", "ke_", "ro", "z_")
        val split2 = setOf("ke")
        assertEquals("kes", SearchRepository.resolveOvertureShard("KESSAN", shards, split2))
        assertEquals("ke_", SearchRepository.resolveOvertureShard("Kezban", shards, split2))
        assertEquals("ro", SearchRepository.resolveOvertureShard("Rol", shards, split2))
        assertEquals("z_", SearchRepository.resolveOvertureShard("Zyx", shards, split2))
    }

    @Test
    fun searchRankingPrioritizesTrueTurkishAddressOverFillerNoise() {
        val ankara = GeoPoint(39.92077, 32.85411)
        val noise = PlaceResult("n1", "Mahallesi", "Ahvatyaka, İskilip, Çorum", 40.73, 34.47)
        val realMatch = PlaceResult("r1", "Saray", "Saray, Kahramankazan, Ankara", 40.041, 32.635)

        val ranked = SearchRepository.rankAndDedupe(
            query = "saray mahallesi kahramankazan",
            userOrigin = ankara,
            primary = listOf(noise, realMatch),
            secondary = emptyList()
        )
        assertEquals("r1", ranked.first().id)
    }

    @Test
    fun amoledStyleUsesTrueBlackAnd3dBuildings() {
        val amoled = OdaqMapStyleBuilder.buildStyleJson(isDark = true, layerType = MapLayerType.VECTOR_3D, isAmoled = true)
        assertTrue(amoled.contains("#05070B"))
        assertTrue(amoled.contains("fill-extrusion"))
    }

    @Test
    fun mapStylesContainValid3dAndSatelliteLayersWithoutNeonOrPurple() {
        val dark3d = OdaqMapStyleBuilder.buildStyleJson(isDark = true, layerType = MapLayerType.VECTOR_3D)
        assertTrue(dark3d.contains("fill-extrusion"))
        assertTrue(dark3d.contains("tiles.openfreemap.org/planet"))
        assertTrue(!dark3d.contains("#800080"))

        val sat = OdaqMapStyleBuilder.buildStyleJson(isDark = true, layerType = MapLayerType.SATELLITE)
        assertTrue(sat.contains("tiles.maps.eox.at"))
    }

    @Test
    fun offlineRegionTileCountsRespectOpenFreeMapLimits() {
        // Verify Ankara zoom 9..14 tile count stays safely within OpenFreeMap's 3,000-tile ToS limit
        val ankaraTiles = GeoMath.estimateTileCount(39.78, 32.60, 40.06, 33.04, 9, 14)
        assertTrue("Ankara tile count $ankaraTiles exceeded 3000 limit", ankaraTiles <= 3000)

        val turkeyOverviewTiles = GeoMath.estimateTileCount(35.80, 25.60, 42.15, 44.85, 4, 9)
        assertTrue("Turkey overview tile count $turkeyOverviewTiles exceeded 3000 limit", turkeyOverviewTiles <= 3000)
    }
}
