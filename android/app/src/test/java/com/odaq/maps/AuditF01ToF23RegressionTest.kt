package com.odaq.maps

import com.odaq.maps.data.local.FavoriteRouteEntity
import com.odaq.maps.data.local.SavedPlaceEntity
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.AppUpdateInfo
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.LocationPermissionLevel
import com.odaq.maps.data.model.LocationState
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.OfflineComponentState
import com.odaq.maps.data.model.OfflineRegionSpec
import com.odaq.maps.data.model.OfflineRegionStatus
import com.odaq.maps.data.model.OpeningHoursState
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.RouteManeuver
import com.odaq.maps.data.model.RouteOptions
import com.odaq.maps.data.model.RoutePreviewLoadState
import com.odaq.maps.data.model.RouteRequestSignature
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.data.model.TripStop
import com.odaq.maps.data.offline.OfflineGraphPathfinder
import com.odaq.maps.data.offline.OfflineRoadEdge
import com.odaq.maps.data.offline.OfflineRoadGraph
import com.odaq.maps.data.offline.OfflineRoadNode
import com.odaq.maps.data.offline.OfflineTurnRestriction
import com.odaq.maps.data.remote.RoutingRepository
import com.odaq.maps.data.remote.SearchRepository
import com.odaq.maps.navigation.GpsFix
import com.odaq.maps.navigation.HeadingResolver
import com.odaq.maps.navigation.LocationQualityEvaluator
import com.odaq.maps.navigation.ManeuverAnnouncementGate
import com.odaq.maps.navigation.NavigationProgressEngine
import com.odaq.maps.ui.ActiveNavState
import com.odaq.maps.ui.MainSheetMode
import com.odaq.maps.ui.OdaqUiState
import com.odaq.maps.ui.OdaqViewModel
import com.odaq.maps.ui.RoutePreviewState
import com.odaq.maps.update.UpdateErrorCode
import com.odaq.maps.update.UpdateManifestValidator
import com.odaq.maps.util.GeoMath
import com.odaq.maps.util.OdaqStrings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Comprehensive regression test suite covering Audit Findings F01–F23
 * across all 15 acceptance scenarios on genuine production logic.
 */
