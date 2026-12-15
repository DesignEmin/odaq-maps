package com.odaq.maps.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.map.OdaqMapCanvas
import com.odaq.maps.ui.components.ActiveNavigationHud
import com.odaq.maps.ui.components.ExploreAndSearchPanel
import com.odaq.maps.ui.components.HomeSheetDetent
import com.odaq.maps.ui.components.MapLayersSheet
import com.odaq.maps.ui.components.OdaqMenuSheet
import com.odaq.maps.ui.components.OfflineMapsPanel
import com.odaq.maps.ui.components.PlaceDetailPanel
import com.odaq.maps.ui.components.PlaceRowItem
import com.odaq.maps.ui.components.RoutePreviewBottomCard
import com.odaq.maps.ui.components.RoutePreviewPanel
import com.odaq.maps.ui.components.RoutePreviewTopCard
import com.odaq.maps.ui.components.SavedHubPanel
import com.odaq.maps.ui.components.SettingsPanel
import com.odaq.maps.ui.components.categoryIconFor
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
    onRequestLocationPermission: () -> Unit = {},
    onOpenLocationSettings: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val savedPlaces by viewModel.savedPlaces.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val favoriteRoutes by viewModel.favoriteRoutes.collectAsState()
    val tripStats by viewModel.tripStats.collectAsState()
    val offlineRegions by viewModel.offlineRegions.collectAsState()

    val isDark = resolveIsDark(state.themeMode)
    val isAmoled = resolveIsAmoled(state.themeMode)
    val accentBlue = if (isDark) OdaqColors.OdaqBlueLight else OdaqColors.OdaqBlue
    val config = LocalConfiguration.current
    val haptic = LocalHapticFeedback.current
    val strings = OdaqStrings.of(state.language)
    val view = LocalView.current

    // Keep system status bar & nav bar icons crisp dark on Light theme and crisp light on Dark/AMOLED theme
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    val isWideScreen = config.screenWidthDp >= 700
    val isActiveNav = state.activeNav != null && state.sheetMode == MainSheetMode.ACTIVE_NAV
    val activeSearchPins = if (state.showSearchPinsOnMap && !isActiveNav) state.searchResults else emptyList()

    val canConsumeBack = state.showMenuSheet ||
        state.showLayersSheet ||
        state.sheetMode != MainSheetMode.EXPLORE ||
        state.showSearchPinsOnMap
    BackHandler(enabled = canConsumeBack) {
        viewModel.handleBackNavigation()
    }

    val startNavWithGpsGuard: (() -> Unit) -> Unit = { startAction ->
        when {
            !state.hasLocationPermission -> onRequestLocationPermission()
            !state.isGpsEnabled -> {
                viewModel.showBanner(
                    if (state.language == AppLanguage.TURKISH)
                        "Navigasyon için cihazın konumunu açın"
                    else
                        "Turn on device location to start navigation"
                )
                onOpenLocationSettings()
            }
            else -> startAction()
        }
    }

    OdaqMapsTheme(darkTheme = isDark, amoled = isAmoled) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Full-bleed MapLibre Native 3D/2D/Satellite Vector Map with Clickable Pins & Tap-on-POI
            OdaqMapCanvas(
                isDark = isDark,
                isAmoled = isAmoled,
                isNavigating = isActiveNav,
                mapLayer = state.mapLayer,
                routes = state.routes,
                selectedRouteIndex = state.selectedRouteIndex,
                selectedPlace = state.selectedPlace,
                searchPins = activeSearchPins,
                gpsFix = state.gpsFix,
                incidents = state.trafficState.incidents,
                trafficTileUrl = viewModel.getTrafficFlowTileUrl(),
                cameraCommand = state.cameraCommand,
                cameraBounds = state.cameraBounds,
                onMapLongPress = { lat, lon ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.onMapLongPress(lat, lon)
                },
                onSearchPinClick = { place ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.selectPlace(place, addToRecents = false)
                },
                onMapPoiTap = { poiName, lat, lon ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.onMapPoiTap(poiName, lat, lon)
                },
                onEmptyMapTap = { viewModel.onEmptyMapTap() },
                onViewportChanged = { center, minLat, minLon, maxLat, maxLon ->
                    viewModel.onMapViewportChanged(center, minLat, minLon, maxLat, maxLon)
                },
                onUserDraggedMap = { viewModel.onUserDraggedMap() },
                modifier = Modifier.fillMaxSize()
            )

            val activeNav = state.activeNav
            if (activeNav != null && state.sheetMode == MainSheetMode.ACTIVE_NAV) {
                ActiveNavigationHud(
                    navState = activeNav,
                    routes = state.routes,
                    selectedRouteIndex = state.selectedRouteIndex,
                    trafficState = state.trafficState,
                    gpsSignalLost = state.gpsSignalLost,
                    isGpsEnabled = state.isGpsEnabled,
                    hasLocationPermission = state.hasLocationPermission,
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
                    onOpenLocationSettings = onOpenLocationSettings,
                    onRequestLocationPermission = onRequestLocationPermission,
                    onRecenter = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.recenterOnUser()
                    },
                    onEndNavigation = { viewModel.stopActiveNavigation() }
                )
            } else if (!isWideScreen && state.sheetMode == MainSheetMode.EXPLORE) {
                // === CLEAN, CALM GOOGLE MAPS PHONE EXPLORE LAYOUT ===
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 10.dp, start = 14.dp, end = 14.dp)
                        .fillMaxWidth()
                ) {
                    // Single clean search pill — no duplicate gear icon, always opens fresh empty search
                    LiquidGlassPanel(
                        isDark = isDark,
                        shape = RoundedCornerShape(28.dp),
                        elevation = 6.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clickable { viewModel.openFreshSearch() }
                                .padding(start = 16.dp, end = 8.dp)
                        ) {
                            OdaqBrandMark(size = 21.dp, isDark = isDark)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = if (state.showSearchPinsOnMap && state.searchQuery.isNotBlank()) state.searchQuery else strings.searchHint,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (state.showSearchPinsOnMap && state.searchQuery.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (state.showSearchPinsOnMap) {
                                IconButton(
                                    onClick = { viewModel.clearSearchPinsOnMap() },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Clear",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = onVoiceSearchRequest,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Mic,
                                        contentDescription = "Voice Search",
                                        tint = accentBlue,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                Spacer(Modifier.width(2.dp))
                                // Google Maps-style circular top-right menu button (Offline, Saved, Settings, Updates)
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(OdaqColors.OdaqBlue.copy(alpha = 0.14f))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.setShowMenuSheet(!state.showMenuSheet)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Menu,
                                        contentDescription = strings.settings,
                                        tint = accentBlue,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Calm horizontal category pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PoiCategory.entries.forEach { cat ->
                            val selected = state.activeCategory == cat && state.showSearchPinsOnMap
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                shadowElevation = 2.dp,
                                modifier = Modifier.clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (selected) viewModel.clearSearchPinsOnMap()
                                    else viewModel.searchNearbyCategory(cat)
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = categoryIconFor(cat),
                                        contentDescription = null,
                                        tint = if (selected) Color.White else accentBlue,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (state.language == AppLanguage.TURKISH) cat.trLabel else cat.enLabel,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    if (state.isSearching) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            color = accentBlue,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }

                // Single clean Top-Right Layers Button
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 122.dp, end = 14.dp)
                        .size(44.dp)
                ) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setShowLayersSheet(!state.showLayersSheet)
                        }
                    ) {
                        Icon(
                            Icons.Rounded.Layers,
                            contentDescription = strings.mapTypeTitle,
                            tint = if (state.showLayersSheet || state.mapLayer == MapLayerType.SATELLITE) accentBlue else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                // Clear Location Permission OR Device GPS-Off Prompt Banner
                val needsLocationPermission = !state.hasLocationPermission && state.showLocationRationale
                val needsGpsSwitch = state.hasLocationPermission && !state.isGpsEnabled
                AnimatedVisibility(
                    visible = (needsLocationPermission || needsGpsSwitch) && !state.showSearchPinsOnMap && !state.showLayersSheet && !state.showMenuSheet,
                    enter = fadeIn() + slideInVertically { -it / 2 },
                    exit = fadeOut() + slideOutVertically { -it / 2 },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 122.dp, start = 14.dp, end = 68.dp)
                        .fillMaxWidth()
                ) {
                    if (needsLocationPermission) {
                        LocationRationaleCard(
                            isDark = isDark,
                            strings = strings,
                            onDismiss = { viewModel.dismissLocationRationale() },
                            onAllow = onRequestLocationPermission
                        )
                    } else {
                        GpsOffCard(
                            isDark = isDark,
                            strings = strings,
                            onTurnOn = onOpenLocationSettings
                        )
                    }
                }

                // Clean Bottom-Right Action Stack: GPS + Cobalt Directions
                if (!state.showSearchPinsOnMap && !state.showLayersSheet && !state.showMenuSheet) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 14.dp, bottom = 78.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                            shadowElevation = 4.dp,
                            modifier = Modifier.size(48.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    when {
                                        !state.hasLocationPermission -> onRequestLocationPermission()
                                        !state.isGpsEnabled -> onOpenLocationSettings()
                                        else -> viewModel.recenterOnUser()
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (state.hasLocationPermission && !state.isGpsEnabled) Icons.Rounded.LocationOff else Icons.Rounded.MyLocation,
                                    contentDescription = "GPS",
                                    tint = if (!state.hasLocationPermission || !state.isGpsEnabled) OdaqColors.TrafficOrange else accentBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .shadow(6.dp, RoundedCornerShape(16.dp))
                                .clip(RoundedCornerShape(16.dp))
                                .background(OdaqColors.OdaqBlue)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val sel = state.selectedPlace
                                    if (sel != null) {
                                        viewModel.calculateRouteTo(sel)
                                    } else {
                                        viewModel.openFreshSearch()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Directions,
                                contentDescription = strings.directions,
                                tint = Color.White,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                }

                // Bottom Surface: Menu Sheet OR Layers Sheet OR Search Pins Sheet OR 2-Tab Google Maps Nav Bar
                when {
                    state.showMenuSheet -> {
                        Surface(
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 10.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                SheetDragHandle()
                                OdaqMenuSheet(
                                    state = state,
                                    isDark = isDark,
                                    onOpenOffline = { viewModel.openSheet(MainSheetMode.OFFLINE_MAPS) },
                                    onOpenSavedHub = { viewModel.openSheet(MainSheetMode.SAVED_HUB) },
                                    onOpenSettings = { viewModel.openSheet(MainSheetMode.SETTINGS) },
                                    onCheckUpdates = {
                                        viewModel.openSheet(MainSheetMode.SETTINGS)
                                        viewModel.checkForUpdates()
                                    },
                                    onClose = { viewModel.setShowMenuSheet(false) }
                                )
                            }
                        }
                    }
                    state.showLayersSheet -> {
                        Surface(
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 10.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                SheetDragHandle()
                                MapLayersSheet(
                                    state = state,
                                    isDark = isDark,
                                    onLayerChange = { viewModel.setMapLayer(it) },
                                    onTrafficToggle = { viewModel.setTrafficOverlayEnabled(it) },
                                    onThemeChange = { viewModel.setThemeMode(it) },
                                    onClose = { viewModel.setShowLayersSheet(false) }
                                )
                            }
                        }
                    }
                    state.showSearchPinsOnMap && state.searchResults.isNotEmpty() -> {
                        Surface(
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 10.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .heightIn(max = (config.screenHeightDp * 0.42f).dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            ) {
                                SheetDragHandle()
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${state.searchResults.size} ${strings.resultsCountLabel} • ${state.searchQuery}",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { viewModel.clearSearchPinsOnMap() },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                    items(state.searchResults, key = { it.id }) { place ->
                                        PlaceRowItem(
                                            place = place,
                                            language = state.language,
                                            distanceUnit = state.distanceUnit,
                                            accentBlue = accentBlue
                                        ) {
                                            viewModel.selectPlace(place)
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        // Google Maps-style clean 2-tab Bottom Bar (Keşfet & Kaydedilenler — NO Settings tab!)
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BottomNavTab(
                                        icon = Icons.Rounded.Explore,
                                        label = strings.exploreTab,
                                        selected = true,
                                        accentBlue = accentBlue,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            when {
                                                !state.hasLocationPermission -> onRequestLocationPermission()
                                                !state.isGpsEnabled -> onOpenLocationSettings()
                                                else -> viewModel.recenterOnUser()
                                            }
                                        }
                                    )
                                    BottomNavTab(
                                        icon = Icons.Rounded.Bookmark,
                                        label = strings.savedTab,
                                        selected = false,
                                        accentBlue = accentBlue,
                                        modifier = Modifier.weight(1f),
                                        onClick = { viewModel.openSheet(MainSheetMode.SAVED_HUB) }
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (!isWideScreen && state.sheetMode == MainSheetMode.ROUTE_PREVIEW) {
                // === 100% GOOGLE MAPS SPLIT ROUTE PREVIEW (TOP HEADER + OPEN FULL-ROUTE MAP + COMPACT BOTTOM ETA) ===
                Surface(
                    shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                ) {
                    Box(modifier = Modifier.statusBarsPadding()) {
                        RoutePreviewTopCard(
                            state = state,
                            isDark = isDark,
                            onEditOrigin = { viewModel.openOriginPicker() },
                            onClearOrigin = { viewModel.clearCustomOrigin() },
                            onSwapOriginDest = { viewModel.swapRouteOriginAndDestination() },
                            onEditDestination = { viewModel.openFreshSearch() },
                            onSelectMode = { m -> viewModel.updateRouteOptions { it.copy(mode = m) } },
                            onToggleTolls = { v -> viewModel.updateRouteOptions { it.copy(avoidTolls = v) } },
                            onToggleHighways = { v -> viewModel.updateRouteOptions { it.copy(avoidHighways = v) } },
                            onToggleFerries = { v -> viewModel.updateRouteOptions { it.copy(avoidFerries = v) } },
                            onSaveRoute = { viewModel.saveCurrentRouteAsFavorite() },
                            onMoveStop = { idx, delta -> viewModel.moveIntermediateStop(idx, delta) },
                            onRemoveStop = { idx -> viewModel.removeIntermediateStop(idx) },
                            onBack = { viewModel.handleBackNavigation() }
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    Column(modifier = Modifier.navigationBarsPadding()) {
                        SheetDragHandle()
                        RoutePreviewBottomCard(
                            state = state,
                            isDark = isDark,
                            onSelectRoute = { viewModel.selectRouteIndex(it) },
                            onStartNavigation = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                startNavWithGpsGuard { viewModel.startActiveNavigation() }
                            }
                        )
                    }
                }
            } else {
                // === WIDE-SCREEN (TABLET / DEX) & PHONE SUB-SCREENS ===
                val isPhoneFullSearch = !isWideScreen && state.sheetMode == MainSheetMode.SEARCH
                val showFloatingControls = isWideScreen

                if (showFloatingControls) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 12.dp, end = 12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            shadowElevation = 4.dp,
                            modifier = Modifier.size(44.dp)
                        ) {
                            IconButton(onClick = { viewModel.setShowLayersSheet(!state.showLayersSheet) }) {
                                Icon(Icons.Rounded.Layers, contentDescription = strings.mapTypeTitle, tint = if (state.showLayersSheet) accentBlue else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            shadowElevation = 4.dp,
                            modifier = Modifier.size(44.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    when {
                                        !state.hasLocationPermission -> onRequestLocationPermission()
                                        !state.isGpsEnabled -> onOpenLocationSettings()
                                        else -> viewModel.recenterOnUser()
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.MyLocation, contentDescription = "GPS", tint = accentBlue, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                if (isWideScreen && state.showLayersSheet) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 14.dp, end = 68.dp)
                            .width(340.dp)
                    ) {
                        MapLayersSheet(
                            state = state,
                            isDark = isDark,
                            onLayerChange = { viewModel.setMapLayer(it) },
                            onTrafficToggle = { viewModel.setTrafficOverlayEnabled(it) },
                            onThemeChange = { viewModel.setThemeMode(it) },
                            onClose = { viewModel.setShowLayersSheet(false) }
                        )
                    }
                }

                val sheetContent: @Composable () -> Unit = {
                    when (state.sheetMode) {
                        MainSheetMode.EXPLORE, MainSheetMode.SEARCH -> {
                            ExploreAndSearchPanel(
                                state = state,
                                recentSearches = recentSearches,
                                savedPlaces = savedPlaces,
                                isDark = isDark,
                                isWideScreen = isWideScreen,
                                sheetDetent = HomeSheetDetent.EXPANDED,
                                onCycleDetent = {},
                                onSearchFocus = { viewModel.openFreshSearch() },
                                onQueryChange = { viewModel.updateSearchQuery(it) },
                                onSubmitSearch = { viewModel.submitSearch() },
                                onShowResultsOnMap = { viewModel.showSearchResultsOnMap() },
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
                                onCloseSearch = { viewModel.closeSearchToExplore() }
                            )
                        }
                        MainSheetMode.PLACE_DETAIL -> {
                            val place = state.selectedPlace
                            if (place != null) {
                                val isFav = savedPlaces.any { it.id == place.id && it.type == "FAVORITE" }
                                PlaceDetailPanel(
                                    place = place,
                                    isFavorite = isFav,
                                    isDark = isDark,
                                    language = state.language,
                                    distanceUnit = state.distanceUnit,
                                    userGps = state.gpsFix,
                                    onDirections = { viewModel.calculateRouteTo(place) },
                                    onStartDirect = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        startNavWithGpsGuard { viewModel.startDirectNavigationTo(place) }
                                    },
                                    onAddStop = { viewModel.addStopToRoute(place) },
                                    onToggleFavorite = { viewModel.toggleFavoritePlace(place) },
                                    onSaveCustomName = { customName -> viewModel.saveCustomNamedPlace(place, customName) },
                                    onSetHome = { viewModel.saveHomeOrWork(place, "HOME") },
                                    onSetWork = { viewModel.saveHomeOrWork(place, "WORK") },
                                    onClose = { viewModel.closePlaceDetail() }
                                )
                            }
                        }
                        MainSheetMode.ROUTE_PREVIEW -> {
                            RoutePreviewPanel(
                                state = state,
                                isDark = isDark,
                                onEditOrigin = { viewModel.openOriginPicker() },
                                onClearOrigin = { viewModel.clearCustomOrigin() },
                                onSwapOriginDest = { viewModel.swapRouteOriginAndDestination() },
                                onEditDestination = { viewModel.openFreshSearch() },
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
                                    startNavWithGpsGuard { viewModel.startActiveNavigation() }
                                },
                                onBack = { viewModel.handleBackNavigation() }
                            )
                        }
                        MainSheetMode.OFFLINE_MAPS -> {
                            OfflineMapsPanel(
                                regions = offlineRegions,
                                isOnline = state.isOnline,
                                language = state.language,
                                onDownload = { spec, ratio -> viewModel.downloadOfflineRegion(spec, ratio) },
                                onDelete = { viewModel.deleteOfflineRegion(it) },
                                onBack = { viewModel.handleBackNavigation() }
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
                                onBack = { viewModel.handleBackNavigation() }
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
                                onBack = { viewModel.handleBackNavigation() }
                            )
                        }
                        MainSheetMode.ACTIVE_NAV -> Unit
                    }
                }

                when {
                    isPhoneFullSearch -> {
                        // Clean full-screen calm search surface (exactly like Google Maps, zero distracting map bleed)
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                                    .imePadding()
                            ) {
                                sheetContent()
                            }
                        }
                    }
                    isWideScreen -> {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                            shadowElevation = 10.dp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .imePadding()
                                .padding(16.dp)
                                .width(404.dp)
                                .heightIn(max = (config.screenHeightDp - 40).dp)
                        ) {
                            sheetContent()
                        }
                    }
                    else -> {
                        // Clean docked bottom sheet (Google Maps style, flush bottom, soft rounded top)
                        Surface(
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 12.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .heightIn(max = (config.screenHeightDp * 0.86f).dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .imePadding()
                            ) {
                                SheetDragHandle()
                                sheetContent()
                            }
                        }
                    }
                }
            }

            // Transient Calm Toast Banner
            AnimatedVisibility(
                visible = state.bannerMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 72.dp, start = 20.dp, end = 20.dp)
            ) {
                state.bannerMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OdaqColors.GraphiteDark,
                        shadowElevation = 6.dp
                    ) {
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

@Composable
private fun SheetDragHandle() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f))
        )
    }
}

@Composable
private fun BottomNavTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accentBlue: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) accentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LocationRationaleCard(
    isDark: Boolean,
    strings: com.odaq.maps.util.UiStrings,
    onDismiss: () -> Unit,
    onAllow: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        shadowElevation = 6.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(OdaqColors.OdaqBlue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.GpsFixed,
                        contentDescription = null,
                        tint = if (isDark) OdaqColors.OdaqBlueLight else OdaqColors.OdaqBlue,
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
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(strings.notNow, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = onAllow,
                    colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(strings.allowLocation, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun GpsOffCard(
    isDark: Boolean,
    strings: com.odaq.maps.util.UiStrings,
    onTurnOn: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        shadowElevation = 6.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(OdaqColors.TrafficOrange.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.LocationOff,
                    contentDescription = null,
                    tint = OdaqColors.TrafficOrange,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.gpsDisabledTitle,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.gpsDisabledBody,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onTurnOn,
                colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                shape = RoundedCornerShape(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(strings.turnOnLocation, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
