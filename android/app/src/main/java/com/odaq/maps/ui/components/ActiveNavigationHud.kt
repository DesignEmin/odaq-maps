package com.odaq.maps.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.DistanceUnit
import com.odaq.maps.data.model.LaneGuidance
import com.odaq.maps.data.model.LocationState
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapOrientationMode
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.data.model.RouteTrafficFreshness
import com.odaq.maps.data.model.TrafficState
import com.odaq.maps.navigation.NavigationProgressEngine
import com.odaq.maps.ui.ActiveNavState
import com.odaq.maps.ui.theme.LiquidGlassPanel
import com.odaq.maps.ui.theme.OdaqColors
import com.odaq.maps.util.GeoMath
import com.odaq.maps.util.OdaqStrings

/**
 * ODAQ MAPS Active Navigation HUD (Google Maps Driving Layout + PiP Support):
 * - Flush top turn card with road shield & crisp street headline (zero wasted top brand row).
 * - Right-edge compact Google Maps floating tool stack (Compass, Voice, Search Along Route, Overview, 3D).
 * - Prominent bottom-left "Yeniden Ortala" (Recenter) pill whenever user pans away or views overview.
 * - Compact 2-line bottom ETA card with inline traffic/freshness status & quick Exit.
 * - F01/F02/F05/F11 honesty rules strictly preserved.
 */
