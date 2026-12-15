package com.odaq.maps.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapOrientationMode
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.TrafficProviderStatus
import com.odaq.maps.map.OdaqMapCanvas
import com.odaq.maps.ui.components.ActiveNavigationHud
import com.odaq.maps.ui.components.ExploreAndSearchPanel
import com.odaq.maps.ui.components.HomeSheetDetent
import com.odaq.maps.ui.components.OfflineMapsPanel
import com.odaq.maps.ui.components.PlaceDetailPanel
import com.odaq.maps.ui.components.RoutePreviewPanel
import com.odaq.maps.ui.components.SavedHubPanel
import com.odaq.maps.ui.components.SettingsPanel
import com.odaq.maps.ui.theme.LiquidGlassPanel
import com.odaq.maps.ui.theme.OdaqBrandMark
import com.odaq.maps.ui.theme.OdaqColors
import com.odaq.maps.ui.theme.OdaqMapsTheme
import com.odaq.maps.ui.theme.resolveIsAmoled
import com.odaq.maps.ui.theme.resolveIsDark
import com.odaq.maps.util.OdaqStrings

@Composable
fun OdaqMapsScreen(
    viewModel: OdaqViewModel,
    onVoiceSearchRequest: () -> Unit,
    onRequestLocationPermission: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val savedPlaces by viewModel.savedPlaces.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val favoriteRoutes by viewModel.favoriteRoutes.collectAsState()
    val tripStats by viewModel.tripStats.collectAsState()
    val offlineRegions by viewModel.offlineRegions.collectAsState()

    val isDark = resolveIsDark(state.themeMode)
    val isAmoled = resolveIsAmoled(state.themeMode)
    val config = LocalConfiguration.current
    val haptic = LocalHapticFeedback.current
    val strings = OdaqStrings.of(state.language)

    // True tablet / Samsung DeX / landscape foldable wide-screen breakpoint (>= 700dp width)
    val isWideScreen = config.screenWidthDp >= 700

    // Multi-level draggable bottom sheet detent for phone EXPLORE mode (defaults to compact to showcase map!)
    var sheetDetent by remember { mutableStateOf(HomeSheetDetent.COLLAPSED) }
    var dragAccum by remember { mutableFloatStateOf(0f) }

    val isActiveNav = state.activeNav != null && state.sheetMode == MainSheetMode.ACTIVE_NAV

    OdaqMapsTheme(darkTheme = isDark, amoled = isAmoled) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Full-bleed MapLibre Native 3D/2D/Satellite Vector Map
            OdaqMapCanvas(
                isDark = isDark,
                isAmoled = isAmoled,
                isNavigating = isActiveNav,
                mapLayer = state.mapLayer,
                routes = state.routes,
                selectedRouteIndex = state.selectedRouteIndex,
                selectedPlace = state.selectedPlace,
                gpsFix = state.gpsFix,
                incidents = state.trafficState.incidents,
                trafficTileUrl = viewModel.getTrafficFlowTileUrl(),
                cameraCommand = state.cameraCommand,
                onMapLongPress = { lat, lon ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.onMapLongPress(lat, lon)
                },
                onViewportChanged = { center, minLat, minLon, maxLat, maxLon ->
                    viewModel.onMapViewportChanged(center, minLat, minLon, maxLat, maxLon)
                },
                onUserDraggedMap = { viewModel.onUserDraggedMap() },
                modifier = Modifier.fillMaxSize()
            )

            // Active Navigation HUD (full focus mode matching ODAQ_MAPS_Navigation.png)
            val activeNav = state.activeNav
            if (activeNav != null && state.sheetMode == MainSheetMode.ACTIVE_NAV) {
                ActiveNavigationHud(
                    navState = activeNav,
                    routes = state.routes,
                    selectedRouteIndex = state.selectedRouteIndex,
                    trafficState = state.trafficState,
                    gpsSignalLost = state.gpsSignalLost,
                    isOnline = state.isOnline,
                    voiceEnabled = state.voiceEnabled,
                    mapLayer = state.mapLayer,
                    mapOrientation = state.mapOrientation,
                    distanceUnit = state.distanceUnit,
                    isDark = isDark,
                    language = state.language,
                    isWideScreen = isWideScreen,
                    onSelectRoute = { viewModel.selectRouteIndex(it) },
                    onToggleVoice = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.setVoiceEnabled(!state.voiceEnabled)
                    },
                    onToggle2d3d = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.toggle2d3d()
                    },
                    onToggleOrientation = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.toggleMapOrientation()
                    },
                    onRouteOverview = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.showRouteOverview()
                    },
                    onSearchAlongRoute = { cat -> viewModel.searchAlongRoute(cat) },
                    onOpenSettings = { viewModel.openSheet(MainSheetMode.SETTINGS) },
                    onRecenter = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.recenterOnUser()
                    },
                    onEndNavigation = { viewModel.stopActiveNavigation() }
                )
            } else {
                val isPhoneTopSearch = !isWideScreen && state.sheetMode == MainSheetMode.SEARCH
                val showMapControls = !isPhoneTopSearch &&
                    !(state.sheetMode == MainSheetMode.EXPLORE && !isWideScreen && sheetDetent == HomeSheetDetent.EXPANDED) &&
                    state.sheetMode != MainSheetMode.SETTINGS &&
                    state.sheetMode != MainSheetMode.OFFLINE_MAPS

                // Minimal Top-Left Live Status Pill (only on phone EXPLORE so map stays uncluttered)
                AnimatedVisibility(
                    visible = !isWideScreen && state.sheetMode == MainSheetMode.EXPLORE && sheetDetent != HomeSheetDetent.EXPANDED,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(top = 12.dp, start = 14.dp)
                ) {
                    val dotColor = when {
                        !state.isOnline -> OdaqColors.TrafficOrange
                        state.trafficState.status == TrafficProviderStatus.ACTIVE_TOMTOM -> OdaqColors.TrafficGreen
                        else -> OdaqColors.OdaqBlue
                    }
                    LiquidGlassPanel(
                        isDark = isDark,
                        shape = RoundedCornerShape(20.dp),
                        elevation = 6.dp
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable { viewModel.openSheet(MainSheetMode.SETTINGS) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            OdaqBrandMark(size = 18.dp, isDark = isDark)
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "odaq Maps",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.width(7.dp))
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                    }
                }

                // Compact Integrated Right Map Control Cluster (auto-hides contextually)
                AnimatedVisibility(
                    visible = showMapControls,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 12.dp, end = 12.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Unified compact vertical Liquid Glass pill: Layers • 3D/2D • Traffic • Orientation
                        LiquidGlassPanel(
                            isDark = isDark,
                            shape = RoundedCornerShape(22.dp),
                            elevation = 8.dp
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(44.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val next = when (state.mapLayer) {
                                            MapLayerType.VECTOR_3D -> MapLayerType.VECTOR_2D
                                            MapLayerType.VECTOR_2D -> MapLayerType.SATELLITE
                                            MapLayerType.SATELLITE -> MapLayerType.VECTOR_3D
                                        }
                                        viewModel.setMapLayer(next)
                                    },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Layers,
                                        contentDescription = "Layers",
                                        tint = if (state.mapLayer == MapLayerType.SATELLITE) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.toggle2d3d()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (state.mapLayer == MapLayerType.VECTOR_3D) "3D" else "2D",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (state.mapLayer == MapLayerType.VECTOR_3D) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.setTrafficOverlayEnabled(!state.trafficOverlayEnabled)
                                    },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Traffic,
                                        contentDescription = strings.liveTraffic,
                                        tint = if (state.trafficOverlayEnabled) OdaqColors.TrafficGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.toggleMapOrientation()
                                    },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Explore,
                                        contentDescription = "Compass",
                                        tint = if (state.mapOrientation == MapOrientationMode.HEADING_UP) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Dedicated ergonomic GPS Recenter button
                        LiquidGlassPanel(
                            isDark = isDark,
                            shape = CircleShape,
                            elevation = 8.dp
                        ) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (!state.hasLocationPermission) {
                                        onRequestLocationPermission()
                                    } else {
                                        viewModel.recenterOnUser()
                                    }
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.MyLocation,
                                    contentDescription = "GPS",
                                    tint = OdaqColors.OdaqBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Unobtrusive First-Launch Location Permission Rationale Banner (opens map immediately, zero onboarding wall)
                AnimatedVisibility(
                    visible = state.showLocationRationale && !state.hasLocationPermission && state.sheetMode == MainSheetMode.EXPLORE,
                    enter = fadeIn() + slideInVertically { -it / 2 },
                    exit = fadeOut() + slideOutVertically { -it / 2 },
                    modifier = Modifier
                        .align(if (isWideScreen) Alignment.TopEnd else Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(
                            top = if (isWideScreen) 14.dp else 64.dp,
                            start = 14.dp,
                            end = if (isWideScreen) 72.dp else 68.dp
                        )
                        .let { if (isWideScreen) it.width(340.dp) else it.fillMaxWidth() }
                ) {
                    LiquidGlassPanel(
                        isDark = isDark,
                        shape = RoundedCornerShape(22.dp),
                        elevation = 10.dp
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(OdaqColors.OdaqBlue.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.GpsFixed,
                                        contentDescription = null,
                                        tint = OdaqColors.OdaqBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = strings.locationPermissionTitle,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = strings.locationPermissionBody,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { viewModel.dismissLocationRationale() }) {
                                    Text(strings.notNow, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.width(6.dp))
                                Button(
                                    onClick = { onRequestLocationPermission() },
                                    colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(strings.allowLocation, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // Adaptive Container:
                // - Tablet / Foldable / Samsung DeX: Dedicated independent left Liquid Glass rail (396dp)
                // - Phone in SEARCH mode: Top-anchored full-width glass overlay above the keyboard (zero overlap!)
                // - Phone in EXPLORE: 3-level finger-draggable bottom sheet (COLLAPSED / HALF / EXPANDED)
                // - Phone in PLACE/ROUTE/OFFLINE/SETTINGS: Clean adaptive bottom sheet with imePadding()
                val maxExploreHeight by animateDpAsState(
                    targetValue = when (sheetDetent) {
                        HomeSheetDetent.COLLAPSED -> 168.dp
                        HomeSheetDetent.HALF -> 310.dp
                        HomeSheetDetent.EXPANDED -> (config.screenHeightDp * 0.78f).dp
                    },
                    animationSpec = spring(
                        dampingRatio = 0.84f,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "exploreSheetHeight"
                )

                val panelModifier = when {
                    isWideScreen -> Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(16.dp)
                        .width(396.dp)
                        .heightIn(max = (config.screenHeightDp - 40).dp)
                    isPhoneTopSearch -> Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .heightIn(max = (config.screenHeightDp * 0.86f).dp)
                    state.sheetMode == MainSheetMode.EXPLORE -> Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxExploreHeight)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { dragAccum = 0f },
                                onVerticalDrag = { _, dragAmount -> dragAccum += dragAmount },
                                onDragEnd = {
                                    val next = when {
                                        dragAccum < -45f -> when (sheetDetent) {
                                            HomeSheetDetent.COLLAPSED -> HomeSheetDetent.HALF
                                            HomeSheetDetent.HALF -> HomeSheetDetent.EXPANDED
                                            HomeSheetDetent.EXPANDED -> HomeSheetDetent.EXPANDED
                                        }
                                        dragAccum > 45f -> when (sheetDetent) {
                                            HomeSheetDetent.EXPANDED -> HomeSheetDetent.HALF
                                            HomeSheetDetent.HALF -> HomeSheetDetent.COLLAPSED
                                            HomeSheetDetent.COLLAPSED -> HomeSheetDetent.COLLAPSED
                                        }
                                        else -> sheetDetent
                                    }
                                    if (next != sheetDetent) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        sheetDetent = next
                                    }
                                }
                            )
                        }
                    else -> Modifier
                        .align(Alignment.BottomCenter)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .heightIn(max = (config.screenHeightDp * 0.78f).dp)
                }

                LiquidGlassPanel(
                    isDark = isDark,
                    shape = RoundedCornerShape(28.dp),
                    elevation = 12.dp,
                    modifier = panelModifier
                ) {
                    when (state.sheetMode) {
                        MainSheetMode.EXPLORE, MainSheetMode.SEARCH -> {
                            ExploreAndSearchPanel(
                                state = state,
                                recentSearches = recentSearches,
                                savedPlaces = savedPlaces,
                                isDark = isDark,
                                isWideScreen = isWideScreen,
                                sheetDetent = if (isWideScreen) HomeSheetDetent.EXPANDED else sheetDetent,
                                onCycleDetent = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    sheetDetent = when (sheetDetent) {
                                        HomeSheetDetent.COLLAPSED -> HomeSheetDetent.HALF
                                        HomeSheetDetent.HALF -> HomeSheetDetent.EXPANDED
                                        HomeSheetDetent.EXPANDED -> HomeSheetDetent.COLLAPSED
                                    }
                                },
                                onSearchFocus = { viewModel.openSheet(MainSheetMode.SEARCH) },
                                onQueryChange = { viewModel.updateSearchQuery(it) },
                                onSearchScopeChange = { viewModel.setSearchScope(it) },
                                onSubmitSearch = { viewModel.submitSearch() },
                                onVoiceSearch = onVoiceSearchRequest,
                                onCategoryClick = { viewModel.searchNearbyCategory(it) },
                                onSelectPlace = { viewModel.selectPlace(it) },
                                onQuickHome = { viewModel.navigateToSpecialPlace("HOME") },
                                onQuickWork = { viewModel.navigateToSpecialPlace("WORK") },
                                onSaveParkedCar = { viewModel.saveParkedCarAtCurrentLocation() },
                                onNavParkedCar = { viewModel.navigateToSpecialPlace("PARKED_CAR") },
                                onOpenOffline = { viewModel.openSheet(MainSheetMode.OFFLINE_MAPS) },
                                onOpenSavedHub = { viewModel.openSheet(MainSheetMode.SAVED_HUB) },
                                onOpenSettings = { viewModel.openSheet(MainSheetMode.SETTINGS) },
                                onCloseSearch = { viewModel.openSheet(MainSheetMode.EXPLORE) }
                            )
                        }
                        MainSheetMode.PLACE_DETAIL -> {
                            val place = state.selectedPlace
                            if (place != null) {
                                val isFav = savedPlaces.any { it.id == place.id && it.type == "FAVORITE" }
                                PlaceDetailPanel(
                                    place = place,
                                    isFavorite = isFav,
                                    language = state.language,
                                    distanceUnit = state.distanceUnit,
                                    userGps = state.gpsFix,
                                    onDirections = { viewModel.calculateRouteTo(place) },
                                    onAddStop = { viewModel.addStopToRoute(place) },
                                    onToggleFavorite = { viewModel.toggleFavoritePlace(place) },
                                    onSetHome = { viewModel.saveHomeOrWork(place, "HOME") },
                                    onSetWork = { viewModel.saveHomeOrWork(place, "WORK") },
                                    onClose = { viewModel.openSheet(MainSheetMode.EXPLORE) }
                                )
                            }
                        }
                        MainSheetMode.ROUTE_PREVIEW -> {
                            RoutePreviewPanel(
                                state = state,
                                onSelectMode = { m -> viewModel.updateRouteOptions { it.copy(mode = m) } },
                                onToggleTolls = { v -> viewModel.updateRouteOptions { it.copy(avoidTolls = v) } },
                                onToggleHighways = { v -> viewModel.updateRouteOptions { it.copy(avoidHighways = v) } },
                                onToggleFerries = { v -> viewModel.updateRouteOptions { it.copy(avoidFerries = v) } },
                                onSelectRoute = { viewModel.selectRouteIndex(it) },
                                onSaveRoute = { viewModel.saveCurrentRouteAsFavorite() },
                                onMoveStop = { idx, delta -> viewModel.moveIntermediateStop(idx, delta) },
                                onRemoveStop = { idx -> viewModel.removeIntermediateStop(idx) },
                                onClearStops = { viewModel.clearIntermediateStops() },
                                onStartNavigation = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    viewModel.startActiveNavigation()
                                },
                                onBack = { viewModel.openSheet(MainSheetMode.EXPLORE) }
                            )
                        }
                        MainSheetMode.OFFLINE_MAPS -> {
                            OfflineMapsPanel(
                                regions = offlineRegions,
                                isOnline = state.isOnline,
                                language = state.language,
                                onDownload = { spec, ratio -> viewModel.downloadOfflineRegion(spec, ratio) },
                                onDelete = { viewModel.deleteOfflineRegion(it) },
                                onBack = { viewModel.openSheet(MainSheetMode.EXPLORE) }
                            )
                        }
                        MainSheetMode.SAVED_HUB -> {
                            SavedHubPanel(
                                savedPlaces = savedPlaces,
                                favoriteRoutes = favoriteRoutes,
                                tripStats = tripStats,
                                language = state.language,
                                distanceUnit = state.distanceUnit,
                                onSelectSavedPlace = { sp ->
                                    viewModel.selectPlace(
                                        PlaceResult(sp.id, sp.name, sp.address, sp.lat, sp.lon, sp.category),
                                        addToRecents = false
                                    )
                                },
                                onOpenFavoriteRoute = { fr ->
                                    viewModel.calculateRouteTo(
                                        destination = PlaceResult("fr_d_${fr.id}", fr.destName, "", fr.destLat, fr.destLon),
                                        customOrigin = PlaceResult("fr_o_${fr.id}", fr.originName, "", fr.originLat, fr.originLon)
                                    )
                                },
                                onDeleteFavoriteRoute = { viewModel.deleteFavoriteRoute(it) },
                                onSaveParkedCar = { viewModel.saveParkedCarAtCurrentLocation() },
                                onBack = { viewModel.openSheet(MainSheetMode.EXPLORE) }
                            )
                        }
                        MainSheetMode.SETTINGS -> {
                            SettingsPanel(
                                state = state,
                                onLanguageChange = { viewModel.setLanguage(it) },
                                onThemeChange = { viewModel.setThemeMode(it) },
                                onLayerChange = { viewModel.setMapLayer(it) },
                                onDistanceUnitChange = { viewModel.setDistanceUnit(it) },
                                onTrafficToggle = { viewModel.setTrafficOverlayEnabled(it) },
                                onVoiceToggle = { viewModel.setVoiceEnabled(it) },
                                onSpeedAlertToggle = { viewModel.setSpeedAlertsEnabled(it) },
                                onBatterySaverToggle = { viewModel.setBatterySaverEnabled(it) },
                                onHistoryToggle = { viewModel.setLocationHistoryEnabled(it) },
                                onOpenOffline = { viewModel.openSheet(MainSheetMode.OFFLINE_MAPS) },
                                onOpenSavedHub = { viewModel.openSheet(MainSheetMode.SAVED_HUB) },
                                onCheckUpdates = { viewModel.checkForUpdates() },
                                onInstallUpdate = { viewModel.installAvailableUpdate() },
                                onClearData = { viewModel.clearAllLocalData() },
                                onBack = {
                                    if (state.activeNav != null) {
                                        viewModel.openSheet(MainSheetMode.ACTIVE_NAV)
                                    } else {
                                        viewModel.openSheet(MainSheetMode.EXPLORE)
                                    }
                                }
                            )
                        }
                        MainSheetMode.ACTIVE_NAV -> Unit
                    }
                }
            }

            // Transient Liquid Glass Banner Toast
            AnimatedVisibility(
                visible = state.bannerMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 14.dp, start = 20.dp, end = 72.dp)
            ) {
                state.bannerMessage?.let { msg ->
                    LiquidGlassPanel(isDark = true, shape = RoundedCornerShape(16.dp), elevation = 8.dp) {
                        Text(
                            text = msg,
                            color = OdaqColors.OffWhite,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}
