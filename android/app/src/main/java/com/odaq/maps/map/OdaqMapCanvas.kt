package com.odaq.maps.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.odaq.maps.data.model.GeoPoint
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.TrafficIncident
import com.odaq.maps.data.model.TrafficSeverity
import com.odaq.maps.navigation.GpsFix
import com.odaq.maps.navigation.HeadingResolver
import com.odaq.maps.ui.CameraBoundsCommand
import com.odaq.maps.ui.CameraCommand
import com.odaq.maps.util.GeoMath
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.exp
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val SRC_ALT_ROUTES = "odaq-alt-routes-src"
private const val SRC_PASSED_ROUTE = "odaq-passed-route-src"
private const val SRC_ACTIVE_ROUTE = "odaq-active-route-src"
private const val SRC_TRAFFIC_SEGS = "odaq-traffic-segs-src"
private const val SRC_INCIDENTS = "odaq-incidents-src"
private const val SRC_SEARCH_PINS = "odaq-search-pins-src"
private const val SRC_DEST_PIN = "odaq-dest-pin-src"
private const val SRC_USER_PUCK = "odaq-user-puck-src"
private const val SRC_TOMTOM_TRAFFIC = "odaq-tomtom-traffic-src"

private const val LYR_TOMTOM_TRAFFIC = "odaq-tomtom-traffic-lyr"
private const val LYR_ALT_ROUTES = "odaq-alt-routes-lyr"
private const val LYR_PASSED_ROUTE = "odaq-passed-route-lyr"
private const val LYR_ROUTE_CASING = "odaq-route-casing-lyr"
private const val LYR_ROUTE_MAIN = "odaq-route-main-lyr"
private const val LYR_TRAFFIC_MOD = "odaq-traffic-mod-lyr"
private const val LYR_TRAFFIC_HEAVY = "odaq-traffic-heavy-lyr"
private const val LYR_INCIDENTS = "odaq-incidents-lyr"
private const val LYR_SEARCH_PINS = "odaq-search-pins-lyr"
private const val LYR_DEST_PIN = "odaq-dest-pin-lyr"
private const val LYR_USER_PUCK = "odaq-user-puck-lyr"

private const val IMG_USER_PUCK_DIR = "odaq-user-puck-dir-img"
private const val IMG_USER_PUCK_DOT = "odaq-user-puck-dot-img"
private const val IMG_USER_PUCK_UNCERTAIN = "odaq-user-puck-uncertain-img"
private const val IMG_NAV_CHEVRON = "odaq-nav-chevron-img"
private const val IMG_DEST_PIN = "odaq-dest-pin-img"
private const val IMG_SEARCH_PIN = "odaq-search-pin-img"

