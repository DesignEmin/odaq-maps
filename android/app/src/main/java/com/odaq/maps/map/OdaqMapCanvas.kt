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
import androidx.compose.runtime.setValue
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
import com.odaq.maps.ui.CameraCommand
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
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
private const val SRC_ACTIVE_ROUTE = "odaq-active-route-src"
private const val SRC_TRAFFIC_SEGS = "odaq-traffic-segs-src"
private const val SRC_INCIDENTS = "odaq-incidents-src"
private const val SRC_DEST_PIN = "odaq-dest-pin-src"
private const val SRC_USER_PUCK = "odaq-user-puck-src"
private const val SRC_TOMTOM_TRAFFIC = "odaq-tomtom-traffic-src"

private const val LYR_TOMTOM_TRAFFIC = "odaq-tomtom-traffic-lyr"
private const val LYR_ALT_ROUTES = "odaq-alt-routes-lyr"
private const val LYR_ROUTE_CASING = "odaq-route-casing-lyr"
private const val LYR_ROUTE_MAIN = "odaq-route-main-lyr"
private const val LYR_TRAFFIC_MOD = "odaq-traffic-mod-lyr"
private const val LYR_TRAFFIC_HEAVY = "odaq-traffic-heavy-lyr"
private const val LYR_INCIDENTS = "odaq-incidents-lyr"
private const val LYR_DEST_PIN = "odaq-dest-pin-lyr"
private const val LYR_USER_PUCK = "odaq-user-puck-lyr"

private const val IMG_USER_PUCK = "odaq-user-puck-img"
private const val IMG_NAV_CHEVRON = "odaq-nav-chevron-img"
private const val IMG_DEST_PIN = "odaq-dest-pin-img"

