package com.odaq.maps.map

import android.content.Context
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
private const val IMG_DEST_PIN = "odaq-dest-pin-img"

@Composable
fun OdaqMapCanvas(
    isDark: Boolean,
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

    // Apply ODAQ Map Style whenever dark/light or 3D/2D/Satellite changes
    LaunchedEffect(mapInstance, isDark, mapLayer) {
        val map = mapInstance ?: return@LaunchedEffect
        val key = "${isDark}_${mapLayer.name}"
        if (appliedStyleKey.value == key) return@LaunchedEffect
        appliedStyleKey.value = key

        val styleJson = OdaqMapStyleBuilder.buildStyleJson(isDark, mapLayer)
        map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
            setupOdaqOverlays(style, isDark)
            styleReadyNonce++
        }
    }

    // Update routes, traffic flow overlay, incidents, destination pin, and ODAQ user puck
    LaunchedEffect(
        mapInstance,
        styleReadyNonce,
        routes,
        selectedRouteIndex,
        selectedPlace,
        gpsFix,
        incidents,
        trafficTileUrl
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

        // 3. Active Route in Matte ODAQ Blue (#1F6FEB) — ZERO glow/halo/neon!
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

        // 7. User Location Puck (ODAQ Geometric Ring + Matte Blue Dot)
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
            PropertyFactory.iconRotate(gpsFix?.bearing ?: 0f)
        )
    }

    // Smooth camera animations
    LaunchedEffect(mapInstance, cameraCommand) {
        val map = mapInstance ?: return@LaunchedEffect
        val cmd = cameraCommand ?: return@LaunchedEffect
        val position = CameraPosition.Builder()
            .target(LatLng(cmd.lat, cmd.lon))
            .zoom(cmd.zoom)
            .tilt(cmd.tilt)
            .bearing(cmd.bearing)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(position), 650)
    }

    AndroidView(
        modifier = modifier,
        factory = {
            mapView.getMapAsync { map ->
                mapInstance = map
                map.uiSettings.apply {
                    isCompassEnabled = true
                    compassGravity = android.view.Gravity.TOP or android.view.Gravity.START
                    setCompassMargins(36, 136, 0, 0)
                    isLogoEnabled = false
                    isAttributionEnabled = true
                    attributionGravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
                    isTiltGesturesEnabled = true
                    isRotateGesturesEnabled = true
                }
                // Default initial camera centered on Ankara, Türkiye
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(39.92077, 32.85411))
                    .zoom(12.2)
                    .tilt(if (mapLayer == MapLayerType.VECTOR_3D) 38.0 else 0.0)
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
    // Register custom ODAQ user puck & destination pin bitmaps
    style.addImage(IMG_USER_PUCK, createOdaqUserPuckBitmap(isDark))
    style.addImage(IMG_DEST_PIN, createDestinationPinBitmap())

    // Empty GeoJSON sources
    style.addSource(GeoJsonSource(SRC_ALT_ROUTES))
    style.addSource(GeoJsonSource(SRC_ACTIVE_ROUTE))
    style.addSource(GeoJsonSource(SRC_TRAFFIC_SEGS))
    style.addSource(GeoJsonSource(SRC_INCIDENTS))
    style.addSource(GeoJsonSource(SRC_DEST_PIN))
    style.addSource(GeoJsonSource(SRC_USER_PUCK))

    // Alternative routes layer (muted slate-blue, matte)
    style.addLayer(
        LineLayer(LYR_ALT_ROUTES, SRC_ALT_ROUTES).withProperties(
            PropertyFactory.lineColor(if (isDark) "#4A5970" else "#8A99AE"),
            PropertyFactory.lineWidth(6.0f),
            PropertyFactory.lineOpacity(0.75f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
    )

    // Active route casing (crisp dark-blue edge, strictly NO glow or blur!)
    style.addLayer(
        LineLayer(LYR_ROUTE_CASING, SRC_ACTIVE_ROUTE).withProperties(
            PropertyFactory.lineColor("#0F3B82"),
            PropertyFactory.lineWidth(10.5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
    )

    // Active route main stroke — matte, balanced, unmistakable ODAQ Blue (#1F6FEB)
    style.addLayer(
        LineLayer(LYR_ROUTE_MAIN, SRC_ACTIVE_ROUTE).withProperties(
            PropertyFactory.lineColor("#1F6FEB"),
            PropertyFactory.lineWidth(7.2f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
    )

    // Moderate & Heavy traffic segments on top of route (Orange / Red)
    style.addLayer(
        LineLayer(LYR_TRAFFIC_MOD, SRC_TRAFFIC_SEGS)
            .withFilter(org.maplibre.android.style.expressions.Expression.eq(
                org.maplibre.android.style.expressions.Expression.get("severity"),
                org.maplibre.android.style.expressions.Expression.literal("MODERATE")
            ))
            .withProperties(
                PropertyFactory.lineColor("#E68A1E"),
                PropertyFactory.lineWidth(7.2f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
    )
    style.addLayer(
        LineLayer(LYR_TRAFFIC_HEAVY, SRC_TRAFFIC_SEGS)
            .withFilter(org.maplibre.android.style.expressions.Expression.neq(
                org.maplibre.android.style.expressions.Expression.get("severity"),
                org.maplibre.android.style.expressions.Expression.literal("MODERATE")
            ))
            .withProperties(
                PropertyFactory.lineColor("#D93838"),
                PropertyFactory.lineWidth(7.4f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
    )

    // Traffic Incidents circles
    style.addLayer(
        CircleLayer(LYR_INCIDENTS, SRC_INCIDENTS).withProperties(
            PropertyFactory.circleRadius(7.5f),
            PropertyFactory.circleColor("#D93838"),
            PropertyFactory.circleStrokeWidth(2.0f),
            PropertyFactory.circleStrokeColor("#F4F6F9")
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

    // ODAQ User Location Puck (Geometric Ring + Matte Blue Dot)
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
            PropertyFactory.rasterOpacity(0.82f)
        )
        if (style.getLayer(LYR_ALT_ROUTES) != null) {
            style.addLayerBelow(layer, LYR_ALT_ROUTES)
        } else {
            style.addLayer(layer)
        }
    }
}

/**
 * Draws the custom ODAQ user location marker:
 * Precision outer geometric ring + solid matte ODAQ Blue core dot + crisp north heading triangle.
 */
private fun createOdaqUserPuckBitmap(isDark: Boolean): Bitmap {
    val size = 112
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f + 6f

    // Subtle dark grounding disc
    val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#E614181F") else Color.parseColor("#F0FFFFFF")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 28f, discPaint)

    // Geometric ODAQ outer ring
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#F4F6F9") else Color.parseColor("#14181F")
        style = Paint.Style.STROKE
        strokeWidth = 6.5f
    }
    canvas.drawCircle(cx, cy, 25f, ringPaint)

    // Solid matte ODAQ Blue center dot
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B6EF3")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 12.5f, dotPaint)

    // Directional heading chevron
    val arrowPath = Path().apply {
        moveTo(cx, 6f)
        lineTo(cx + 12f, 24f)
        lineTo(cx - 12f, 24f)
        close()
    }
    canvas.drawPath(arrowPath, dotPaint)

    return bmp
}

private fun createDestinationPinBitmap(): Bitmap {
    val w = 72
    val h = 92
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = w / 2f

    val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B6EF3")
        style = Paint.Style.FILL
    }
    val pinPath = Path().apply {
        moveTo(cx, h - 6f)
        lineTo(cx - 22f, 44f)
        lineTo(cx + 22f, 44f)
        close()
    }
    canvas.drawPath(pinPath, pinPaint)
    canvas.drawCircle(cx, 34f, 26f, pinPaint)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4F6F9")
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    canvas.drawCircle(cx, 34f, 13f, ringPaint)
    return bmp
}