@Composable
fun OdaqMapCanvas(
    isDark: Boolean,
    isAmoled: Boolean = false,
    isNavigating: Boolean = false,
    mapLayer: MapLayerType,
    routes: List<NavigationRoute>,
    selectedRouteIndex: Int,
    selectedPlace: PlaceResult?,
    searchPins: List<PlaceResult> = emptyList(),
    gpsFix: GpsFix?,
    displayPuckPoint: GeoPoint? = null,
    passedRouteShapeIndex: Int = 0,
    userHeadingDeg: Float? = null,
    isLocationReliable: Boolean = true,
    showTrafficOverlay: Boolean = true,
    batterySaverEnabled: Boolean = false,
    incidents: List<TrafficIncident>,
    trafficTileUrl: String?,
    cameraCommand: CameraCommand?,
    cameraBounds: CameraBoundsCommand? = null,
    topPaddingPx: Int = 0,
    bottomPaddingPx: Int = 0,
    leftPaddingPx: Int = 0,
    onMapLongPress: (Double, Double) -> Unit,
    onSearchPinClick: (PlaceResult) -> Unit = {},
    onMapPoiTap: (String?, Double, Double) -> Unit = { _, _, _ -> },
    onEmptyMapTap: () -> Unit = {},
    onViewportChanged: (GeoPoint, Double, Double, Double, Double) -> Unit,
    onUserDraggedMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentSearchPins by rememberUpdatedState(searchPins)
    val currentOnSearchPinClick by rememberUpdatedState(onSearchPinClick)
    val currentOnMapPoiTap by rememberUpdatedState(onMapPoiTap)
    val currentOnEmptyMapTap by rememberUpdatedState(onEmptyMapTap)
    val currentOnMapLongPress by rememberUpdatedState(onMapLongPress)
    val currentOnViewportChanged by rememberUpdatedState(onViewportChanged)
    val currentOnUserDraggedMap by rememberUpdatedState(onUserDraggedMap)

    val currentIsNavigating by rememberUpdatedState(isNavigating)
    val currentIsLocationReliable by rememberUpdatedState(isLocationReliable)
    val currentBatterySaver by rememberUpdatedState(batterySaverEnabled)
    val currentCameraCommand by rememberUpdatedState(cameraCommand)
    val currentTopPaddingPx by rememberUpdatedState(topPaddingPx)
    val currentBottomPaddingPx by rememberUpdatedState(bottomPaddingPx)
    val currentLeftPaddingPx by rememberUpdatedState(leftPaddingPx)

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReadyNonce by remember { mutableStateOf(0) }
    val appliedStyleKey = remember { mutableStateOf("") }
    val motion = remember { NavMotionState() }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // F16: Apply real GPU/FPS cap when Battery Saver is enabled
    LaunchedEffect(mapView, batterySaverEnabled) {
        runCatching {
            mapView.setMaximumFps(if (batterySaverEnabled) 30 else 120)
        }
    }

    // Apply ODAQ Map Style whenever dark/AMOLED/light or 3D/2D/Satellite changes
    LaunchedEffect(mapInstance, isDark, isAmoled, mapLayer) {
        val map = mapInstance ?: return@LaunchedEffect
        val key = "${isDark}_${isAmoled}_${mapLayer.name}"
        if (appliedStyleKey.value == key) return@LaunchedEffect
        appliedStyleKey.value = key

        val styleJson = OdaqMapStyleBuilder.buildStyleJson(isDark, mapLayer, isAmoled)
        map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
            setupOdaqOverlays(style, isDark)
            motion.lastPuckImage = ""
            motion.forceRedrawPuck = true
            styleReadyNonce++
        }
    }

    // Effect 1: Traffic flow raster tiles (ONLY when traffic visibility or URL changes)
    LaunchedEffect(mapInstance, styleReadyNonce, showTrafficOverlay, trafficTileUrl) {
        val map = mapInstance ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        if (!style.isFullyLoaded) return@LaunchedEffect
        updateTrafficTileOverlay(style, if (showTrafficOverlay) trafficTileUrl else null)
    }

    // Effect 2: Routes, passed-route trimming, congestion segments & incidents
    LaunchedEffect(
        mapInstance,
        styleReadyNonce,
        routes,
        selectedRouteIndex,
        showTrafficOverlay,
        incidents,
        isNavigating,
        passedRouteShapeIndex
    ) {
        val map = mapInstance ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        if (!style.isFullyLoaded) return@LaunchedEffect

        val altFeatures = routes.mapIndexedNotNull { idx, route ->
            if (idx == selectedRouteIndex || route.geometry.size < 2) null
            else Feature.fromGeometry(
                LineString.fromLngLats(route.geometry.map { Point.fromLngLat(it.lon, it.lat) })
            )
        }
        style.getSourceAs<GeoJsonSource>(SRC_ALT_ROUTES)
            ?.setGeoJson(FeatureCollection.fromFeatures(altFeatures))

        val activeRoute = routes.getOrNull(selectedRouteIndex)
        val passedFeatures = ArrayList<Feature>()
        val activeFeatures = ArrayList<Feature>()
        if (activeRoute != null && activeRoute.geometry.size >= 2) {
            val geom = activeRoute.geometry
            val splitIdx = if (isNavigating) passedRouteShapeIndex.coerceIn(0, geom.lastIndex - 1) else 0
            if (isNavigating && splitIdx > 0) {
                val passedPts = geom.subList(0, splitIdx + 1).map { Point.fromLngLat(it.lon, it.lat) }
                if (passedPts.size >= 2) {
                    passedFeatures.add(Feature.fromGeometry(LineString.fromLngLats(passedPts)))
                }
                val remainingPts = geom.subList(splitIdx, geom.size).map { Point.fromLngLat(it.lon, it.lat) }
                if (remainingPts.size >= 2) {
                    activeFeatures.add(Feature.fromGeometry(LineString.fromLngLats(remainingPts)))
                }
            } else {
                activeFeatures.add(
                    Feature.fromGeometry(LineString.fromLngLats(geom.map { Point.fromLngLat(it.lon, it.lat) }))
                )
            }
        }
        style.getSourceAs<GeoJsonSource>(SRC_PASSED_ROUTE)
            ?.setGeoJson(FeatureCollection.fromFeatures(passedFeatures))
        style.getSourceAs<GeoJsonSource>(SRC_ACTIVE_ROUTE)
            ?.setGeoJson(FeatureCollection.fromFeatures(activeFeatures))

        val trafficSegFeatures = ArrayList<Feature>()
        if (showTrafficOverlay && activeRoute != null) {
            val minSegIdx = if (isNavigating) passedRouteShapeIndex.coerceIn(0, activeRoute.geometry.lastIndex) else 0
            for (seg in activeRoute.trafficSegments) {
                if (seg.severity == TrafficSeverity.MODERATE || seg.severity == TrafficSeverity.HEAVY || seg.severity == TrafficSeverity.CLOSED) {
                    val start = seg.startIndex.coerceIn(minSegIdx, activeRoute.geometry.lastIndex)
                    val end = seg.endIndex.coerceIn(start, activeRoute.geometry.lastIndex)
                    if (end > start) {
                        val pts = activeRoute.geometry.subList(start, end + 1)
                            .map { Point.fromLngLat(it.lon, it.lat) }
                        val feat = Feature.fromGeometry(LineString.fromLngLats(pts))
                        feat.addStringProperty("severity", seg.severity.name)
                        trafficSegFeatures.add(feat)
                    }
                }
            }
        }
        style.getSourceAs<GeoJsonSource>(SRC_TRAFFIC_SEGS)
            ?.setGeoJson(FeatureCollection.fromFeatures(trafficSegFeatures))

        val incFeatures = if (showTrafficOverlay) {
            incidents.map { inc ->
                Feature.fromGeometry(Point.fromLngLat(inc.lon, inc.lat)).apply {
                    addStringProperty("severity", inc.severity.name)
                    addStringProperty("title", inc.title)
                }
            }
        } else emptyList()
        style.getSourceAs<GeoJsonSource>(SRC_INCIDENTS)
            ?.setGeoJson(FeatureCollection.fromFeatures(incFeatures))
    }

    // Effect 3: Search pins & destination pin (ONLY when pins or selection change)
    LaunchedEffect(mapInstance, styleReadyNonce, selectedPlace, searchPins) {
        val map = mapInstance ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        if (!style.isFullyLoaded) return@LaunchedEffect

        val searchPinFeatures = searchPins
            .filter { selectedPlace == null || it.id != selectedPlace.id }
            .take(25)
            .map { p ->
                Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                    addStringProperty("place_id", p.id)
                    addStringProperty("name", p.name)
                }
            }
        style.getSourceAs<GeoJsonSource>(SRC_SEARCH_PINS)
            ?.setGeoJson(FeatureCollection.fromFeatures(searchPinFeatures))

        val pinFeatures = if (selectedPlace != null) {
            listOf(Feature.fromGeometry(Point.fromLngLat(selectedPlace.lon, selectedPlace.lat)))
        } else emptyList()
        style.getSourceAs<GeoJsonSource>(SRC_DEST_PIN)
            ?.setGeoJson(FeatureCollection.fromFeatures(pinFeatures))
    }

    // Feed road-locked display point (during nav) or raw GPS into the continuous glide interpolator
    val targetPuckPoint = displayPuckPoint ?: gpsFix?.let { GeoPoint(it.lat, it.lon) }
    LaunchedEffect(targetPuckPoint) {
        val pt = targetPuckPoint
        if (pt == null) {
            motion.initialized = false
            motion.forceRedrawPuck = true
            return@LaunchedEffect
        }
        val now = System.nanoTime()
        if (!motion.initialized) {
            motion.fromLat = pt.lat
            motion.fromLon = pt.lon
            motion.toLat = pt.lat
            motion.toLon = pt.lon
            motion.renderedLat = pt.lat
            motion.renderedLon = pt.lon
            motion.glideStartNanos = now
            motion.glideDurationNanos = 1_000_000_000L
            motion.lastFixReceivedNanos = now
            motion.initialized = true
            motion.forceRedrawPuck = true
        } else {
            val jumpMeters = GeoMath.distanceMeters(motion.renderedLat, motion.renderedLon, pt.lat, pt.lon)
            if (jumpMeters > 250.0) {
                motion.fromLat = pt.lat
                motion.fromLon = pt.lon
                motion.toLat = pt.lat
                motion.toLon = pt.lon
                motion.renderedLat = pt.lat
                motion.renderedLon = pt.lon
                motion.glideStartNanos = now
                motion.glideDurationNanos = 1_000_000_000L
                motion.forceRedrawPuck = true
            } else if (jumpMeters >= 0.15) {
                val measuredInterval = now - motion.lastFixReceivedNanos
                val durationNanos = if (measuredInterval in 250_000_000L..2_500_000_000L) {
                    (measuredInterval * 1.08).toLong().coerceIn(520_000_000L, 1_400_000_000L)
                } else {
                    1_000_000_000L
                }
                motion.fromLat = motion.renderedLat
                motion.fromLon = motion.renderedLon
                motion.toLat = pt.lat
                motion.toLon = pt.lon
                motion.glideStartNanos = now
                motion.glideDurationNanos = durationNanos
            }
            motion.lastFixReceivedNanos = now
        }
    }

    // Feed heading updates directly into motion state without rebuilding map layers
    LaunchedEffect(userHeadingDeg) {
        motion.targetHeadingDeg = userHeadingDeg
    }

    // Helper computing Google Maps lower-third (~74% down open viewport) driver anchor padding
    fun computeNavAnchorTopPad(density: Float): Double {
        if (!currentIsNavigating) return currentTopPaddingPx.toDouble()
        val viewH = mapView.height.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels
        val topCard = currentTopPaddingPx.coerceAtLeast((110 * density).toInt())
        val bottomCard = currentBottomPaddingPx.coerceAtLeast((90 * density).toInt())
        val usableH = (viewH - topCard - bottomCard).coerceAtLeast((180 * density).toInt())
        // MapLibre centers target at (viewH + padTop - padBottom)/2 -> topCard + 0.48*usableH puts arrow at ~74% down!
        return (topCard + usableH * 0.48).coerceAtMost(viewH - bottomCard - 64.0 * density)
    }

    // One-shot camera commands (Recenter, Place Tap, 2D/3D, Start Nav) — strictly nonce-guarded!
    LaunchedEffect(mapInstance, cameraCommand?.nonce) {
        val map = mapInstance ?: return@LaunchedEffect
        val cmd = cameraCommand ?: return@LaunchedEffect
        if (cmd.nonce == motion.lastAppliedCameraNonce) return@LaunchedEffect
        motion.lastAppliedCameraNonce = cmd.nonce
        motion.userGesturePausedFollow = false

        val density = context.resources.displayMetrics.density
        // Only apply lower-third nav padding while actively navigating; reset to 0 on Explore/PlaceDetail so stale nav padding NEVER leaks!
        val targetPadTop = if (currentIsNavigating) computeNavAnchorTopPad(density) else 0.0
        val targetPadBottom = if (currentIsNavigating) currentBottomPaddingPx.toDouble() else 0.0
        val targetPadLeft = if (currentIsNavigating) currentLeftPaddingPx.toDouble() else 0.0

        if (!cmd.isContinuousFollow) {
            val position = CameraPosition.Builder()
                .target(LatLng(cmd.lat, cmd.lon))
                .zoom(cmd.zoom)
                .tilt(cmd.tilt)
                .bearing(cmd.bearing)
                .padding(targetPadLeft, targetPadTop, 0.0, targetPadBottom)
                .build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(position), 520)
            motion.renderedZoom = cmd.zoom
            motion.renderedTilt = cmd.tilt
            motion.renderedBearing = cmd.bearing
            motion.renderedPadLeft = targetPadLeft
            motion.renderedPadTop = targetPadTop
            motion.renderedPadBottom = targetPadBottom
            motion.followInitialized = true
            motion.forceRedrawCamera = true
            motion.oneShotAnimatingUntilNanos = System.nanoTime() + 540_000_000L
        }
    }

    // One-shot camera bounds fit (Route Preview / Overview / Search Pins) — ALWAYS clears stale nav padding/tilt/bearing!
    LaunchedEffect(mapInstance, cameraBounds?.nonce) {
        val map = mapInstance ?: return@LaunchedEffect
        val cmd = cameraBounds ?: return@LaunchedEffect
        if (cmd.nonce == motion.lastAppliedBoundsNonce) return@LaunchedEffect
        motion.lastAppliedBoundsNonce = cmd.nonce
        if (cmd.points.size < 2) return@LaunchedEffect
        motion.userGesturePausedFollow = true

        // Allow one layout pass if top/bottom preview cards haven't reported measured height yet
        if (currentTopPaddingPx == 0 || currentBottomPaddingPx == 0) {
            kotlinx.coroutines.delay(60L)
        }
        runCatching {
            val builder = LatLngBounds.Builder()
            cmd.points.forEach { builder.include(LatLng(it.lat, it.lon)) }
            val bounds = builder.build()
            val density = context.resources.displayMetrics.density
            val viewW = mapView.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
            val viewH = mapView.height.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels

            val padSide = (40 * density).toInt().coerceAtMost((viewW * 0.14f).toInt())
            val padLeft = (currentLeftPaddingPx + padSide).coerceAtMost((viewW * 0.48f).toInt())
            val rawTop = (currentTopPaddingPx.takeIf { it > 0 } ?: (175 * density).toInt()) + (22 * density).toInt()
            val rawBottom = (currentBottomPaddingPx.takeIf { it > 0 } ?: (215 * density).toInt()) + (22 * density).toInt()
            // Cap vertical padding to at most 68% of viewport so MapLibre NEVER shifts bounds off-screen!
            val maxTotalV = (viewH * 0.68f).toInt()
            val scaleV = if (rawTop + rawBottom > maxTotalV && rawTop + rawBottom > 0) {
                maxTotalV.toFloat() / (rawTop + rawBottom).toFloat()
            } else 1f
            val safeTop = (rawTop * scaleV).toInt()
            val safeBottom = (rawBottom * scaleV).toInt()

            // Clear any lingering native padding from Active Navigation BEFORE fitting bounds!
            map.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder(map.cameraPosition)
                        .padding(0.0, 0.0, 0.0, 0.0)
                        .build()
                )
            )
            val fitted = map.getCameraForLatLngBounds(
                bounds,
                intArrayOf(padLeft, safeTop, padSide, safeBottom),
                0.0,
                0.0
            )
            if (fitted != null) {
                val cleanPos = CameraPosition.Builder(fitted)
                    .bearing(0.0)
                    .tilt(0.0)
                    .padding(0.0, 0.0, 0.0, 0.0)
                    .build()
                map.animateCamera(CameraUpdateFactory.newCameraPosition(cleanPos), 600)
            } else {
                map.animateCamera(
                    CameraUpdateFactory.newLatLngBounds(bounds, padLeft, safeTop, padSide, safeBottom),
                    600
                )
            }
        }
    }

    // 60/120fps VSync Choreographer: glides puck smoothly AND frame-locks continuous nav camera (zero stutter!)
    LaunchedEffect(mapInstance, styleReadyNonce) {
        val map = mapInstance ?: return@LaunchedEffect
        val density = context.resources.displayMetrics.density
        var prevFrameNanos = 0L
        var lastStepNanos = 0L

        while (isActive) {
            withFrameNanos { frameNanos ->
                if (currentBatterySaver && frameNanos - lastStepNanos < 33_000_000L) {
                    return@withFrameNanos
                }
                lastStepNanos = frameNanos
                val dtSec = if (prevFrameNanos == 0L) 0.016 else {
                    ((frameNanos - prevFrameNanos) / 1_000_000_000.0).coerceIn(0.004, 0.05)
                }
                prevFrameNanos = frameNanos

                val style = map.style ?: return@withFrameNanos
                if (!style.isFullyLoaded) return@withFrameNanos

                if (!motion.initialized) {
                    if (motion.forceRedrawPuck) {
                        style.getSourceAs<GeoJsonSource>(SRC_USER_PUCK)
                            ?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
                        motion.forceRedrawPuck = false
                    }
                    return@withFrameNanos
                }

                // 1. Linear inter-fix glide (continuous velocity between fixes -> zero stop-start stutter!)
                val prevLat = motion.renderedLat
                val prevLon = motion.renderedLon
                val progress = ((frameNanos - motion.glideStartNanos).toDouble() /
                    motion.glideDurationNanos.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
                motion.renderedLat = motion.fromLat + (motion.toLat - motion.fromLat) * progress
                motion.renderedLon = motion.fromLon + (motion.toLon - motion.fromLon) * progress

                val posMoved = motion.forceRedrawPuck ||
                    abs(motion.renderedLat - prevLat) > 1e-7 ||
                    abs(motion.renderedLon - prevLon) > 1e-7

                if (posMoved) {
                    style.getSourceAs<GeoJsonSource>(SRC_USER_PUCK)?.setGeoJson(
                        FeatureCollection.fromFeatures(
                            listOf(Feature.fromGeometry(Point.fromLngLat(motion.renderedLon, motion.renderedLat)))
                        )
                    )
                    motion.forceRedrawPuck = false
                }

                // 2. Smooth puck icon & shortest-angle heading rotation
                val targetHeading = motion.targetHeadingDeg?.takeIf { it.isFinite() }
                val reliable = currentIsLocationReliable
                val hasHeading = targetHeading != null
                if (hasHeading) {
                    val cur = motion.renderedHeadingDeg
                    if (cur == null) {
                        motion.renderedHeadingDeg = targetHeading
                    } else {
                        val delta = HeadingResolver.shortestAngleDelta(cur, targetHeading!!)
                        val rotAlpha = (1.0 - exp(-10.0 * dtSec)).toFloat()
                        motion.renderedHeadingDeg = ((cur + delta * rotAlpha) % 360f + 360f) % 360f
                    }
                } else {
                    motion.renderedHeadingDeg = null
                }

                val puckImage = when {
                    !reliable -> IMG_USER_PUCK_UNCERTAIN
                    currentIsNavigating && hasHeading -> IMG_NAV_CHEVRON
                    hasHeading -> IMG_USER_PUCK_DIR
                    else -> IMG_USER_PUCK_DOT
                }
                val desiredRotate = if (hasHeading && reliable) (motion.renderedHeadingDeg ?: 0f) else 0f
                val imageChanged = puckImage != motion.lastPuckImage
                val rotChanged = abs(HeadingResolver.shortestAngleDelta(motion.lastAppliedPuckRotate, desiredRotate)) > 0.25f
                if (imageChanged || rotChanged) {
                    val layer = style.getLayerAs<SymbolLayer>(LYR_USER_PUCK)
                    if (imageChanged) {
                        layer?.setProperties(PropertyFactory.iconImage(puckImage))
                        motion.lastPuckImage = puckImage
                    }
                    if (imageChanged || rotChanged) {
                        layer?.setProperties(PropertyFactory.iconRotate(desiredRotate))
                        motion.lastAppliedPuckRotate = desiredRotate
                    }
                }

                // 3. Frame-locked continuous camera follow during active navigation (syncs puck + map 1:1!)
                val followCmd = currentCameraCommand
                if (currentIsNavigating &&
                    followCmd != null &&
                    followCmd.isContinuousFollow &&
                    !motion.userGesturePausedFollow &&
                    frameNanos >= motion.oneShotAnimatingUntilNanos
                ) {
                    val targetPadTop = computeNavAnchorTopPad(density)
                    val targetPadBottom = currentBottomPaddingPx.toDouble()
                    val targetPadLeft = currentLeftPaddingPx.toDouble()

                    if (!motion.followInitialized) {
                        motion.renderedZoom = followCmd.zoom
                        motion.renderedTilt = followCmd.tilt
                        motion.renderedBearing = followCmd.bearing
                        motion.renderedPadLeft = targetPadLeft
                        motion.renderedPadTop = targetPadTop
                        motion.renderedPadBottom = targetPadBottom
                        motion.followInitialized = true
                    } else {
                        val camAlpha = 1.0 - exp(-6.5 * dtSec)
                        val padAlpha = 1.0 - exp(-8.0 * dtSec)
                        motion.renderedZoom += (followCmd.zoom - motion.renderedZoom) * camAlpha
                        motion.renderedTilt += (followCmd.tilt - motion.renderedTilt) * camAlpha
                        val bearDelta = HeadingResolver.shortestAngleDelta(
                            motion.renderedBearing.toFloat(),
                            followCmd.bearing.toFloat()
                        ).toDouble()
                        motion.renderedBearing = ((motion.renderedBearing + bearDelta * camAlpha) % 360.0 + 360.0) % 360.0
                        motion.renderedPadLeft += (targetPadLeft - motion.renderedPadLeft) * padAlpha
                        motion.renderedPadTop += (targetPadTop - motion.renderedPadTop) * padAlpha
                        motion.renderedPadBottom += (targetPadBottom - motion.renderedPadBottom) * padAlpha
                    }

                    val camChanged = motion.forceRedrawCamera ||
                        abs(motion.renderedLat - motion.lastCamLat) > 1e-7 ||
                        abs(motion.renderedLon - motion.lastCamLon) > 1e-7 ||
                        abs(motion.renderedZoom - motion.lastCamZoom) > 1e-3 ||
                        abs(motion.renderedTilt - motion.lastCamTilt) > 0.05 ||
                        abs(HeadingResolver.shortestAngleDelta(motion.lastCamBearing.toFloat(), motion.renderedBearing.toFloat())) > 0.05f ||
                        abs(motion.renderedPadTop - motion.lastCamPadTop) > 0.5 ||
                        abs(motion.renderedPadBottom - motion.lastCamPadBottom) > 0.5 ||
                        abs(motion.renderedPadLeft - motion.lastCamPadLeft) > 0.5

                    if (camChanged) {
                        val camPos = CameraPosition.Builder()
                            .target(LatLng(motion.renderedLat, motion.renderedLon))
                            .zoom(motion.renderedZoom)
                            .tilt(motion.renderedTilt)
                            .bearing(motion.renderedBearing)
                            .padding(motion.renderedPadLeft, motion.renderedPadTop, 0.0, motion.renderedPadBottom)
                            .build()
                        map.moveCamera(CameraUpdateFactory.newCameraPosition(camPos))
                        motion.lastCamLat = motion.renderedLat
                        motion.lastCamLon = motion.renderedLon
                        motion.lastCamZoom = motion.renderedZoom
                        motion.lastCamTilt = motion.renderedTilt
                        motion.lastCamBearing = motion.renderedBearing
                        motion.lastCamPadLeft = motion.renderedPadLeft
                        motion.lastCamPadTop = motion.renderedPadTop
                        motion.lastCamPadBottom = motion.renderedPadBottom
                        motion.forceRedrawCamera = false
                    }
                }
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            mapView.getMapAsync { map ->
                mapInstance = map
                map.uiSettings.apply {
                    isCompassEnabled = false
                    isLogoEnabled = false
                    isAttributionEnabled = true
                    attributionGravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
                    setAttributionMargins(22, 0, 0, 210)
                    isTiltGesturesEnabled = true
                    isRotateGesturesEnabled = true
                    isQuickZoomGesturesEnabled = true
                }
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(39.92077, 32.85411))
                    .zoom(12.2)
                    .tilt(0.0)
                    .build()

                map.addOnMapClickListener { latLng ->
                    val screenPt = map.projection.toScreenLocation(latLng)
                    val pinHits = map.queryRenderedFeatures(screenPt, LYR_SEARCH_PINS)
                    val firstPin = pinHits.firstOrNull()
                    if (firstPin != null && firstPin.hasProperty("place_id")) {
                        val pid = firstPin.getStringProperty("place_id")
                        val match = currentSearchPins.firstOrNull { it.id == pid }
                        if (match != null) {
                            currentOnSearchPinClick(match)
                            return@addOnMapClickListener true
                        }
                    }

                    val incidentHits = map.queryRenderedFeatures(screenPt, LYR_INCIDENTS)
                    val firstInc = incidentHits.firstOrNull()
                    if (firstInc != null) {
                        val title = firstInc.getStringProperty("title")
                        currentOnMapPoiTap(title, latLng.latitude, latLng.longitude)
                        return@addOnMapClickListener true
                    }

                    val poiHits = map.queryRenderedFeatures(screenPt, "poi-labels")
                    val firstPoi = poiHits.firstOrNull()
                    if (firstPoi != null) {
                        val poiName = firstPoi.getStringProperty("name:tr")
                            ?: firstPoi.getStringProperty("name")
                        currentOnMapPoiTap(poiName, latLng.latitude, latLng.longitude)
                        return@addOnMapClickListener true
                    }

                    currentOnEmptyMapTap()
                    false
                }

                map.addOnMapLongClickListener { latLng ->
                    currentOnMapLongPress(latLng.latitude, latLng.longitude)
                    true
                }
                map.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                        motion.userGesturePausedFollow = true
                        currentOnUserDraggedMap()
                    }
                }
                map.addOnCameraIdleListener {
                    val target = map.cameraPosition.target ?: return@addOnCameraIdleListener
                    val bounds = map.projection.visibleRegion.latLngBounds
                    currentOnViewportChanged(
                        GeoPoint(target.latitude, target.longitude),
                        bounds.latitudeSouth,
                        bounds.longitudeWest,
                        bounds.latitudeNorth,
                        bounds.longitudeEast
                    )
                }
            }
            mapView
        }
    )
}