class AuditF01ToF23RegressionTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // --- F01: Real Lane Guidance (Zero Fabrication) ---

    @Test
    fun f01_realLanesParsedAccuratelyAndAbsentLanesStayEmpty() {
        val rawJson = """
            [
              {"directions": ["straight"], "valid": false},
              {"directions": ["straight", "right"], "activeDirections": ["right"], "valid": true},
              {"directions": ["right", "sharp_right"], "recommendedDirection": "right", "valid": true}
            ]
        """.trimIndent()
        val arr = json.parseToJsonElement(rawJson).jsonArray
        val lanes = RoutingRepository.parseProviderLanes(arr)

        assertEquals(3, lanes.size)
        assertFalse(lanes[0].isValid)
        assertEquals(listOf("straight"), lanes[0].directions)
        assertTrue(lanes[0].activeDirections.isEmpty())

        assertTrue(lanes[1].isValid)
        assertEquals(listOf("straight", "right"), lanes[1].directions)
        assertEquals(listOf("right"), lanes[1].activeDirections)

        assertTrue(lanes[2].isValid)
        assertEquals(listOf("right", "sharp_right"), lanes[2].directions)
        assertEquals(listOf("right"), lanes[2].activeDirections)

        assertTrue(RoutingRepository.parseProviderLanes(null).isEmpty())
        assertTrue(RoutingRepository.parseProviderLanes(json.parseToJsonElement("[]").jsonArray).isEmpty())
    }

    // --- F02: Real Posted Speed Limit Parsing ---

    @Test
    fun f02_osmMaxSpeedParsesUnitsAndRejectsConditionalOrAmbiguousTags() {
        assertEquals(50, GeoMath.parseOsmMaxSpeedKmh("50"))
        assertEquals(90, GeoMath.parseOsmMaxSpeedKmh("90 km/h"))
        assertEquals(120, GeoMath.parseOsmMaxSpeedKmh("120 kph"))
        assertEquals(48, GeoMath.parseOsmMaxSpeedKmh("30 mph"))
        assertEquals(113, GeoMath.parseOsmMaxSpeedKmh("70 mph"))

        // Reject conditional, multi-value, non-numeric, and out-of-range tags
        assertNull(GeoMath.parseOsmMaxSpeedKmh(null))
        assertNull(GeoMath.parseOsmMaxSpeedKmh(""))
        assertNull(GeoMath.parseOsmMaxSpeedKmh("50;30"))
        assertNull(GeoMath.parseOsmMaxSpeedKmh("70 @ (wet)"))
        assertNull(GeoMath.parseOsmMaxSpeedKmh("none"))
        assertNull(GeoMath.parseOsmMaxSpeedKmh("signals"))
        assertNull(GeoMath.parseOsmMaxSpeedKmh("TR:urban"))
        assertNull(GeoMath.parseOsmMaxSpeedKmh("500"))
    }

    // --- F03: Active Destination & Navigation Preservation ---

    @Test
    fun f03_inspectingPoiDoesNotOverwriteActiveTripDestinationOrStops() {
        val destB = PlaceResult("dest_b", "Esenboğa Havalimanı", "Ankara", 40.1281, 32.9951)
        val poiC = PlaceResult("poi_c", "Opet Benzinlik", "Pursaklar", 40.0410, 32.9050)
        val route = sampleStraightRoute(10_000.0, 600.0)
        val active = ActiveNavState(
            destination = destB,
            stops = emptyList(),
            route = route
        )

        // Inspecting POI C updates inspectedPlace only; activeNav.destination stays B
        val inspectingState = OdaqUiState(
            sheetMode = MainSheetMode.PLACE_DETAIL,
            inspectedPlace = poiC,
            activeNav = active
        )
        assertEquals("poi_c", inspectingState.selectedPlace?.id)
        assertEquals("dest_b", inspectingState.activeNav?.destination?.id)

        // Snapshot round-trip preserves active destination and added stop C
        val withStop = active.copy(stops = listOf(TripStop(id = "s1", place = poiC)))
        val restored = ActiveNavState.fromSnapshot(
            json.decodeFromString(json.encodeToString(withStop.toSnapshot()))
        )
        assertEquals("dest_b", restored.destination.id)
        assertEquals(1, restored.stops.size)
        assertEquals("poi_c", restored.stops.first().place.id)
        assertFalse(restored.stops.first().visited)
    }

    // --- F04: Stale Route & Racing Request Guards ---

    @Test
    fun f04_previewStartBlockedOnLoadingAndErrorEnabledOnlyOnMatchingSuccess() {
        val destA = PlaceResult("a", "A", "Ankara", 39.92, 32.85)
        val destB = PlaceResult("b", "B", "Ankara", 39.95, 32.88)
        val sigA = RouteRequestSignature(39.90, 32.84, destA.id, destA.lat, destA.lon, emptyList(), RouteOptions())
        val sigB = RouteRequestSignature(39.90, 32.84, destB.id, destB.lat, destB.lon, emptyList(), RouteOptions())
        val routeA = sampleStraightRoute(5_000.0, 300.0)

        val successA = OdaqUiState(
            sheetMode = MainSheetMode.ROUTE_PREVIEW,
            routePreview = RoutePreviewState(
                destination = destA,
                loadState = RoutePreviewLoadState.Success(1L, sigA, listOf(routeA), 0)
            )
        )
        assertTrue(successA.canStartPreviewNavigation)

        // Switching to dest B puts preview into Loading -> clears routes & disables Start
        val loadingB = successA.copy(
            routePreview = RoutePreviewState(
                destination = destB,
                loadState = RoutePreviewLoadState.Loading(2L, sigB)
            )
        )
        assertFalse(loadingB.canStartPreviewNavigation)
        assertTrue(loadingB.routes.isEmpty())

        // If dest B fails, Error state NEVER exposes route A or enables Start
        val errorB = loadingB.copy(
            routePreview = RoutePreviewState(
                destination = destB,
                loadState = RoutePreviewLoadState.Error(2L, sigB, "Route failed")
            )
        )
        assertFalse(errorB.canStartPreviewNavigation)
        assertTrue(errorB.routes.isEmpty())
    }

    // --- F05: Fresh & Reliable Location Arbitration ---

    @Test
    fun f05_locationArbitrationAndStateClassificationHandleStaleCachedCoarseAndRecovery() {
        val nowNanos = 100_000_000_000L // 100s monotonic

        val cachedOld = GpsFix(39.92, 32.85, null, null, 15f, 1000L, nowNanos - 40_000_000_000L, "gps", isCached = true)
        val freshGps = GpsFix(39.921, 32.851, 36f, 90f, 8f, 2000L, nowNanos - 1_000_000_000L, "gps", isCached = false)
        val poorNetwork = GpsFix(39.922, 32.852, null, null, 85f, 2500L, nowNanos - 500_000_000L, "network", isCached = false)
        val staleGps = GpsFix(39.921, 32.851, 36f, 90f, 8f, 2000L, nowNanos - 25_000_000_000L, "gps", isCached = false)

        // Live GPS supersedes cached seed; poor network does NOT clobber fresh accurate GPS
        assertTrue(LocationQualityEvaluator.isBetterFix(freshGps, cachedOld))
        assertFalse(LocationQualityEvaluator.isBetterFix(cachedOld, freshGps))
        assertFalse(LocationQualityEvaluator.isBetterFix(poorNetwork, freshGps))

        // Distinct location states
        assertEquals(
            LocationState.NO_PERMISSION,
            LocationQualityEvaluator.classifyState(LocationPermissionLevel.NONE, true, freshGps, nowNanos)
        )
        assertEquals(
            LocationState.GPS_DISABLED,
            LocationQualityEvaluator.classifyState(LocationPermissionLevel.FINE, false, freshGps, nowNanos)
        )
        assertEquals(
            LocationState.COARSE_ONLY,
            LocationQualityEvaluator.classifyState(LocationPermissionLevel.COARSE, true, freshGps, nowNanos)
        )
        assertEquals(
            LocationState.WAITING_FIRST_FIX,
            LocationQualityEvaluator.classifyState(LocationPermissionLevel.FINE, true, null, nowNanos)
        )
        assertEquals(
            LocationState.WEAK_OR_STALE,
            LocationQualityEvaluator.classifyState(LocationPermissionLevel.FINE, true, cachedOld, nowNanos)
        )
        assertEquals(
            LocationState.WEAK_OR_STALE,
            LocationQualityEvaluator.classifyState(LocationPermissionLevel.FINE, true, staleGps, nowNanos)
        )
        assertEquals(
            LocationState.WEAK_OR_STALE,
            LocationQualityEvaluator.classifyState(LocationPermissionLevel.FINE, true, poorNetwork, nowNanos)
        )
        assertEquals(
            LocationState.RELIABLE,
            LocationQualityEvaluator.classifyState(LocationPermissionLevel.FINE, true, freshGps, nowNanos)
        )
    }

    // --- F06: Stable Stop-and-Go ETA Regression ---

    @Test
    fun f06_stopAndGoSpeedDropOn18km22MinRouteNeverCausesWildEtaJumps() {
        val route = sampleStraightRoute(distanceMeters = 18_000.0, durationSeconds = 22.0 * 60.0)
        val cumDist = GeoMath.computeCumulativeDistances(route.geometry)
        val startPt = route.geometry.first()

        var prevEta = route.durationSeconds // 1320s = 22 min
        val speedsKmh = listOf(10f, 7f, 6f, 0f)
        for ((idx, spd) in speedsKmh.withIndex()) {
            val fix = GpsFix(
                lat = startPt.lat,
                lon = startPt.lon + (idx * 0.0001),
                speedKmh = spd,
                bearing = 90f,
                accuracyMeters = 6f,
                timestampMs = 10_000L + idx * 2_000L,
                elapsedRealtimeNanos = 10_000_000_000L + idx * 2_000_000_000L,
                provider = "gps",
                isCached = false
            )
            val tick = NavigationProgressEngine.evaluateTick(
                input = NavigationProgressEngine.ProgressInput(
                    route = route,
                    mode = TransportMode.DRIVE,
                    stops = emptyList(),
                    currentManeuverIndex = 0,
                    lastShapeIndex = 0,
                    distanceAlongRouteMeters = 0.0,
                    previousSmoothedEtaSeconds = prevEta,
                    traveledMeters = 0.0,
                    maxSpeedKmh = 0f,
                    offRouteStrikeCount = 0,
                    lastRerouteMs = 0L,
                    speedAlertsEnabled = true,
                    lastSpeedWarningMs = 0L,
                    lastFix = null
                ),
                fix = fix,
                locationState = LocationState.RELIABLE,
                cumDist = cumDist,
                nowMs = 10_000L + idx * 2_000L
            )
            prevEta = tick.remainingDurationSeconds
            val etaMinutes = prevEta / 60.0
            assertTrue(
                "ETA jumped wildly at speed $spd km/h: $etaMinutes min (expected stable ~20..24 min)",
                etaMinutes in 19.0..24.5
            )
        }
    }

    // --- F07: Along-Route Maneuver Distance & Parallel-Road Arrival Prevention ---

    @Test
    fun f07_windingRoadUsesAlongRouteDistanceAndRejectsPrematureParallelRoadArrival() {
        // U-shaped route: goes East 400m, turns North 40m, comes West 400m (crow-flies start->end is only ~40m!)
        val uGeom = listOf(
            GeoPoint(39.92000, 32.85000),
            GeoPoint(39.92000, 32.85468), // ~400m East
            GeoPoint(39.92036, 32.85468), // ~40m North
            GeoPoint(39.92036, 32.85000)  // ~400m West
        )
        val cumDist = GeoMath.computeCumulativeDistances(uGeom)
        val turnManeuver = RouteManeuver(
            index = 1, type = 15, instruction = "Sola dön", verbalPreInstruction = "Sola dön",
            lengthMeters = 400.0, timeSeconds = 40.0, beginShapeIndex = 2, endShapeIndex = 3,
            lat = uGeom[2].lat, lon = uGeom[2].lon
        )

        // User near start (heading East 90°): crow-flies to final destination is ~40m,
        // but remaining road distance is > 800m -> MUST NOT trigger premature arrival!
        val crowFliesToDest = GeoMath.distanceMeters(uGeom[0], uGeom[3])
        assertTrue("Crow-flies should be < 50m, got $crowFliesToDest", crowFliesToDest < 50.0)

        val snap = GeoMath.snapToRouteWithProgress(uGeom[0], uGeom, cumDist, lastShapeIndex = 0, userBearingDegrees = 90f)
        val alongToTurn = GeoMath.alongRouteDistanceToManeuver(turnManeuver, cumDist, snap.distanceAlongRouteMeters)
        assertTrue("Along-route distance to turn should be > 400m, got $alongToTurn", alongToTurn > 400.0)

        assertFalse(
            "Parallel road near destination with > 700m remaining must NEVER trigger arrival",
            GeoMath.shouldTriggerArrival(
                mode = TransportMode.DRIVE,
                fixAccuracyMeters = 8f,
                remainingRouteMeters = snap.remainingDistanceMeters,
                crowFliesToDestinationMeters = crowFliesToDest,
                distanceFromRouteMeters = snap.distanceFromRouteMeters,
                hasUnvisitedStops = false
            )
        )

        // Near actual end of route: arrival triggers cleanly for DRIVE
        assertTrue(
            GeoMath.shouldTriggerArrival(
                mode = TransportMode.DRIVE,
                fixAccuracyMeters = 10f,
                remainingRouteMeters = 20.0,
                crowFliesToDestinationMeters = 18.0,
                distanceFromRouteMeters = 6.0,
                hasUnvisitedStops = false
            )
        )
        // WALK requires closer precision (<= 18m dest, <= 20m remaining)
        assertFalse(
            GeoMath.shouldTriggerArrival(
                mode = TransportMode.WALK,
                fixAccuracyMeters = 10f,
                remainingRouteMeters = 35.0,
                crowFliesToDestinationMeters = 25.0,
                distanceFromRouteMeters = 4.0,
                hasUnvisitedStops = false
            )
        )
    }

    // --- F10: Visited Intermediate Stops Never Re-Added on Reroute ---

    @Test
    fun f10_visitedStopRequiresReliableFixAndIsExcludedFromRerouteWaypoints() {
        val route = sampleStraightRoute(2_000.0, 120.0)
        val cumDist = GeoMath.computeCumulativeDistances(route.geometry)
        val midPt = route.geometry[route.geometry.size / 2]
        val stopPlace = PlaceResult("stop_fuel", "Shell", "Bulvar", midPt.lat, midPt.lon)
        val boundStops = NavigationProgressEngine.bindStopsToRoute(
            listOf(TripStop(id = "ts1", place = stopPlace)),
            route
        )

        val fixAtStop = GpsFix(midPt.lat, midPt.lon, 30f, 90f, 8f, 5000L, 5_000_000_000L, "gps", isCached = false)

        // Weak GPS must NOT mark stop as visited
        val weakTick = NavigationProgressEngine.evaluateTick(
            input = NavigationProgressEngine.ProgressInput(
                route = route, mode = TransportMode.DRIVE, stops = boundStops,
                currentManeuverIndex = 0, lastShapeIndex = 0, distanceAlongRouteMeters = 0.0,
                previousSmoothedEtaSeconds = 120.0, traveledMeters = 0.0, maxSpeedKmh = 0f,
                offRouteStrikeCount = 0, lastRerouteMs = 0L, speedAlertsEnabled = true,
                lastSpeedWarningMs = 0L, lastFix = null
            ),
            fix = fixAtStop.copy(accuracyMeters = 90f),
            locationState = LocationState.WEAK_OR_STALE,
            cumDist = cumDist,
            nowMs = 5000L
        )
        assertFalse(weakTick.updatedStops.first().visited)

        // Reliable GPS at stop marks it visited -> ActiveNavState.unvisitedStops becomes empty!
        val reliableTick = NavigationProgressEngine.evaluateTick(
            input = NavigationProgressEngine.ProgressInput(
                route = route, mode = TransportMode.DRIVE, stops = boundStops,
                currentManeuverIndex = 0, lastShapeIndex = 0, distanceAlongRouteMeters = 0.0,
                previousSmoothedEtaSeconds = 120.0, traveledMeters = 0.0, maxSpeedKmh = 0f,
                offRouteStrikeCount = 0, lastRerouteMs = 0L, speedAlertsEnabled = true,
                lastSpeedWarningMs = 0L, lastFix = null
            ),
            fix = fixAtStop,
            locationState = LocationState.RELIABLE,
            cumDist = cumDist,
            nowMs = 6000L
        )
        assertTrue(reliableTick.updatedStops.first().visited)
        assertNotNull(reliableTick.newlyVisitedStop)

        val activeAfter = ActiveNavState(
            destination = PlaceResult("dest", "Hedef", "Ankara", route.geometry.last().lat, route.geometry.last().lon),
            stops = reliableTick.updatedStops,
            route = route
        )
        assertTrue("Visited stop must not be included in reroute unvisitedStops", activeAfter.unvisitedStops.isEmpty())
    }

    // --- F08 & F09: Verified Offline Pack & Real Offline Routing Constraints ---

    @Test
    fun f08_offlineRegionRoutingReadyRequiresVerifiedGraphAndRoutingSupport() {
        val overviewSpec = OfflineRegionSpec(
            id = "turkiye_genel", nameTr = "Türkiye", nameEn = "Türkiye",
            minLat = 35.8, minLon = 25.6, maxLat = 42.1, maxLon = 44.8,
            minZoom = 4.0, maxZoom = 9.0, estimatedMb = 28,
            centerLat = 39.0, centerLon = 35.2, supportsOfflineRouting = false
        )
        val overviewStatus = OfflineRegionStatus(
            spec = overviewSpec, isDownloaded = true,
            tilesState = OfflineComponentState.VERIFIED,
            poiState = OfflineComponentState.VERIFIED,
            graphState = OfflineComponentState.NOT_APPLICABLE
        )
        assertFalse("Overview pack must never claim routing readiness", overviewStatus.isRoutingReady)

        val citySpec = overviewSpec.copy(id = "ankara", supportsOfflineRouting = true)
        val failedGraphCity = OfflineRegionStatus(
            spec = citySpec, isDownloaded = false,
            tilesState = OfflineComponentState.VERIFIED,
            poiState = OfflineComponentState.VERIFIED,
            graphState = OfflineComponentState.FAILED,
            roadNodesCount = 0
        )
        assertFalse(failedGraphCity.isRoutingReady)

        val verifiedCity = failedGraphCity.copy(
            isDownloaded = true,
            graphState = OfflineComponentState.VERIFIED,
            roadNodesCount = 1200
        )
        assertTrue(verifiedCity.isRoutingReady)
    }

    @Test
    fun f09_offlineRouterRespectsModeAccessTurnRestrictionsAvoidancesWaypointsAndSnapLimit() {
        // Graph layout:
        // 1 --(way 10, residential, 200m)--> 2 --(way 20, motorway, toll, 200m)--> 3
        //                                    2 --(way 30, secondary, free, 250m)--> 4 --(way 40, secondary, 250m)--> 3
        //                                    1 --(way 50, footway only, 300m)--> 3
        val n1 = OfflineRoadNode(1L, 39.9200, 32.8500)
        val n2 = OfflineRoadNode(2L, 39.9200, 32.8523)
        val n3 = OfflineRoadNode(3L, 39.9200, 32.8546)
        val n4 = OfflineRoadNode(4L, 39.9220, 32.8535)

        val d12 = GeoMath.distanceMeters(n1.lat, n1.lon, n2.lat, n2.lon)
        val d23 = GeoMath.distanceMeters(n2.lat, n2.lon, n3.lat, n3.lon)
        val d24 = GeoMath.distanceMeters(n2.lat, n2.lon, n4.lat, n4.lon)
        val d43 = GeoMath.distanceMeters(n4.lat, n4.lon, n3.lat, n3.lon)
        val d13 = GeoMath.distanceMeters(n1.lat, n1.lon, n3.lat, n3.lon)

        val graph = OfflineRoadGraph(
            regionId = "test_ankara",
            nodes = listOf(n1, n2, n3, n4),
            edges = listOf(
                OfflineRoadEdge(1L, 2L, d12, "Atatürk Blv", routingSpeedKmh = 50, highwayType = "residential", postedSpeedLimitKmh = 50, driveAllowed = true, walkAllowed = true, bikeAllowed = true, wayId = 10L),
                // Motorway + toll direct link (drive only, no walk/bike!)
                OfflineRoadEdge(2L, 3L, d23, "O-20 Otoyolu", routingSpeedKmh = 110, highwayType = "motorway", postedSpeedLimitKmh = 120, driveAllowed = true, walkAllowed = false, bikeAllowed = false, isToll = true, wayId = 20L),
                // Free secondary detour via node 4 (drive + walk + bike, NO posted maxspeed -> null!)
                OfflineRoadEdge(2L, 4L, d24, "Tunalı Cad", routingSpeedKmh = 40, highwayType = "secondary", postedSpeedLimitKmh = null, driveAllowed = true, walkAllowed = true, bikeAllowed = true, isToll = false, wayId = 30L),
                OfflineRoadEdge(4L, 3L, d43, "Esat Cad", routingSpeedKmh = 40, highwayType = "secondary", postedSpeedLimitKmh = null, driveAllowed = true, walkAllowed = true, bikeAllowed = true, isToll = false, wayId = 40L),
                // Footway shortcut (walk only!)
                OfflineRoadEdge(1L, 3L, d13, "Park Yolu", routingSpeedKmh = 5, highwayType = "footway", postedSpeedLimitKmh = null, driveAllowed = false, walkAllowed = true, bikeAllowed = false, wayId = 50L)
            ),
            turnRestrictions = listOf(
                // Forbid turning from way 10 directly onto way 20 at node 2!
                OfflineTurnRestriction(fromWayId = 10L, viaNodeId = 2L, toWayId = 20L, restrictionType = "no_straight_on")
            ),
            minLat = 39.91, minLon = 32.84, maxLat = 39.93, maxLon = 32.86
        )

        val pStart = GeoPoint(n1.lat, n1.lon)
        val pEnd = GeoPoint(n3.lat, n3.lon)

        // 1. DRIVE must obey turn restriction (cannot take way 10 -> way 20 at node 2) and detour via node 4
        val driveRestricted = OfflineGraphPathfinder.computeRoute(
            graph, listOf(pStart, pEnd), RouteOptions(mode = TransportMode.DRIVE), AppLanguage.TURKISH
        )
        assertNotNull(driveRestricted)
        assertFalse("Turn restriction must prevent motorway toll edge", driveRestricted!!.hasToll)
        assertTrue(driveRestricted.geometry.any { GeoMath.distanceMeters(it, GeoPoint(n4.lat, n4.lon)) < 5.0 })
        // F02: Secondary road without posted maxspeed must leave speedLimitKmh == null on its maneuver!
        assertTrue(driveRestricted.maneuvers.any { it.streetName == "Tunalı Cad" && it.speedLimitKmh == null })

        // 2. Without turn restriction, avoidTolls still detours via node 4
        val noRestrGraph = graph.copy(turnRestrictions = emptyList())
        val driveFree = OfflineGraphPathfinder.computeRoute(
            noRestrGraph, listOf(pStart, pEnd), RouteOptions(mode = TransportMode.DRIVE, avoidTolls = true), AppLanguage.TURKISH
        )
        assertNotNull(driveFree)
        assertFalse(driveFree!!.hasToll)

        // 3. WALK takes footway (way 50), never motorway!
        val walkRoute = OfflineGraphPathfinder.computeRoute(
            noRestrGraph, listOf(pStart, pEnd), RouteOptions(mode = TransportMode.WALK), AppLanguage.TURKISH
        )
        assertNotNull(walkRoute)
        assertFalse(walkRoute!!.hasToll)
        assertTrue(walkRoute.maneuvers.any { it.streetName == "Park Yolu" })

        // 4. BIKE cannot use motorway or footway -> uses secondary road via node 4
        val bikeRoute = OfflineGraphPathfinder.computeRoute(
            noRestrGraph, listOf(pStart, pEnd), RouteOptions(mode = TransportMode.BIKE), AppLanguage.TURKISH
        )
        assertNotNull(bikeRoute)
        assertTrue(bikeRoute!!.geometry.any { GeoMath.distanceMeters(it, GeoPoint(n4.lat, n4.lon)) < 5.0 })

        // 5. Multi-waypoint ordering (1 -> 4 -> 3) works on unrestricted graph
        val multiWp = OfflineGraphPathfinder.computeRoute(
            noRestrGraph, listOf(pStart, GeoPoint(n4.lat, n4.lon), pEnd), RouteOptions(mode = TransportMode.DRIVE), AppLanguage.TURKISH
        )
        assertNotNull(multiWp)
        assertTrue(multiWp!!.geometry.any { GeoMath.distanceMeters(it, GeoPoint(n4.lat, n4.lon)) < 5.0 })

        // 6. Out-of-coverage point (> 500m from road network) returns null instead of straight-line hack!
        val farPoint = GeoPoint(39.9600, 32.9000)
        assertNull(
            OfflineGraphPathfinder.computeRoute(
                noRestrGraph, listOf(pStart, farPoint), RouteOptions(mode = TransportMode.DRIVE), AppLanguage.TURKISH
            )
        )
    }

    // --- F11 & F16 & F20: Traffic Independence, Battery Saver Layer Preservation, Compass/Heading ---

    @Test
    fun f11_f16_f20_trafficIndependenceBatterySaverAndHeadingResolverWorkCleanly() {
        // F11: Hiding traffic overlay does NOT disable routeOptions.useLiveTraffic
        val ui = OdaqUiState(
            trafficOverlayEnabled = false,
            trafficRoutingEnabled = true,
            routeOptions = RouteOptions(useLiveTraffic = true),
            mapLayer = MapLayerType.VECTOR_3D,
            batterySaverEnabled = true,
            locationHistoryEnabled = false
        )
        assertFalse(ui.trafficOverlayEnabled)
        assertTrue(ui.routeOptions.useLiveTraffic)

        // F16: Battery saver overrides rendered layer to 2D while preserving saved mapLayer = VECTOR_3D
        assertEquals(MapLayerType.VECTOR_2D, ui.effectiveMapLayer)
        assertEquals(MapLayerType.VECTOR_3D, ui.mapLayer)
        assertEquals(MapLayerType.VECTOR_3D, ui.copy(batterySaverEnabled = false).effectiveMapLayer)
        assertFalse("Location history must default OFF", ui.locationHistoryEnabled)

        // F20: HeadingResolver uses GPS course when moving >= 5 km/h, compass when stationary, null when no sensor
        val movingFix = GpsFix(39.92, 32.85, speedKmh = 45f, bearing = 135f, accuracyMeters = 8f, timestampMs = 1L, elapsedRealtimeNanos = 1L, provider = "gps")
        val stationaryFix = GpsFix(39.92, 32.85, speedKmh = 0.5f, bearing = 135f, accuracyMeters = 8f, timestampMs = 1L, elapsedRealtimeNanos = 1L, provider = "gps")

        assertEquals(135f, HeadingResolver.resolveHeading(movingFix, compassAzimuthDeg = 20f)!!, 0.01f)
        assertEquals(20f, HeadingResolver.resolveHeading(stationaryFix, compassAzimuthDeg = 20f)!!, 0.01f)
        assertNull("Without compass sensor and stationary, heading must be null (never fake North)", HeadingResolver.resolveHeading(stationaryFix, compassAzimuthDeg = null))

        // Circular smoothing across 355° -> 5° boundary wraps smoothly without swinging through 180°
        val smoothed = HeadingResolver.smoothAzimuth(previousDeg = 355f, rawDeg = 5f, alpha = 0.5f)
        assertTrue("Expected angle near 0°/360°, got $smoothed", smoothed <= 5f || smoothed >= 355f)
    }

    // --- F12 & F13: Composite Saved Place & Favorite Route Fingerprints ---

    @Test
    fun f12_f13_savedPlaceCompositeKeyAndFavoriteRouteFingerprintPreservePreferences() {
        val home = SavedPlaceEntity("special_HOME", "Ev", "Çankaya Ev", "Ankara", 39.90, 32.86, type = "HOME")
        val favSameId = home.copy(type = "FAVORITE")
        assertNotEquals(home.id to home.type, favSameId.id to favSameId.type)

        val origin = PlaceResult("o", "Kızılay", "", 39.9207, 32.8541)
        val stop = PlaceResult("s", "Bahçelievler", "", 39.9220, 32.8210)
        val dest = PlaceResult("d", "Kazan", "", 40.0410, 32.6355)

        val fpDrive = OdaqViewModel.buildRouteFingerprint(origin, listOf(stop), dest, RouteOptions(TransportMode.DRIVE, avoidTolls = true))
        val fpDriveSame = OdaqViewModel.buildRouteFingerprint(origin, listOf(stop), dest, RouteOptions(TransportMode.DRIVE, avoidTolls = true))
        val fpBike = OdaqViewModel.buildRouteFingerprint(origin, listOf(stop), dest, RouteOptions(TransportMode.BIKE, avoidTolls = true))
        val fpNoAvoid = OdaqViewModel.buildRouteFingerprint(origin, listOf(stop), dest, RouteOptions(TransportMode.DRIVE, avoidTolls = false))

        assertEquals(fpDrive, fpDriveSame)
        assertNotEquals(fpDrive, fpBike)
        assertNotEquals(fpDrive, fpNoAvoid)

        val favRoute = FavoriteRouteEntity(
            title = "Kızılay → Kazan",
            originName = origin.name, originLat = origin.lat, originLon = origin.lon,
            destName = dest.name, destLat = dest.lat, destLon = dest.lon,
            mode = TransportMode.BIKE.name,
            intermediateStopsJson = json.encodeToString(listOf(stop)),
            avoidTolls = true, avoidHighways = true, avoidFerries = false,
            fingerprint = fpBike
        )
        assertEquals(TransportMode.BIKE.name, favRoute.mode)
        assertTrue(favRoute.avoidTolls)
        assertTrue(favRoute.avoidHighways)
        assertEquals(1, json.decodeFromString<List<PlaceResult>>(favRoute.intermediateStopsJson).size)
    }

    // --- F17 & F18: Turkish Folding & Along-Route Corridor Ranking ---

    @Test
    fun f17_f18_turkishFoldingAndAlongRouteForwardCorridorFiltering() {
        assertEquals("cankaya", SearchRepository.foldTurkish("Çankaya"))
        assertEquals("sasmaz", SearchRepository.foldTurkish("Şaşmaz"))
        assertEquals("istanbul", SearchRepository.foldTurkish("İstanbul"))
        assertEquals("isparta", SearchRepository.foldTurkish("Isparta"))

        val route = sampleStraightRoute(5_000.0, 300.0)
        val cumDist = GeoMath.computeCumulativeDistances(route.geometry)
        val curIdx = 1 // 1 km along route
        val curAlong = cumDist[curIdx]

        val behindPoi = PlaceResult("behind", "Geri Benzinlik", "", route.geometry[0].lat, route.geometry[0].lon)
        val onCorridorPoi = PlaceResult("corridor", "Yol Üstü Opet", "", route.geometry[3].lat + 0.0005, route.geometry[3].lon) // ~55m offset
        val farSidePoi = PlaceResult("far", "Uzak Benzinlik", "", route.geometry[3].lat + 0.025, route.geometry[3].lon) // ~2.7km offset

        val ranked = GeoMath.filterAndRankAlongRoutePlaces(
            candidates = listOf(behindPoi, farSidePoi, onCorridorPoi),
            route = route.geometry,
            cumDist = cumDist,
            currentShapeIndex = curIdx,
            currentDistanceAlongMeters = curAlong,
            maxCorridorOffsetMeters = 600.0
        )

        assertTrue("POI behind traveler must be filtered out", ranked.none { it.place.id == "behind" })
        assertEquals("corridor", ranked.first().place.id)
        assertTrue(ranked.first().isOnRouteCorridor)
        assertNull("Detour seconds must never be fabricated without real routing", ranked.first().detourSeconds)

        val farEntry = ranked.first { it.place.id == "far" }
        assertFalse(farEntry.isOnRouteCorridor)
    }

    // --- F19: Strict Timezone-Aware Opening Hours ---

    @Test
    fun f19_openingHoursHandlesOvernightListsCommentsTimezonesAndAmbiguity() {
        val istanbulTz = TimeZone.getTimeZone("Europe/Istanbul")

        fun at(year: Int, monthZeroBased: Int, day: Int, hour: Int, min: Int): Long =
            Calendar.getInstance(istanbulTz).apply {
                set(year, monthZeroBased, day, hour, min, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

        // Dec 18, 2026 is Friday; Dec 19, 2026 is Saturday; Dec 16, 2026 is Wednesday
        val fri0100 = at(2026, Calendar.DECEMBER, 18, 1, 0)
        val fri2200 = at(2026, Calendar.DECEMBER, 18, 22, 0)
        val sat0100 = at(2026, Calendar.DECEMBER, 19, 1, 0)
        val sat0300 = at(2026, Calendar.DECEMBER, 19, 3, 0)
        val wed1330 = at(2026, Calendar.DECEMBER, 16, 13, 30)
        val wed1230 = at(2026, Calendar.DECEMBER, 16, 12, 30)

        // Overnight bug fix: "Fr 20:00-02:00" is CLOSED Fri 01:00, OPEN Fri 22:00 & Sat 01:00, CLOSED Sat 03:00
        assertEquals(OpeningHoursState.CLOSED, GeoMath.evaluateOsmOpeningHours("Fr 20:00-02:00", fri0100, istanbulTz))
        assertEquals(OpeningHoursState.OPEN, GeoMath.evaluateOsmOpeningHours("Fr 20:00-02:00", fri2200, istanbulTz))
        assertEquals(OpeningHoursState.OPEN, GeoMath.evaluateOsmOpeningHours("Fr 20:00-02:00", sat0100, istanbulTz))
        assertEquals(OpeningHoursState.CLOSED, GeoMath.evaluateOsmOpeningHours("Fr 20:00-02:00", sat0300, istanbulTz))

        // Comma-separated day lists & split midday shifts
        assertEquals(OpeningHoursState.OPEN, GeoMath.evaluateOsmOpeningHours("Mo,We,Fr 09:00-12:00, 13:00-18:00", wed1330, istanbulTz))
        assertEquals(OpeningHoursState.CLOSED, GeoMath.evaluateOsmOpeningHours("Mo,We,Fr 09:00-12:00, 13:00-18:00", wed1230, istanbulTz))
        assertEquals(OpeningHoursState.CLOSED, GeoMath.evaluateOsmOpeningHours("Mo,We,Fr 09:00-18:00", sat0100, istanbulTz))

        // Comments containing "coffee" / "office" must NOT false-trigger "off"
        assertEquals(OpeningHoursState.OPEN, GeoMath.evaluateOsmOpeningHours("Mo-Su 08:00-22:00 \"coffee shop office\"", wed1330, istanbulTz))

        // Unsupported/ambiguous selectors must return UNKNOWN (never fabricate Open/Closed!)
        assertEquals(OpeningHoursState.UNKNOWN, GeoMath.evaluateOsmOpeningHours("PH 10:00-16:00", wed1330, istanbulTz))
        assertEquals(OpeningHoursState.UNKNOWN, GeoMath.evaluateOsmOpeningHours("May-Sep 09:00-20:00", wed1330, istanbulTz))
        assertEquals(OpeningHoursState.UNKNOWN, GeoMath.evaluateOsmOpeningHours("sunrise-sunset", wed1330, istanbulTz))
        assertEquals(OpeningHoursState.UNKNOWN, GeoMath.evaluateOsmOpeningHours("Mo-Fr 09:00+", wed1330, istanbulTz))
    }

    // --- F21: Voice Maneuver Announcement Gate ---

    @Test
    fun f21_maneuverAnnouncementGatePreventsDuplicatesAndResetsAcrossRoutes() {
        val gate = ManeuverAnnouncementGate()

        assertNull(gate.evaluateStage("r1", 1, 900.0))
        assertEquals(1, gate.evaluateStage("r1", 1, 600.0))
        assertNull("Same stage must not replay", gate.evaluateStage("r1", 1, 580.0))
        assertEquals(2, gate.evaluateStage("r1", 1, 200.0))
        assertEquals(3, gate.evaluateStage("r1", 1, 50.0))
        assertNull("Passed maneuver index must not replay", gate.evaluateStage("r1", 0, 50.0))

        // New route ID resets gate cleanly
        assertEquals(2, gate.evaluateStage("r2", 0, 200.0))
    }

    // --- F22: Mandatory SHA-256 & Indeterminate Progress Validation ---

    @Test
    fun f22_updateValidatorEnforcesHttpsMandatorySha256SdkAndIndeterminateProgress() {
        val validSha = "8092f94c84a9da7509d06f723c3f54868cb82050d0fc3baa34142824d9059397"
        val goodInfo = AppUpdateInfo(
            versionCode = 30300, versionName = "3.3.0",
            apkUrl = "https://github.com/DesignEmin/odaq-maps/releases/download/v3.3.0/ODAQ-Maps-v3.3.0-release.apk",
            sha256 = validSha, releaseNotesTr = "Notlar", releaseNotesEn = "Notes",
            releaseDate = "2026-12-15", minAndroidSdk = 26
        )

        assertNull(UpdateManifestValidator.validateForDownload(goodInfo, deviceSdkInt = 35))
        assertEquals(
            UpdateErrorCode.INSECURE_URL,
            UpdateManifestValidator.validateForDownload(goodInfo.copy(apkUrl = "http://example.com/a.apk"), 35)
        )
        assertEquals(
            UpdateErrorCode.MISSING_OR_INVALID_SHA256,
            UpdateManifestValidator.validateForDownload(goodInfo.copy(sha256 = ""), 35)
        )
        assertEquals(
            UpdateErrorCode.MISSING_OR_INVALID_SHA256,
            UpdateManifestValidator.validateForDownload(goodInfo.copy(sha256 = "not-hex-digest"), 35)
        )
        assertEquals(
            UpdateErrorCode.SDK_INCOMPATIBLE,
            UpdateManifestValidator.validateForDownload(goodInfo.copy(minAndroidSdk = 36), 35)
        )

        // Unknown Content-Length (-1) -> null percent (never fake 100%!)
        val indeterminate = UpdateManifestValidator.computeProgress(bytesRead = 2_000_000L, contentLength = -1L)
        assertNull(indeterminate.percent)
        assertEquals(2_000_000L, indeterminate.bytesRead)

        val known = UpdateManifestValidator.computeProgress(bytesRead = 25_000_000L, contentLength = 50_000_000L)
        assertEquals(50, known.percent)

        // Localized TR/EN error messages
        assertTrue(UpdateManifestValidator.localizeError(UpdateErrorCode.SHA256_MISMATCH, "", AppLanguage.TURKISH).contains("SHA-256"))
        assertTrue(UpdateManifestValidator.localizeError(UpdateErrorCode.SHA256_MISMATCH, "", AppLanguage.ENGLISH).contains("SHA-256"))
        assertNotEquals(OdaqStrings.of(AppLanguage.TURKISH).clearAllData, OdaqStrings.of(AppLanguage.ENGLISH).clearAllData)
    }

    @Test
    fun smoothNavZoomAndProviderAntiPingPongPreventJitterAndZoomJumps() {
        // 1. Speed fluctuating around 55 km/h & 90 km/h + null speed must NEVER produce abrupt zoom jumps
        var zoom = NavigationProgressEngine.computeSmoothNavZoom(54f, null)
        val speeds = listOf<Float?>(56f, 54f, 57f, null, 89f, 92f, 88f, null, 110f, 30f)
        for (sp in speeds) {
            val next = NavigationProgressEngine.computeSmoothNavZoom(sp, zoom)
            assertTrue(
                "Zoom delta too abrupt ($zoom -> $next for speed=$sp)",
                kotlin.math.abs(next - zoom) <= 0.091
            )
            if (sp == null) {
                assertEquals("Null speed must hold previous zoom instead of snapping", zoom, next, 1e-6)
            }
            zoom = next
        }

        // 2. Fresh GPS fix must NOT be overwritten by a slightly newer lower-ranked Fused fix (< 3.5s)
        val t0 = 500_000_000_000L
        val freshGps = GpsFix(39.920, 32.854, 40f, 90f, 6f, 1000L, t0, "gps", isCached = false)
        val fused200msLater = GpsFix(39.9201, 32.8541, 39f, 89f, 7f, 1200L, t0 + 200_000_000L, "fused", isCached = false)
        assertFalse(
            "Lower-rank fused fix 200ms later must not ping-pong over fresh GPS",
            LocationQualityEvaluator.isBetterFix(fused200msLater, freshGps)
        )

        // 3. Once GPS is quiet for > 3.5s, Fused fallback MUST take over cleanly
        val fusedAfterGap = GpsFix(39.921, 32.855, 40f, 90f, 12f, 5000L, t0 + 4_000_000_000L, "fused", isCached = false)
        assertTrue(
            "Fused fallback should take over if GPS goes silent for 4s",
            LocationQualityEvaluator.isBetterFix(fusedAfterGap, freshGps)
        )
    }

    @Test
    fun googleMapsRoadLockJunctionZoomAndTurnBannerFormatting() {
        val route = sampleStraightRoute(1000.0, 60.0) // Eastbound (~90°)

        // 1. Stationary at red light on-route: locks cleanly to route tangent (~90°), ignoring noisy metal-car compass (240°)
        val redLightFix = GpsFix(39.92004, 32.8520, speedKmh = 0f, bearing = null, accuracyMeters = 8f, timestampMs = 1L, elapsedRealtimeNanos = 1L, provider = "gps")
        val snappedOnRoad = GeoPoint(39.9200, 32.8520)
        val lockedPose = NavigationProgressEngine.resolveDrivingDisplayPose(
            fix = redLightFix,
            locationState = LocationState.RELIABLE,
            routeGeometry = route.geometry,
            snappedPoint = snappedOnRoad,
            snappedShapeIndex = 0,
            distanceFromRouteMeters = 4.5,
            compassAzimuthDeg = 240f
        )
        assertTrue(lockedPose.isRoadLocked)
        assertEquals(snappedOnRoad.lat, lockedPose.point.lat, 1e-6)
        assertTrue("Stationary on-route must hold eastbound ~90° tangent, got ${lockedPose.headingDeg}", kotlin.math.abs(HeadingResolver.shortestAngleDelta(90f, lockedPose.headingDeg!!)) < 5f)

        // 2. Off-route (> 25m): MUST NOT falsely snap to road (F05 honesty preserved!)
        val offRouteFix = GpsFix(39.9206, 32.8520, speedKmh = 45f, bearing = 0f, accuracyMeters = 8f, timestampMs = 2L, elapsedRealtimeNanos = 2L, provider = "gps")
        val offPose = NavigationProgressEngine.resolveDrivingDisplayPose(
            fix = offRouteFix,
            locationState = LocationState.RELIABLE,
            routeGeometry = route.geometry,
            snappedPoint = snappedOnRoad,
            snappedShapeIndex = 0,
            distanceFromRouteMeters = 65.0,
            compassAzimuthDeg = 0f
        )
        assertFalse(offPose.isRoadLocked)
        assertEquals(offRouteFix.lat, offPose.point.lat, 1e-6)

        // 3. Dynamic junction zoom boosts zoom smoothly when approaching a turn (50m away vs 800m away)
        val cruiseZoom = NavigationProgressEngine.computeSmoothNavZoom(60f, null, distanceToNextManeuverMeters = 800.0)
        val junctionZoom = NavigationProgressEngine.computeSmoothNavZoom(60f, null, distanceToNextManeuverMeters = 50.0)
        assertTrue("Junction zoom ($junctionZoom) should be closer than cruise zoom ($cruiseZoom)", junctionZoom > cruiseZoom + 0.25)

        // 4. Clean turn banner extracts highway shield (D750) and crisp road title from messy Valhalla string
        val messyManeuver = RouteManeuver(
            index = 1, type = 10,
            instruction = "D750/Fatih Sultan Mehmet Bulvarı yönüne sağa dönün.D750 üzerinde devam edin.",
            verbalPreInstruction = "Sağa dönün",
            streetName = "D750 / Fatih Sultan Mehmet Bulvarı",
            lengthMeters = 1200.0, timeSeconds = 90.0,
            beginShapeIndex = 1, endShapeIndex = 4, lat = 39.92, lon = 32.85
        )
        val clean = NavigationProgressEngine.formatCleanTurnDisplay(messyManeuver, "Ana Bulvar")
        assertEquals("D750", clean.roadShield)
        assertEquals("Fatih Sultan Mehmet Bulvarı", clean.primaryTitle)
    }

    @Test
    fun transitousGtfsBusAndMetroItineraryParsingWithPrecision7Polyline() {
        val sampleTransitous = """
            {
              "itineraries": [
                {
                  "duration": 3060,
                  "transfers": 1,
                  "legs": [
                    {
                      "mode": "WALK",
                      "duration": 240,
                      "distance": 216.0,
                      "from": { "name": "START", "lat": 40.0410, "lon": 32.6355, "departure": "2026-12-17T03:09:00Z" },
                      "to": { "name": "YURT SK.", "lat": 40.041954, "lon": 32.637352, "arrival": "2026-12-17T03:13:00Z" },
                      "legGeometry": { "points": "gmbvzVshanmR}_Bw{@}qC{|Ag}@wd@", "precision": 7 }
                    },
                    {
                      "mode": "BUS",
                      "routeShortName": "502",
                      "headsign": "KAHRAMANKAZAN-SIHHİYE",
                      "duration": 960,
                      "from": { "name": "YURT SK.", "lat": 40.041954, "lon": 32.637352, "departure": "2026-12-17T03:13:00Z" },
                      "to": { "name": "HAVA ULAŞTIRMA", "lat": 39.95609, "lon": 32.69222, "arrival": "2026-12-17T03:29:00Z" },
                      "intermediateStops": [{}, {}, {}],
                      "legGeometry": { "points": "", "precision": 7 }
                    },
                    {
                      "mode": "SUBWAY",
                      "routeShortName": "M1-D",
                      "headsign": "OSB TÖREKENT",
                      "duration": 720,
                      "from": { "name": "İSTANBUL YOLU", "lat": 39.9600, "lon": 32.6700, "departure": "2026-12-17T03:35:00Z" },
                      "to": { "name": "ERYAMAN 1-2 METRO", "lat": 39.9690, "lon": 32.6330, "arrival": "2026-12-17T03:47:00Z" },
                      "intermediateStops": [{}],
                      "legGeometry": { "points": "", "precision": 7 }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val routes = RoutingRepository.parseTransitousResponse(
            raw = sampleTransitous,
            language = AppLanguage.TURKISH,
            zoneId = java.time.ZoneId.of("Europe/Istanbul")
        )
        assertEquals(1, routes.size)
        val r = routes.first()
        assertEquals("Transitous GTFS", r.source)
        assertEquals(1, r.transfers)
        assertEquals(3, r.transitLegs.size)
        assertEquals("502", r.transitLegs[1].lineName)
        assertEquals(4, r.transitLegs[1].stopCount) // 3 intermediate + 1 alighting
        assertEquals("06:13", r.transitLegs[1].departureTimeLabel) // UTC+3 Istanbul
        assertEquals("M1-D", r.transitLegs[2].lineName)
        assertTrue(r.summary.contains("502 › M1-D"))
        assertTrue(r.summary.contains("1 aktarma"))
        // Verify precision-7 polyline decoded into Ankara latitude ~40.04 (not 400.4!)
        assertTrue(r.geometry.first().lat in 40.0..40.1)
        assertTrue(r.geometry.first().lon in 32.6..32.7)
    }

    // --- Helper ---

    private fun sampleStraightRoute(distanceMeters: Double, durationSeconds: Double): NavigationRoute {
        val steps = 5
        val degPerMeterLon = 1.0 / (111_320.0 * kotlin.math.cos(Math.toRadians(39.92)))
        val geom = (0..steps).map { i ->
            GeoPoint(39.92, 32.85 + (distanceMeters * i / steps) * degPerMeterLon)
        }
        val m0 = RouteManeuver(
            index = 0, type = 1, instruction = "Düz ilerleyin", verbalPreInstruction = "Düz ilerleyin",
            streetName = "Ana Bulvar", lengthMeters = distanceMeters, timeSeconds = durationSeconds,
            beginShapeIndex = 0, endShapeIndex = steps, lat = geom.first().lat, lon = geom.first().lon
        )
        val m1 = RouteManeuver(
            index = 1, type = 4, instruction = "Hedef", verbalPreInstruction = "Hedef",
            streetName = "", lengthMeters = 0.0, timeSeconds = 0.0,
            beginShapeIndex = steps, endShapeIndex = steps, lat = geom.last().lat, lon = geom.last().lon
        )
        return NavigationRoute(
            id = "route_${distanceMeters.toInt()}",
            summary = "Ana Bulvar",
            distanceMeters = distanceMeters,
            durationSeconds = durationSeconds,
            geometry = geom,
            maneuvers = listOf(m0, m1),
            source = "Valhalla"
        )
    }
}