@Composable
fun OdaqMapCanvas(
    isDark: Boolean,
    isAmoled: Boolean = false,
    isNavigating: Boolean = false,
    mapLayer: MapLayerType,
    routes: List<NavigationRoute>,
    selectedRouteIndex: Int,
    selectedPlace: PlaceResult?,
    gpsFix: GpsFix?,
    incidents: List<TrafficIncident>,
    trafficTileUrl: String?,
    cameraCommand: CameraCommand?,
    onMapLongPress: (Double, Double) -> Unit,
    onViewportChanged: (GeoPoint, Double, Double, Double, Double) -> Unit,
    onUserDraggedMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReadyNonce by remember { mutableStateOf(0) }
    val appliedStyleKey = remember { mutableStateOf("") }

    // Forward full Android lifecycle to MapLibre Native MapView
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

    // Apply ODAQ 2.0 Map Style whenever dark/AMOLED/light or 3D/2D/Satellite changes
    LaunchedEffect(mapInstance, isDark, isAmoled, mapLayer) {
        val map = mapInstance ?: return@LaunchedEffect
        val key = "${isDark}_${isAmoled}_${mapLayer.name}"
        if (appliedStyleKey.value == key) return@LaunchedEffect
        appliedStyleKey.value = key

        val styleJson = OdaqMapStyleBuilder.buildStyleJson(isDark, mapLayer, isAmoled)
        map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
            setupOdaqOverlays(style, isDark)
            styleReadyNonce++
        }
    }

    // Update routes, traffic flow overlay, incidents, destination pin, and ODAQ user puck/arrow
    LaunchedEffect(
        mapInstance,
        styleReadyNonce,
        routes,
        selectedRouteIndex,
        selectedPlace,
        gpsFix,
        incidents,
        trafficTileUrl,
        isNavigating
    ) {
        val map = mapInstance ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        if (!style.isFullyLoaded) return@LaunchedEffect

        // 1. Live TomTom Traffic Flow Tile Layer
        updateTrafficTileOverlay(style, trafficTileUrl)

        // 2. Alternative routes (muted graphite-slate, matte)
        val altFeatures = routes.mapIndexedNotNull { idx, route ->
            if (idx == selectedRouteIndex || route.geometry.size < 2) null
            else Feature.fromGeometry(
                LineString.fromLngLats(route.geometry.map { Point.fromLngLat(it.lon, it.lat) })
            )
        }
        style.getSourceAs<GeoJsonSource>(SRC_ALT_ROUTES)
            ?.setGeoJson(FeatureCollection.fromFeatures(altFeatures))

        // 3. Active Route in Matte ODAQ Cobalt Blue (#0B63F6) — ZERO glow/halo/neon!
        val activeRoute = routes.getOrNull(selectedRouteIndex)
        val activeFeatures = if (activeRoute != null && activeRoute.geometry.size >= 2) {
            listOf(
                Feature.fromGeometry(
                    LineString.fromLngLats(activeRoute.geometry.map { Point.fromLngLat(it.lon, it.lat) })
                )
            )
        } else emptyList()
        style.getSourceAs<GeoJsonSource>(SRC_ACTIVE_ROUTE)
            ?.setGeoJson(FeatureCollection.fromFeatures(activeFeatures))

        // 4. Route Traffic Congestion Segments (real TomTom route delay segments)
        val trafficSegFeatures = ArrayList<Feature>()
        if (activeRoute != null) {
            for (seg in activeRoute.trafficSegments) {
                if (seg.severity == TrafficSeverity.MODERATE || seg.severity == TrafficSeverity.HEAVY || seg.severity == TrafficSeverity.CLOSED) {
                    val start = seg.startIndex.coerceIn(0, activeRoute.geometry.lastIndex)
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

        // 5. Real Traffic Incidents
        val incFeatures = incidents.map { inc ->
            Feature.fromGeometry(Point.fromLngLat(inc.lon, inc.lat)).apply {
                addStringProperty("severity", inc.severity.name)
                addStringProperty("title", inc.title)
            }
        }
        style.getSourceAs<GeoJsonSource>(SRC_INCIDENTS)
            ?.setGeoJson(FeatureCollection.fromFeatures(incFeatures))

        // 6. Selected Place Pin
        val pinFeatures = if (selectedPlace != null) {
            listOf(Feature.fromGeometry(Point.fromLngLat(selectedPlace.lon, selectedPlace.lat)))
        } else emptyList()
        style.getSourceAs<GeoJsonSource>(SRC_DEST_PIN)
            ?.setGeoJson(FeatureCollection.fromFeatures(pinFeatures))

        // 7. User Location Puck (Navigation Chevron in active nav; ODAQ Ring+Dot in explore)
        val puckFeatures = if (gpsFix != null) {
            listOf(
                Feature.fromGeometry(Point.fromLngLat(gpsFix.lon, gpsFix.lat)).apply {
                    addNumberProperty("bearing", gpsFix.bearing.toDouble())
                }
            )
        } else emptyList()
        style.getSourceAs<GeoJsonSource>(SRC_USER_PUCK)
            ?.setGeoJson(FeatureCollection.fromFeatures(puckFeatures))
        style.getLayerAs<SymbolLayer>(LYR_USER_PUCK)?.setProperties(
            PropertyFactory.iconImage(if (isNavigating) IMG_NAV_CHEVRON else IMG_USER_PUCK),
            PropertyFactory.iconRotate(gpsFix?.bearing ?: 0f)
        )
    }

    // Smooth physics-like camera animations (faster 450ms interpolation during active GPS drive)
    LaunchedEffect(mapInstance, cameraCommand) {
        val map = mapInstance ?: return@LaunchedEffect
        val cmd = cameraCommand ?: return@LaunchedEffect
        val position = CameraPosition.Builder()
            .target(LatLng(cmd.lat, cmd.lon))
            .zoom(cmd.zoom)
            .tilt(cmd.tilt)
            .bearing(cmd.bearing)
            .build()
        val durationMs = if (isNavigating) 450 else 650
        map.animateCamera(CameraUpdateFactory.newCameraPosition(position), durationMs)
    }

    AndroidView(
        modifier = modifier,
        factory = {
            mapView.getMapAsync { map ->
                mapInstance = map
                map.uiSettings.apply {
                    // Integrated Liquid Glass compass/orientation control replaces legacy top-left widget
                    isCompassEnabled = false
                    isLogoEnabled = false
                    isAttributionEnabled = true
                    attributionGravity = android.view.Gravity.TOP or android.view.Gravity.START
                    setAttributionMargins(28, 120, 0, 0)
                    isTiltGesturesEnabled = true
                    isRotateGesturesEnabled = true
                    isQuickZoomGesturesEnabled = true
                }
                // Default initial camera centered on Ankara, Türkiye
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(39.92077, 32.85411))
                    .zoom(12.2)
                    .tilt(if (mapLayer == MapLayerType.VECTOR_3D) 42.0 else 0.0)
                    .build()

                map.addOnMapLongClickListener { latLng ->
                    onMapLongPress(latLng.latitude, latLng.longitude)
                    true
                }
                map.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                        onUserDraggedMap()
                    }
                }
                map.addOnCameraIdleListener {
                    val target = map.cameraPosition.target ?: return@addOnCameraIdleListener
                    val bounds = map.projection.visibleRegion.latLngBounds
                    onViewportChanged(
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

private fun setupOdaqOverlays(style: Style, isDark: Boolean) {
    style.addImage(IMG_USER_PUCK, createOdaqUserPuckBitmap(isDark))
    style.addImage(IMG_NAV_CHEVRON, createOdaqNavChevronBitmap())
    style.addImage(IMG_DEST_PIN, createDestinationPinBitmap())

    style.addSource(GeoJsonSource(SRC_ALT_ROUTES))
    style.addSource(GeoJsonSource(SRC_ACTIVE_ROUTE))
    style.addSource(GeoJsonSource(SRC_TRAFFIC_SEGS))
    style.addSource(GeoJsonSource(SRC_INCIDENTS))
    style.addSource(GeoJsonSource(SRC_DEST_PIN))
    style.addSource(GeoJsonSource(SRC_USER_PUCK))

    // Alternative routes layer (muted slate, matte)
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

    // Active route casing (crisp dark-cobalt border, strictly ZERO glow/blur)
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

    // Active route main stroke — matte, balanced ODAQ Cobalt Blue (#0B63F6)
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

    // Moderate & Heavy traffic segments on top of route (Orange / Red)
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

    // Traffic Incidents circles
    style.addLayer(
        CircleLayer(LYR_INCIDENTS, SRC_INCIDENTS).withProperties(
            PropertyFactory.circleRadius(7.5f),
            PropertyFactory.circleColor("#E03E3E"),
            PropertyFactory.circleStrokeWidth(2.2f),
            PropertyFactory.circleStrokeColor("#F4F6FA")
        )
    )

    // Destination Pin
    style.addLayer(
        SymbolLayer(LYR_DEST_PIN, SRC_DEST_PIN).withProperties(
            PropertyFactory.iconImage(IMG_DEST_PIN),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true)
        )
    )

    // ODAQ User Location Puck / Navigation Chevron
    style.addLayer(
        SymbolLayer(LYR_USER_PUCK, SRC_USER_PUCK).withProperties(
            PropertyFactory.iconImage(IMG_USER_PUCK),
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

/**
 * Draws the sleek ODAQ explore-mode location marker:
 * Precision outer ring + matte ODAQ Cobalt Blue core dot + subtle heading pointer.
 */
private fun createOdaqUserPuckBitmap(isDark: Boolean): Bitmap {
    val size = 108
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f + 6f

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

    val arrowPath = Path().apply {
        moveTo(cx, 7f)
        lineTo(cx + 10.5f, 23f)
        lineTo(cx - 10.5f, 23f)
        close()
    }
    canvas.drawPath(arrowPath, dotPaint)

    return bmp
}

/**
 * Draws the approved Active Navigation chevron puck matching ODAQ_MAPS_Navigation.png:
 * Matte ODAQ Cobalt Blue directional chevron framed by a crisp white border on a dark grounding disc.
 */
private fun createOdaqNavChevronBitmap(): Bitmap {
    val size = 128
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f

    // Subtle dark grounding disc beneath the arrow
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