private class NavMotionState {
    var initialized = false
    var fromLat = 0.0
    var fromLon = 0.0
    var toLat = 0.0
    var toLon = 0.0
    var glideStartNanos = 0L
    var glideDurationNanos = 1_000_000_000L
    var lastFixReceivedNanos = 0L
    var renderedLat = 0.0
    var renderedLon = 0.0
    var renderedHeadingDeg: Float? = null
    var targetHeadingDeg: Float? = null
    var forceRedrawPuck = false
    var lastPuckImage = ""
    var lastAppliedPuckRotate = 0f

    var followInitialized = false
    var renderedZoom = 17.0
    var renderedTilt = 50.0
    var renderedBearing = 0.0
    var renderedPadLeft = 0.0
    var renderedPadTop = 0.0
    var renderedPadBottom = 0.0
    var userGesturePausedFollow = false
    var oneShotAnimatingUntilNanos = 0L
    var lastAppliedCameraNonce = -1L
    var lastAppliedBoundsNonce = -1L
    var forceRedrawCamera = true
    var lastCamLat = Double.NaN
    var lastCamLon = Double.NaN
    var lastCamZoom = Double.NaN
    var lastCamTilt = Double.NaN
    var lastCamBearing = 0.0
    var lastCamPadLeft = Double.NaN
    var lastCamPadTop = Double.NaN
    var lastCamPadBottom = Double.NaN
}