@Composable
fun ActiveNavigationHud(
    navState: ActiveNavState,
    routes: List<NavigationRoute>,
    selectedRouteIndex: Int,
    trafficState: TrafficState,
    locationState: LocationState = LocationState.RELIABLE,
    gpsSignalLost: Boolean,
    isGpsEnabled: Boolean = true,
    hasLocationPermission: Boolean = true,
    isOnline: Boolean,
    voiceEnabled: Boolean,
    mapLayer: MapLayerType,
    mapOrientation: MapOrientationMode,
    distanceUnit: DistanceUnit,
    isDark: Boolean,
    language: AppLanguage,
    isWideScreen: Boolean,
    isInPipMode: Boolean = false,
    onHudHeightsMeasured: (topPx: Int, bottomPx: Int) -> Unit = { _, _ -> },
    onSelectRoute: (Int) -> Unit,
    onToggleVoice: () -> Unit,
    onToggle2d3d: () -> Unit,
    onToggleOrientation: () -> Unit,
    onRouteOverview: () -> Unit,
    onSearchAlongRoute: (PoiCategory) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit = {},
    onRequestLocationPermission: () -> Unit = {},
    onRecenter: () -> Unit,
    onEndNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = OdaqStrings.of(language)
    val maneuver = navState.nextManeuver ?: navState.currentManeuver
    val afterNext = navState.afterNextManeuver
    val currentRoadName = navState.currentManeuver?.streetName?.takeIf { it.isNotBlank() }
    val cleanTurn = remember(maneuver, navState.route.summary) {
        NavigationProgressEngine.formatCleanTurnDisplay(maneuver, navState.route.summary)
    }
    var showAltPicker by remember { mutableStateOf(false) }
    var showAlongRouteMenu by remember { mutableStateOf(false) }
    var measuredTopPx by remember { mutableIntStateOf(0) }
    var measuredBottomPx by remember { mutableIntStateOf(0) }

    val gpsBlocked = !isGpsEnabled || !hasLocationPermission || locationState == LocationState.COARSE_ONLY
    val isLocationUncertain = gpsSignalLost || locationState == LocationState.WEAK_OR_STALE || locationState == LocationState.WAITING_FIRST_FIX

    // Google Maps Picture-in-Picture mini HUD: live 3D map + crisp top turn strip only
    if (isInPipMode) {
        Box(modifier = modifier.fillMaxSize()) {
            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = RoundedCornerShape(14.dp),
                elevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(6.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(OdaqColors.OdaqBlue),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = maneuverIcon(maneuver?.type ?: 8),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = if (navState.hasArrived) strings.arrived else if (isLocationUncertain) "--" else GeoMath.formatDistance(
                            navState.distanceToNextManeuverMeters,
                            language,
                            distanceUnit
                        ),
                        color = OdaqColors.OffWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = GeoMath.formatDuration(navState.remainingDurationSeconds, language),
                        color = OdaqColors.OdaqBlueLight,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
        return
    }

    Box(modifier = modifier.fillMaxSize()) {
        // TOP CLUSTER (Google Maps style): Flush Turn Banner directly under status bar — max open road visibility!
        Column(
            modifier = Modifier
                .align(if (isWideScreen) Alignment.TopStart else Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .fillMaxWidth(if (isWideScreen) 0.42f else 1f)
                .onGloballyPositioned { coords ->
                    val h = coords.size.height
                    if (h != measuredTopPx) {
                        measuredTopPx = h
                        onHudHeightsMeasured(measuredTopPx, measuredBottomPx)
                    }
                }
        ) {
            // Primary Turn Instruction Banner (Google Maps crisp hierarchy: Turn Icon + Distance + Road Shield + Bold Street)
            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = RoundedCornerShape(22.dp),
                elevation = 12.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Solid ODAQ Cobalt Blue Turn Square
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .background(OdaqColors.OdaqBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = maneuverIcon(maneuver?.type ?: 8),
                                contentDescription = maneuver?.instruction,
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            if (navState.hasArrived) {
                                Text(
                                    text = strings.arrived,
                                    color = OdaqColors.OffWhite,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp
                                )
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (isLocationUncertain) "--" else GeoMath.formatDistance(
                                            navState.distanceToNextManeuverMeters,
                                            language,
                                            distanceUnit
                                        ),
                                        color = OdaqColors.OffWhite,
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-0.6).sp
                                    )
                                    val remainingStops = navState.unvisitedStops.size
                                    if (remainingStops > 0) {
                                        Spacer(Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(OdaqColors.OdaqBlue.copy(alpha = 0.25f))
                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "$remainingStops ${if (language == AppLanguage.TURKISH) "durak" else "stop"}",
                                                color = OdaqColors.OdaqBlueLight,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (!cleanTurn.roadShield.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(OdaqColors.OdaqBlue)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = cleanTurn.roadShield,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Text(
                                    text = cleanTurn.primaryTitle,
                                    color = OdaqColors.OffWhite,
                                    fontSize = 16.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 20.sp
                                )
                            }
                        }

                        // F01: Real Lane Guidance Capsule ONLY when genuine provider lane data exists
                        val lanes = maneuver?.lanes.orEmpty()
                        if (lanes.isNotEmpty() && !navState.hasArrived) {
                            Spacer(Modifier.width(10.dp))
                            LaneGuidanceCapsule(lanes = lanes)
                        } else if (maneuver?.roundaboutExitCount != null) {
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF1F2B40))
                                    .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "${maneuver.roundaboutExitCount}.",
                                    color = OdaqColors.OffWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }

                    // Secondary "Then..." upcoming maneuver preview strictly based on real proximity
                    val stepBetweenMeters = maneuver?.lengthMeters ?: Double.MAX_VALUE
                    val showThenStrip = !navState.hasArrived &&
                        !isLocationUncertain &&
                        afterNext != null &&
                        navState.distanceToNextManeuverMeters <= 450.0 &&
                        stepBetweenMeters <= 600.0
                    if (showThenStrip) {
                        val cleanAfter = NavigationProgressEngine.formatCleanTurnDisplay(afterNext, "")
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color(0x22FFFFFF))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = strings.thenLabel,
                                color = OdaqColors.SlateTextDark,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = maneuverIcon(afterNext.type),
                                contentDescription = afterNext.instruction,
                                tint = OdaqColors.OffWhite,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            val afterLabel = buildString {
                                if (stepBetweenMeters in 15.0..599.0) {
                                    append(GeoMath.formatDistance(stepBetweenMeters, language, distanceUnit))
                                    append(" • ")
                                }
                                append(cleanAfter.primaryTitle)
                            }
                            Text(
                                text = afterLabel,
                                color = OdaqColors.OffWhite,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Secondary Status Chips (GPS Disabled / Coarse-Only / Weak GPS / Recalculating / Offline)
            if (gpsBlocked) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = OdaqColors.GraphiteDark.copy(alpha = 0.96f),
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.GpsOff,
                                contentDescription = null,
                                tint = OdaqColors.TrafficRed,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val title = when {
                                    locationState == LocationState.COARSE_ONLY ->
                                        if (language == AppLanguage.TURKISH) "Yaklaşık Konum — Tam Konum Gerekli" else "Approximate Location — Precise Required"
                                    else ->
                                        if (language == AppLanguage.TURKISH) "Konum Kapalı — Navigasyon Duraklatıldı" else "Location Off — Navigation Paused"
                                }
                                val body = when {
                                    locationState == LocationState.COARSE_ONLY ->
                                        if (language == AppLanguage.TURKISH) "Adım adım yönlendirme için cihaz ayarlarından Tam Konum izni verin." else "Grant Precise Location access for turn-by-turn guidance."
                                    else ->
                                        if (language == AppLanguage.TURKISH) "Devam etmek için cihazın konumunu açın veya navigasyonu bitirin." else "Turn on device location to resume or end navigation."
                                }
                                Text(text = title, color = OdaqColors.OffWhite, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                Text(text = body, color = OdaqColors.SlateTextDark, fontSize = 12.sp)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    if (!hasLocationPermission || locationState == LocationState.COARSE_ONLY) onRequestLocationPermission()
                                    else onOpenLocationSettings()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (!hasLocationPermission || locationState == LocationState.COARSE_ONLY) strings.allowLocation else strings.turnOnLocation,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            OutlinedButton(
                                onClick = onEndNavigation,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(0.75f)
                            ) {
                                Text(
                                    text = strings.endNavigation,
                                    color = OdaqColors.TrafficRed,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            } else if (isLocationUncertain) {
                Spacer(Modifier.height(6.dp))
                val msg = if (locationState == LocationState.WAITING_FIRST_FIX) {
                    if (language == AppLanguage.TURKISH) "GPS konumu bekleniyor…" else "Waiting for GPS lock…"
                } else {
                    strings.gpsSignalLost
                }
                StatusPill(Icons.Rounded.GpsOff, msg, OdaqColors.TrafficRed)
            } else if (navState.isRecalculating) {
                Spacer(Modifier.height(6.dp))
                StatusPill(Icons.Rounded.Refresh, strings.recalculating, OdaqColors.OdaqBlue)
            } else if (!isOnline) {
                Spacer(Modifier.height(6.dp))
                StatusPill(Icons.AutoMirrored.Rounded.AltRoute, strings.trafficOfflineNote, OdaqColors.TrafficOrange)
            }
        }

        // RIGHT-EDGE GOOGLE MAPS FLOATING CONTROL STACK (Compass, Voice, Search Along Route, Route Overview, 3D)
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 122.dp, end = 12.dp)
        ) {
            HudCircleButton(
                icon = Icons.Rounded.Explore,
                contentDescription = if (mapOrientation == MapOrientationMode.NORTH_UP) "Kuzey yukarı" else "Yön yukarı",
                tint = if (mapOrientation == MapOrientationMode.HEADING_UP) OdaqColors.OdaqBlueLight else OdaqColors.OffWhite,
                onClick = onToggleOrientation
            )
            HudCircleButton(
                icon = if (voiceEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                contentDescription = strings.voiceGuidance,
                tint = if (voiceEnabled) OdaqColors.OffWhite else OdaqColors.SlateTextDark,
                onClick = onToggleVoice
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(visible = showAlongRouteMenu, enter = fadeIn(), exit = fadeOut()) {
                    LiquidGlassPanel(
                        isDark = true,
                        highContrastHud = true,
                        shape = RoundedCornerShape(18.dp),
                        elevation = 8.dp
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(8.dp)
                        ) {
                            AlongRouteMiniChip(Icons.Rounded.LocalGasStation, PoiCategory.FUEL, language) {
                                showAlongRouteMenu = false
                                onSearchAlongRoute(PoiCategory.FUEL)
                            }
                            AlongRouteMiniChip(Icons.Rounded.LocalCafe, PoiCategory.CAFE, language) {
                                showAlongRouteMenu = false
                                onSearchAlongRoute(PoiCategory.CAFE)
                            }
                            AlongRouteMiniChip(Icons.Rounded.Restaurant, PoiCategory.RESTAURANT, language) {
                                showAlongRouteMenu = false
                                onSearchAlongRoute(PoiCategory.RESTAURANT)
                            }
                            AlongRouteMiniChip(Icons.Rounded.LocalPharmacy, PoiCategory.PHARMACY, language) {
                                showAlongRouteMenu = false
                                onSearchAlongRoute(PoiCategory.PHARMACY)
                            }
                        }
                    }
                }
                HudCircleButton(
                    icon = Icons.Rounded.Search,
                    contentDescription = strings.alongRoute,
                    tint = if (showAlongRouteMenu) OdaqColors.OdaqBlueLight else OdaqColors.OffWhite,
                    onClick = { showAlongRouteMenu = !showAlongRouteMenu }
                )
            }
            HudCircleButton(
                icon = Icons.Rounded.Map,
                contentDescription = strings.routeOverview,
                tint = if (!navState.followCamera) OdaqColors.OdaqBlueLight else OdaqColors.OffWhite,
                onClick = onRouteOverview
            )
            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = CircleShape,
                elevation = 8.dp
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clickable { onToggle2d3d() }
                        .semantics {
                            contentDescription = if (mapLayer == MapLayerType.VECTOR_3D) strings.layer3d else strings.layer2d
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (mapLayer == MapLayerType.VECTOR_3D) "3D" else "2D",
                        color = if (mapLayer == MapLayerType.VECTOR_3D) OdaqColors.OdaqBlueLight else OdaqColors.OffWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // BOTTOM LEFT: Prominent Google Maps "Yeniden Ortala" pill when panned/overview, OR Speed / Speed Limit badge
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 12.dp, bottom = if (isWideScreen) 108.dp else 102.dp)
        ) {
            if (!navState.followCamera) {
                // Exact Google Maps Recenter pill
                Surface(
                    onClick = onRecenter,
                    shape = RoundedCornerShape(24.dp),
                    color = OdaqColors.Obsidian.copy(alpha = 0.94f),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .height(48.dp)
                        .border(1.5.dp, OdaqColors.OdaqBlueLight.copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Navigation,
                            contentDescription = null,
                            tint = OdaqColors.OdaqBlueLight,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = if (language == AppLanguage.TURKISH) "Yeniden Ortala" else "Re-center",
                            color = OdaqColors.OffWhite,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                val speedText = if (isLocationUncertain || navState.currentSpeedKmh == null) {
                    "--"
                } else {
                    "${GeoMath.formatSpeedValue(navState.currentSpeedKmh, distanceUnit)}"
                }
                val limitVal = navState.speedLimitKmh?.let { GeoMath.formatSpeedValue(it, distanceUnit) }
                val borderCol = if (navState.isSpeedExceeded && !isLocationUncertain) OdaqColors.TrafficRed else Color.Transparent

                LiquidGlassPanel(
                    isDark = true,
                    highContrastHud = true,
                    shape = RoundedCornerShape(26.dp),
                    elevation = 8.dp,
                    modifier = Modifier
                        .width(58.dp)
                        .border(
                            width = if (navState.isSpeedExceeded && !isLocationUncertain) 2.dp else 0.dp,
                            color = borderCol,
                            shape = RoundedCornerShape(26.dp)
                        )
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 7.dp, horizontal = 5.dp)
                    ) {
                        if (limitVal != null) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .border(4.dp, OdaqColors.TrafficRed, CircleShape)
                                    .semantics { contentDescription = "${strings.speedLimit} $limitVal" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$limitVal",
                                    color = OdaqColors.Obsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.5.sp
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                        }
                        Text(
                            text = speedText,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (navState.isSpeedExceeded && !isLocationUncertain) OdaqColors.TrafficRed else OdaqColors.OffWhite
                        )
                        Text(
                            text = GeoMath.speedUnitLabel(language, distanceUnit),
                            fontSize = 9.5.sp,
                            color = OdaqColors.SlateTextDark,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // BOTTOM CENTER (above compact ETA bar): Current Street Pill (hidden when Recenter pill shown)
        if (!isWideScreen && navState.followCamera && !currentRoadName.isNullOrBlank()) {
            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = RoundedCornerShape(14.dp),
                elevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 104.dp, start = 84.dp, end = 84.dp)
            ) {
                Text(
                    text = currentRoadName,
                    color = OdaqColors.OffWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // SLEEK COMPACT GOOGLE MAPS BOTTOM ETA SHEET (measured dynamically for camera padding!)
        Column(
            modifier = Modifier
                .align(if (isWideScreen) Alignment.BottomStart else Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .fillMaxWidth(if (isWideScreen) 0.42f else 1f)
                .onGloballyPositioned { coords ->
                    val h = coords.size.height
                    if (h != measuredBottomPx) {
                        measuredBottomPx = h
                        onHudHeightsMeasured(measuredTopPx, measuredBottomPx)
                    }
                }
        ) {
            AnimatedVisibility(visible = showAltPicker && routes.size > 1, enter = fadeIn(), exit = fadeOut()) {
                LiquidGlassPanel(
                    isDark = true,
                    highContrastHud = true,
                    shape = RoundedCornerShape(20.dp),
                    elevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        routes.forEachIndexed { idx, r ->
                            val selected = idx == selectedRouteIndex
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) OdaqColors.OdaqBlue else Color(0xFF1D283B))
                                    .clickable {
                                        onSelectRoute(idx)
                                        showAltPicker = false
                                    }
                                    .padding(vertical = 9.dp, horizontal = 10.dp)
                            ) {
                                Column {
                                    Text(
                                        text = GeoMath.formatDuration(r.durationSeconds, language),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp
                                    )
                                    Text(
                                        text = GeoMath.formatDistance(r.distanceMeters, language, distanceUnit),
                                        color = if (selected) Color(0xFFE0ECFF) else OdaqColors.SlateTextDark,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = RoundedCornerShape(26.dp),
                elevation = 14.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        // F11: Honest inline traffic/freshness chip next to big ETA (compact 2-line Google Maps height!)
                        val now = System.currentTimeMillis()
                        val routeAgeMs = now - navState.route.fetchedAtMillis
                        val isGenuineLiveTraffic = navState.route.hasLiveTrafficData &&
                            navState.route.trafficFreshness == RouteTrafficFreshness.LIVE &&
                            routeAgeMs < 10 * 60 * 1000L &&
                            isOnline
                        val (chipText, chipColor) = when {
                            isGenuineLiveTraffic && navState.route.trafficDelaySeconds >= 60 ->
                                "+${navState.route.trafficDelaySeconds / 60} ${if (language == AppLanguage.TURKISH) "dk" else "min"}" to OdaqColors.TrafficOrange
                            isGenuineLiveTraffic ->
                                (if (language == AppLanguage.TURKISH) "Canlı" else "Live") to OdaqColors.TrafficGreen
                            navState.route.trafficFreshness == RouteTrafficFreshness.OFFLINE ->
                                (if (language == AppLanguage.TURKISH) "Çevrim dışı" else "Offline") to OdaqColors.TrafficOrange
                            navState.route.hasLiveTrafficData && routeAgeMs >= 10 * 60 * 1000L ->
                                (if (language == AppLanguage.TURKISH) "Eski trafik" else "Stale") to OdaqColors.TrafficOrange
                            else ->
                                (if (language == AppLanguage.TURKISH) "Tahmini" else "Est.") to OdaqColors.SlateTextDark
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = GeoMath.formatDuration(navState.remainingDurationSeconds, language),
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                                color = when {
                                    navState.route.trafficDelaySeconds >= 420 -> OdaqColors.TrafficRed
                                    navState.route.trafficDelaySeconds >= 120 -> OdaqColors.TrafficOrange
                                    isGenuineLiveTraffic -> OdaqColors.TrafficGreen
                                    else -> OdaqColors.OffWhite
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(chipColor.copy(alpha = 0.18f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = chipText,
                                    color = chipColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${GeoMath.formatDistance(navState.remainingDistanceMeters, language, distanceUnit)}  •  ${GeoMath.formatEta(navState.remainingDurationSeconds)} ${strings.arrivalLabel}",
                            fontSize = 14.sp,
                            color = OdaqColors.SlateTextDark,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (routes.size > 1) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (showAltPicker) OdaqColors.OdaqBlue else Color(0xFF1D283B))
                                .border(1.dp, Color(0x2AFFFFFF), CircleShape)
                                .clickable { showAltPicker = !showAltPicker },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                                contentDescription = strings.alternatives,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (navState.hasArrived) OdaqColors.TrafficRed else Color(0xFF1D283B))
                            .border(
                                1.dp,
                                if (navState.hasArrived) Color.Transparent else Color(0x38FFFFFF),
                                CircleShape
                            )
                            .clickable { onEndNavigation() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = strings.endNavigation,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HudCircleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    LiquidGlassPanel(
        isDark = true,
        highContrastHud = true,
        shape = CircleShape,
        elevation = 8.dp
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(21.dp))
        }
    }
}

/**
 * F01: Real multi-direction Lane Guidance Capsule.
 * Renders EVERY direction painted on a shared lane (e.g. straight + right simultaneously)
 * and highlights ONLY activeDirections in ODAQ Cobalt Blue. Never displayed when lanes is empty.
 */
@Composable
private fun LaneGuidanceCapsule(lanes: List<LaneGuidance>) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x88141E30))
            .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(16.dp))
            .padding(horizontal = 8.dp, vertical = 9.dp)
    ) {
        lanes.take(6).forEachIndexed { idx, lane ->
            val dirs = lane.directions.distinct().take(3)
            val activeSet = lane.activeDirections.toSet()
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                // Draw inactive markings first, then active markings on top so active directions pop clearly
                dirs.filter { it !in activeSet }.forEach { dir ->
                    Icon(
                        imageVector = laneDirectionIcon(dir),
                        contentDescription = null,
                        tint = Color(0xFF7B8BA3),
                        modifier = Modifier.size(19.dp)
                    )
                }
                dirs.filter { it in activeSet }.forEach { dir ->
                    Icon(
                        imageVector = laneDirectionIcon(dir),
                        contentDescription = null,
                        tint = OdaqColors.OdaqBlue,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            if (idx < lanes.take(6).lastIndex) {
                Canvas(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .width(1.5.dp)
                        .height(22.dp)
                ) {
                    drawLine(
                        color = Color(0x66FFFFFF),
                        start = Offset(size.width / 2f, 0f),
                        end = Offset(size.width / 2f, size.height),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    )
                }
            }
        }
    }
}

private fun laneDirectionIcon(direction: String): ImageVector = when (direction) {
    "sharp_left" -> Icons.Rounded.TurnSharpLeft
    "left" -> Icons.Rounded.TurnLeft
    "slight_left" -> Icons.Rounded.TurnSlightLeft
    "slight_right" -> Icons.Rounded.TurnSlightRight
    "right" -> Icons.Rounded.TurnRight
    "sharp_right" -> Icons.Rounded.TurnSharpRight
    "uturn_left" -> Icons.Rounded.UTurnLeft
    "uturn_right" -> Icons.Rounded.UTurnRight
    else -> Icons.Rounded.ArrowUpward
}

@Composable
private fun AlongRouteMiniChip(
    icon: ImageVector,
    category: PoiCategory,
    language: AppLanguage,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = OdaqColors.OffWhite, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (language == AppLanguage.TURKISH) category.trLabel else category.enLabel,
            color = OdaqColors.SlateTextDark,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun StatusPill(icon: ImageVector, text: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OdaqColors.GraphiteDark.copy(alpha = 0.92f),
        shadowElevation = 6.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(text = text, color = OdaqColors.OffWhite, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

fun maneuverIcon(valhallaType: Int): ImageVector = when (valhallaType) {
    4, 5, 6 -> Icons.Rounded.Flag
    9, 18, 20 -> Icons.Rounded.TurnSlightRight
    10, 11 -> Icons.Rounded.TurnRight
    12, 13 -> Icons.Rounded.UTurnLeft
    14, 15 -> Icons.Rounded.TurnLeft
    16, 19, 21 -> Icons.Rounded.TurnSlightLeft
    26, 27 -> Icons.Rounded.RoundaboutRight
    else -> Icons.Rounded.Straight
}
