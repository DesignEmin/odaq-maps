package com.odaq.maps.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.map.OdaqMapCanvas
import com.odaq.maps.ui.components.ActiveNavigationHud
import com.odaq.maps.ui.components.ExploreAndSearchPanel
import com.odaq.maps.ui.components.OfflineMapsPanel
import com.odaq.maps.ui.components.PlaceDetailPanel
import com.odaq.maps.ui.components.RoutePreviewPanel
import com.odaq.maps.ui.components.SavedHubPanel
import com.odaq.maps.ui.components.SettingsPanel
import com.odaq.maps.ui.theme.LiquidGlassPanel
import com.odaq.maps.ui.theme.OdaqColors
import com.odaq.maps.ui.theme.OdaqMapsTheme
import com.odaq.maps.ui.theme.resolveIsDark

@Composable
fun OdaqMapsScreen(
    viewModel: OdaqViewModel,
    onVoiceSearchRequest: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val savedPlaces by viewModel.savedPlaces.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val favoriteRoutes by viewModel.favoriteRoutes.collectAsState()
    val tripStats by viewModel.tripStats.collectAsState()
    val offlineRegions by viewModel.offlineRegions.collectAsState()

    val isDark = resolveIsDark(state.themeMode)
    val config = LocalConfiguration.current
    // True tablet / Samsung DeX / landscape foldable wide-screen breakpoint (>= 700dp width)
    val isWideScreen = config.screenWidthDp >= 700

    OdaqMapsTheme(darkTheme = isDark) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Full-bleed MapLibre Native 3D/2D/Satellite Vector Map
            OdaqMapCanvas(
                isDark = isDark,
                mapLayer = state.mapLayer,
                routes = state.routes,
                selectedRouteIndex = state.selectedRouteIndex,
                selectedPlace = state.selectedPlace,
                gpsFix = state.gpsFix,
                incidents = state.trafficState.incidents,
                trafficTileUrl = viewModel.getTrafficFlowTileUrl(),
                cameraCommand = state.cameraCommand,
                onMapLongPress = { lat, lon -> viewModel.onMapLongPress(lat, lon) },
                onViewportChanged = { center, minLat, minLon, maxLat, maxLon ->
                    viewModel.onMapViewportChanged(center, minLat, minLon, maxLat, maxLon)
                },
                onUserDraggedMap = { viewModel.onUserDraggedMap() },
                modifier = Modifier.fillMaxSize()
            )

            // Active Navigation HUD (full focus mode on both phone & tablet)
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
                    isDark = isDark,
                    language = state.language,
                    isWideScreen = isWideScreen,
                    onSelectRoute = { viewModel.selectRouteIndex(it) },
                    onToggleVoice = { viewModel.setVoiceEnabled(!state.voiceEnabled) },
                    onRecenter = { viewModel.recenterOnUser() },
                    onEndNavigation = { viewModel.stopActiveNavigation() }
                )
            } else {
                val isPhoneTopSearch = !isWideScreen && state.sheetMode == MainSheetMode.SEARCH

                // Floating Map Controls (Layer Switcher, Traffic Toggle, Recenter GPS)
                if (!isPhoneTopSearch) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 14.dp, end = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidGlassPanel(isDark = isDark, shape = CircleShape) {
                            IconButton(
                                onClick = {
                                    val next = when (state.mapLayer) {
                                        MapLayerType.VECTOR_3D -> MapLayerType.VECTOR_2D
                                        MapLayerType.VECTOR_2D -> MapLayerType.SATELLITE
                                        MapLayerType.SATELLITE -> MapLayerType.VECTOR_3D
                                    }
                                    viewModel.setMapLayer(next)
                                },
                                modifier = Modifier.size(46.dp)
                            ) {
                                Icon(Icons.Rounded.Layers, contentDescription = "Layers", tint = OdaqColors.OdaqBlue)
                            }
                        }

                        LiquidGlassPanel(isDark = isDark, shape = CircleShape) {
                            IconButton(
                                onClick = { viewModel.setTrafficOverlayEnabled(!state.trafficOverlayEnabled) },
                                modifier = Modifier.size(46.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Traffic,
                                    contentDescription = "Traffic",
                                    tint = if (state.trafficOverlayEnabled) OdaqColors.TrafficGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        LiquidGlassPanel(isDark = isDark, shape = CircleShape) {
                            IconButton(
                                onClick = { viewModel.recenterOnUser() },
                                modifier = Modifier.size(46.dp)
                            ) {
                                Icon(Icons.Rounded.MyLocation, contentDescription = "GPS", tint = OdaqColors.OdaqBlue)
                            }
                        }
                    }
                }

                // Adaptive Container:
                // - Tablet / Foldable / Samsung DeX: Dedicated independent left Liquid Glass rail (400dp)
                // - Phone in SEARCH mode: Top-anchored full-height glass overlay above the keyboard (zero overlap!)
                // - Phone in EXPLORE/PLACE/ROUTE/SETTINGS: Ergonomic bottom sheet lifted cleanly above keyboard via imePadding()
                val panelModifier = when {
                    isWideScreen -> Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(16.dp)
                        .width(400.dp)
                    isPhoneTopSearch -> Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .imePadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .fillMaxWidth()
                    else -> Modifier
                        .align(Alignment.BottomCenter)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .fillMaxWidth()
                }

                LiquidGlassPanel(
                    isDark = isDark,
                    shape = RoundedCornerShape(26.dp),
                    modifier = panelModifier
                ) {
                    when (state.sheetMode) {
                        MainSheetMode.EXPLORE, MainSheetMode.SEARCH -> {
                            ExploreAndSearchPanel(
                                state = state,
                                recentSearches = recentSearches,
                                savedPlaces = savedPlaces,
                                isDark = isDark,
                                onSearchFocus = { viewModel.openSheet(MainSheetMode.SEARCH) },
                                onQueryChange = { viewModel.updateSearchQuery(it) },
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
                                onClearStops = { viewModel.clearIntermediateStops() },
                                onStartNavigation = { viewModel.startActiveNavigation() },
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
                                onTrafficToggle = { viewModel.setTrafficOverlayEnabled(it) },
                                onVoiceToggle = { viewModel.setVoiceEnabled(it) },
                                onSpeedAlertToggle = { viewModel.setSpeedAlertsEnabled(it) },
                                onBatterySaverToggle = { viewModel.setBatterySaverEnabled(it) },
                                onHistoryToggle = { viewModel.setLocationHistoryEnabled(it) },
                                onSaveTomTomKey = { viewModel.saveTomTomApiKey(it) },
                                onCheckUpdates = { viewModel.checkForUpdates() },
                                onInstallUpdate = { viewModel.installAvailableUpdate() },
                                onClearData = { viewModel.clearAllLocalData() },
                                onBack = { viewModel.openSheet(MainSheetMode.EXPLORE) }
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
                    LiquidGlassPanel(isDark = true, shape = RoundedCornerShape(16.dp)) {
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