private fun setupOdaqOverlays(style: Style, isDark: Boolean) {
    style.addImage(IMG_USER_PUCK_DIR, createOdaqUserPuckBitmap(isDark, withDirectionArrow = true))
    style.addImage(IMG_USER_PUCK_DOT, createOdaqUserPuckBitmap(isDark, withDirectionArrow = false))
    style.addImage(IMG_USER_PUCK_UNCERTAIN, createUncertainLocationPuckBitmap())
    style.addImage(IMG_NAV_CHEVRON, createOdaqNavChevronBitmap())
    style.addImage(IMG_DEST_PIN, createDestinationPinBitmap())
    style.addImage(IMG_SEARCH_PIN, createSearchResultPinBitmap())

    style.addSource(GeoJsonSource(SRC_ALT_ROUTES))
    style.addSource(GeoJsonSource(SRC_PASSED_ROUTE))
    style.addSource(GeoJsonSource(SRC_ACTIVE_ROUTE))
    style.addSource(GeoJsonSource(SRC_TRAFFIC_SEGS))
    style.addSource(GeoJsonSource(SRC_INCIDENTS))
    style.addSource(GeoJsonSource(SRC_SEARCH_PINS))
    style.addSource(GeoJsonSource(SRC_DEST_PIN))
    style.addSource(GeoJsonSource(SRC_USER_PUCK))

    style.addLayer(
        LineLayer(LYR_ALT_ROUTES, SRC_ALT_ROUTES).withProperties(
            PropertyFactory.lineColor(if (isDark) "#465770" else "#8B9AB0"),
            PropertyFactory.lineWidth(
                Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 4.5f), Expression.stop(16, 7.5f))
            ),
            PropertyFactory.lineOpacity(0.76f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
    )

    // Google Maps passed-route muted gray line behind the navigation arrow
    style.addLayer(
        LineLayer(LYR_PASSED_ROUTE, SRC_PASSED_ROUTE).withProperties(
            PropertyFactory.lineColor(if (isDark) "#5E6D82" else "#94A3B8"),
            PropertyFactory.lineWidth(
                Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 4.8f), Expression.stop(16, 8.2f))
            ),
            PropertyFactory.lineOpacity(0.45f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
    )

    style.addLayer(
        LineLayer(LYR_ROUTE_CASING, SRC_ACTIVE_ROUTE).withProperties(
            PropertyFactory.lineColor("#082E78"),
            PropertyFactory.lineWidth(
                Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 7.5f), Expression.stop(16, 13.0f))
            ),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
    )

    style.addLayer(
        LineLayer(LYR_ROUTE_MAIN, SRC_ACTIVE_ROUTE).withProperties(
            PropertyFactory.lineColor("#0B63F6"),
            PropertyFactory.lineWidth(
                Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 5.2f), Expression.stop(16, 9.2f))
            ),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
    )

    style.addLayer(
        LineLayer(LYR_TRAFFIC_MOD, SRC_TRAFFIC_SEGS)
            .withFilter(Expression.eq(Expression.get("severity"), Expression.literal("MODERATE")))
            .withProperties(
                PropertyFactory.lineColor("#EF921E"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 5.2f), Expression.stop(16, 9.2f))
                ),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
    )
    style.addLayer(
        LineLayer(LYR_TRAFFIC_HEAVY, SRC_TRAFFIC_SEGS)
            .withFilter(Expression.neq(Expression.get("severity"), Expression.literal("MODERATE")))
            .withProperties(
                PropertyFactory.lineColor("#E03E3E"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 5.4f), Expression.stop(16, 9.5f))
                ),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
    )

    style.addLayer(
        CircleLayer(LYR_INCIDENTS, SRC_INCIDENTS).withProperties(
            PropertyFactory.circleRadius(7.5f),
            PropertyFactory.circleColor("#E03E3E"),
            PropertyFactory.circleStrokeWidth(2.2f),
            PropertyFactory.circleStrokeColor("#F4F6FA")
        )
    )

    style.addLayer(
        SymbolLayer(LYR_SEARCH_PINS, SRC_SEARCH_PINS).withProperties(
            PropertyFactory.iconImage(IMG_SEARCH_PIN),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.textField(Expression.get("name")),
            PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
            PropertyFactory.textSize(11.5f),
            PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textMaxWidth(9f),
            PropertyFactory.textColor(if (isDark) "#FFFFFF" else "#0F172A"),
            PropertyFactory.textHaloColor(if (isDark) "#0B1018" else "#FFFFFF"),
            PropertyFactory.textHaloWidth(1.8f),
            PropertyFactory.textOptional(true)
        )
    )

    style.addLayer(
        SymbolLayer(LYR_DEST_PIN, SRC_DEST_PIN).withProperties(
            PropertyFactory.iconImage(IMG_DEST_PIN),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true)
        )
    )

    style.addLayer(
        SymbolLayer(LYR_USER_PUCK, SRC_USER_PUCK).withProperties(
            PropertyFactory.iconImage(IMG_USER_PUCK_DOT),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP)
        )
    )
}

