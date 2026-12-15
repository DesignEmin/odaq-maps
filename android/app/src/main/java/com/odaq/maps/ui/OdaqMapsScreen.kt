package com.odaq.maps.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapOrientationMode
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.map.OdaqMapCanvas
import com.odaq.maps.ui.components.ActiveNavigationHud
import com.odaq.maps.ui.components.ExploreAndSearchPanel
import com.odaq.maps.ui.components.HomeSheetDetent
import com.odaq.maps.ui.components.MapLayersSheet
import com.odaq.maps.ui.components.OfflineMapsPanel
import com.odaq.maps.ui.components.PlaceDetailPanel
import com.odaq.maps.ui.components.PlaceRowItem
import com.odaq.maps.ui.components.RoutePreviewPanel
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
    val accentBlue = if (isDark) OdaqColors.OdaqBlueLight else OdaqColors.OdaqBlue
    val config = LocalConfiguration.current
    val haptic = LocalHapticFeedback.current
    val strings = OdaqStrings.of(state.language)

    val isWideScreen = config.screenWidthDp >= 700
    val isActiveNav = state.activeNav != null && state.sheetMode == MainSheetMode.ACTIVE_NAV
    val activeSearchPins = if (state.showSearchPinsOnMap && !isActiveNav) state.searchResults else emptyList()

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
            } else if (!isWideScreen && state.sheetMode == MainSheetMode.EXPLORE) {
                // === GOOGLE MAPS-GRADE PHONE EXPLORE LAYOUT ===
                // 1. Floating Top Search Bar + Category Pills right over the map (85% unobstructed map!)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 10.dp, start = 12.dp, end = 12.dp)
                        .fillMaxWidth()
                ) {
                    LiquidGlassPanel(
                        isDark = isDark,
                        shape = RoundedCornerShape(28.dp),
                        elevation = 10.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clickable { viewModel.openSheet(MainSheetMode.SEARCH) }
                                .padding(start = 14.dp, end = 6.dp)
                        ) {
                            OdaqBrandMark(size = 22.dp, isDark = isDark)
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
                                    modifier = Modifier.size(38.dp)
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
                            }
                            IconButton(
                                onClick = { viewModel.openSheet(MainSheetMode.SETTINGS) },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Settings,
                                    contentDescription = strings.settings,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(9.dp))

                    // Google Maps-style floating category pills (Restoran, Kafe, Benzinlik, Eczane, Market, Hastane, Otel, Otopark)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PoiCategory.entries.forEach { cat ->
                            val selected = state.activeCategory == cat && state.showSearchPinsOnMap
                            LiquidGlassPanel(
                                isDark = isDark,
                                shape = RoundedCornerShape(18.dp),
                                elevation = 5.dp
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .background(if (selected) OdaqColors.OdaqBlue else Color.Transparent)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (selected) viewModel.clearSearchPinsOnMap()
                                            else viewModel.searchNearbyCategory(cat)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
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
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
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
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }

                // 2. Top-Right Floating Map Controls (Layers Sheet + Compass)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 122.dp, end = 12.dp)
                ) {
                    LiquidGlassPanel(
                        isDark = isDark,
                        shape = CircleShape,
                        elevation = 7.dp
                    ) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.setShowLayersSheet(!state.showLayersSheet)
                            },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Layers,
                                contentDescription = strings.mapTypeTitle,
                                tint = if (state.showLayersSheet || state.mapLayer == MapLayerType.SATELLITE) accentBlue else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    LiquidGlassPanel(
                        isDark = isDark,
                        shape = CircleShape,
                        elevation = 7.dp
                    ) {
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
                                tint = if (state.mapOrientation == MapOrientationMode.HEADING_UP) accentBlue else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }

                // 3. First-Launch Location Permission Rationale Banner (unobtrusive)
                AnimatedVisibility(
                    visible = state.showLocationRationale && !state.hasLocationPermission && !state.showSearchPinsOnMap && !state.showLayersSheet,
                    enter = fadeIn() + slideInVertically { -it / 2 },
                    exit = fadeOut() + slideOutVertically { -it / 2 },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 122.dp, start = 12.dp, end = 66.dp)
                        .fillMaxWidth()
                ) {
                    LocationRationaleCard(
                        isDark = isDark,
                        strings = strings,
                        onDismiss = { viewModel.dismissLocationRationale() },
                        onAllow = onRequestLocationPermission
                    )
                }

                // 4. Bottom-Right Ergonomic Google Maps Action Stack (GPS Recenter + Cobalt Directions FAB)
                if (!state.showSearchPinsOnMap && !state.showLayersSheet) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 14.dp, bottom = 84.dp)
                    ) {
                        LiquidGlassPanel(
                            isDark = isDark,
                            shape = CircleShape,
                            elevation = 8.dp
                        ) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (!state.hasLocationPermission) onRequestLocationPermission()
                                    else viewModel.recenterOnUser()
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.MyLocation,
                                    contentDescription = "GPS",
                                    tint = accentBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        // Signature Google Maps-style Cobalt Directions FAB
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(OdaqColors.OdaqBlue)
                                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val sel = state.selectedPlace
                                    if (sel != null) {
                                        viewModel.calculateRouteTo(sel)
                                    } else {
                                        viewModel.openSheet(MainSheetMode.SEARCH)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Directions,
                                contentDescription = strings.directions,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }

                // 5. Bottom Surface: Map Layers Sheet OR Search Pin Results Sheet OR Slim Google Maps Nav Bar
                when {
                    state.showLayersSheet -> {
                        LiquidGlassPanel(
                            isDark = isDark,
                            shape = RoundedCornerShape(28.dp),
                            elevation = 14.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .fillMaxWidth()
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
                    state.showSearchPinsOnMap && state.searchResults.isNotEmpty() -> {
                        LiquidGlassPanel(
                            isDark = isDark,
                            shape = RoundedCornerShape(28.dp),
                            elevation = 14.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .fillMaxWidth()
                                .heightIn(max = (config.screenHeightDp * 0.42f).dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${state.searchResults.size} ${strings.resultsCountLabel} • ${state.searchQuery}",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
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
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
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
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        // Slim Google Maps-style Bottom Navigation Bar
                        LiquidGlassPanel(
                            isDark = isDark,
                            shape = RoundedCornerShape(24.dp),
                            elevation = 12.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BottomNavTab(
                                    icon = Icons.Rounded.Explore,
                                    label = strings.exploreTab,
                                    selected = true,
                                    accentBlue = accentBlue,
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.recenterOnUser() }
                                )
                                BottomNavTab(
                                    icon = Icons.Rounded.Bookmark,
                                    label = strings.savedTab,
                                    selected = false,
                                    accentBlue = accentBlue,
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.openSheet(MainSheetMode.SAVED_HUB) }
                                )
                                BottomNavTab(
                                    icon = Icons.Rounded.CloudDownload,
                                    label = strings.offlineTab,
                                    selected = false,
                                    accentBlue = accentBlue,
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.openSheet(MainSheetMode.OFFLINE_MAPS) }
                                )
                                BottomNavTab(
                                    icon = Icons.Rounded.Settings,
                                    label = strings.settings,
                                    selected = false,
                                    accentBlue = accentBlue,
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.openSheet(MainSheetMode.SETTINGS) }
                                )
                            }
                        }
                    }
                }
            } else {
                // === WIDE-SCREEN (TABLET / DEX) & PHONE SUB-SCREENS (SEARCH, PLACE_DETAIL, ROUTE, OFFLINE, SAVED, SETTINGS) ===
                val isPhoneTopSearch = !isWideScreen && state.sheetMode == MainSheetMode.SEARCH
                val showFloatingControls = isWideScreen ||
                    state.sheetMode == MainSheetMode.PLACE_DETAIL ||
                    state.sheetMode == MainSheetMode.ROUTE_PREVIEW

                if (showFloatingControls) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 12.dp, end = 12.dp)
                    ) {
                        LiquidGlassPanel(isDark = isDark, shape = CircleShape, elevation = 8.dp) {
                            IconButton(
                                onClick = { viewModel.setShowLayersSheet(!state.showLayersSheet) },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Rounded.Layers, contentDescription = strings.mapTypeTitle, tint = if (state.showLayersSheet) accentBlue else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                            }
                        }
                        LiquidGlassPanel(isDark = isDark, shape = CircleShape, elevation = 8.dp) {
                            IconButton(
                                onClick = {
                                    if (!state.hasLocationPermission) onRequestLocationPermission()
                                    else viewModel.recenterOnUser()
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Rounded.MyLocation, contentDescription = "GPS", tint = accentBlue, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                // Wide-screen layers sheet popup
                if (isWideScreen && state.showLayersSheet) {
                    LiquidGlassPanel(
                        isDark = isDark,
                        shape = RoundedCornerShape(24.dp),
                        elevation = 14.dp,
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

                val panelModifier = when {
                    isWideScreen -> Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(16.dp)
                        .width(404.dp)
                        .heightIn(max = (config.screenHeightDp - 40).dp)
                    isPhoneTopSearch -> Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .fillMaxWidth()
                        .heightIn(max = (config.screenHeightDp * 0.90f).dp)
                    else -> Modifier
                        .align(Alignment.BottomCenter)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .heightIn(max = (config.screenHeightDp * 0.80f).dp)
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
                                sheetDetent = HomeSheetDetent.EXPANDED,
                                onCycleDetent = {},
                                onSearchFocus = { viewModel.openSheet(MainSheetMode.SEARCH) },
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
                                onCloseSearch = {
                                    if (state.isPickingOrigin) {
                                        viewModel.openSheet(MainSheetMode.ROUTE_PREVIEW)
                                    } else {
                                        viewModel.openSheet(MainSheetMode.EXPLORE)
                                    }
                                }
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
                                        viewModel.startDirectNavigationTo(place)
                                    },
                                    onAddStop = { viewModel.addStopToRoute(place) },
                                    onToggleFavorite = { viewModel.toggleFavoritePlace(place) },
                                    onSaveCustomName = { customName -> viewModel.saveCustomNamedPlace(place, customName) },
                                    onSetHome = { viewModel.saveHomeOrWork(place, "HOME") },
                                    onSetWork = { viewModel.saveHomeOrWork(place, "WORK") },
                                    onClose = { viewModel.openSheet(MainSheetMode.EXPLORE) }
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
                                onEditDestination = { viewModel.openSheet(MainSheetMode.SEARCH) },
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
                    .padding(top = 72.dp, start = 20.dp, end = 20.dp)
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
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
                TextButton(onClick = onDismiss) {
                    Text(strings.notNow, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = onAllow,
                    colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(strings.allowLocation, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