private fun updateTrafficTileOverlay(style: Style, trafficTileUrl: String?) {
    val existingLayer = style.getLayer(LYR_TOMTOM_TRAFFIC)
    val existingSource = style.getSource(SRC_TOMTOM_TRAFFIC)

    if (trafficTileUrl.isNullOrBlank()) {
        if (existingLayer != null) style.removeLayer(LYR_TOMTOM_TRAFFIC)
        if (existingSource != null) style.removeSource(SRC_TOMTOM_TRAFFIC)
        return
    }

    if (existingSource == null) {
        val tileSet = TileSet("2.2.0", trafficTileUrl).apply {
            minZoom = 6f
            maxZoom = 18f
        }
        style.addSource(RasterSource(SRC_TOMTOM_TRAFFIC, tileSet, 256))
    }
    if (existingLayer == null) {
        val layer = RasterLayer(LYR_TOMTOM_TRAFFIC, SRC_TOMTOM_TRAFFIC).withProperties(
            PropertyFactory.rasterOpacity(0.76f)
        )
        if (style.getLayer(LYR_ALT_ROUTES) != null) {
            style.addLayerBelow(layer, LYR_ALT_ROUTES)
        } else {
            style.addLayer(layer)
        }
    }
}

private fun createOdaqUserPuckBitmap(isDark: Boolean, withDirectionArrow: Boolean): Bitmap {
    val size = 108
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = if (withDirectionArrow) size / 2f + 6f else size / 2f

    val haloDisc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2E055BFF")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 34f, haloDisc)

    val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#F0111827") else Color.parseColor("#F8FFFFFF")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 24f, discPaint)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#F4F6FA") else Color.parseColor("#111827")
        style = Paint.Style.STROKE
        strokeWidth = 5.5f
    }
    canvas.drawCircle(cx, cy, 21f, ringPaint)

    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#055BFF")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 11.5f, dotPaint)

    if (withDirectionArrow) {
        val arrowPath = Path().apply {
            moveTo(cx, 7f)
            lineTo(cx + 10.5f, 23f)
            lineTo(cx - 10.5f, 23f)
            close()
        }
        canvas.drawPath(arrowPath, dotPaint)
    }

    return bmp
}

private fun createUncertainLocationPuckBitmap(): Bitmap {
    val size = 112
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f

    val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#33EF921E")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 42f, halo)

    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF921E")
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
    }
    canvas.drawCircle(cx, cy, 22f, ring)

    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 11f, dot)
    return bmp
}

private fun createOdaqNavChevronBitmap(): Bitmap {
    val size = 128
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f

    val baseDisc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#780B1018")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy + 4f, 44f, baseDisc)

    val chevron = Path().apply {
        moveTo(cx, 16f)
        lineTo(cx + 34f, 98f)
        lineTo(cx, 80f)
        lineTo(cx - 34f, 98f)
        close()
    }

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B63F6")
        style = Paint.Style.FILL
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 7.5f
        strokeJoin = Paint.Join.ROUND
    }

    canvas.drawPath(chevron, fillPaint)
    canvas.drawPath(chevron, strokePaint)
    return bmp
}

private fun createSearchResultPinBitmap(): Bitmap {
    val w = 58
    val h = 72
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = w / 2f

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.FILL
    }
    val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E03E3E")
        style = Paint.Style.FILL
    }
    val outerPath = Path().apply {
        moveTo(cx, h - 2f)
        lineTo(cx - 19f, 34f)
        lineTo(cx + 19f, 34f)
        close()
    }
    canvas.drawPath(outerPath, borderPaint)
    canvas.drawCircle(cx, 27f, 22f, borderPaint)

    val pinPath = Path().apply {
        moveTo(cx, h - 7f)
        lineTo(cx - 16f, 34f)
        lineTo(cx + 16f, 34f)
        close()
    }
    canvas.drawPath(pinPath, pinPaint)
    canvas.drawCircle(cx, 27f, 18.5f, pinPaint)

    val innerDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, 27f, 6.5f, innerDot)
    return bmp
}

private fun createDestinationPinBitmap(): Bitmap {
    val w = 74
    val h = 94
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = w / 2f

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.FILL
    }
    val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#055BFF")
        style = Paint.Style.FILL
    }
    val outerPath = Path().apply {
        moveTo(cx, h - 3f)
        lineTo(cx - 25f, 44f)
        lineTo(cx + 25f, 44f)
        close()
    }
    canvas.drawPath(outerPath, borderPaint)
    canvas.drawCircle(cx, 35f, 29f, borderPaint)

    val pinPath = Path().apply {
        moveTo(cx, h - 9f)
        lineTo(cx - 21f, 44f)
        lineTo(cx + 21f, 44f)
        close()
    }
    canvas.drawPath(pinPath, pinPaint)
    canvas.drawCircle(cx, 35f, 25f, pinPaint)

    val innerDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, 35f, 9.5f, innerDot)
    return bmp
}
