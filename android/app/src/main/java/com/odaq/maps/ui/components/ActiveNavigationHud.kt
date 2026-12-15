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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AltRoute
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.DistanceUnit
import com.odaq.maps.data.model.LaneGuidance
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapOrientationMode
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.data.model.TrafficProviderStatus
import com.odaq.maps.data.model.TrafficState
import com.odaq.maps.ui.ActiveNavState
import com.odaq.maps.ui.theme.LiquidGlassPanel
import com.odaq.maps.ui.theme.OdaqBrandMark
import com.odaq.maps.ui.theme.OdaqColors
import com.odaq.maps.util.GeoMath
import com.odaq.maps.util.OdaqStrings

/**
 * ODAQ MAPS 2.0 Active Navigation HUD — faithfully engineered from the approved ODAQ navigation design:
 * - Top Brand & Quick Bar: ODAQ mark + "odaq Maps" on left; Mute, Route Overview, Settings on right.
 * - Top Turn Banner: Matte ODAQ Cobalt Blue turn box, bold remaining distance + "sonra", road name,
 *   and right-hand Lane Guidance capsule with dashed lane separators & cobalt active lane.
 * - Center Map: Unobstructed 3D navigation with matte ODAQ Cobalt Blue route & live traffic.
 * - Floating Road Name Pill above bottom sheet, stacked Speed Limit + Speedometer capsule on bottom-left,
 *   compact Orientation/Recenter + 3D/2D + Along-Route Search controls on bottom-right.
 * - Bottom Sheet: Drag handle, bold remaining duration, distance & ETA, circular Alternatives & End buttons.
 */
@Composable
fun ActiveNavigationHud(
    navState: ActiveNavState,
    routes: List<NavigationRoute>,
    selectedRouteIndex: Int,
    trafficState: TrafficState,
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
    var showAltPicker by remember { mutableStateOf(false) }
    var showAlongRouteMenu by remember { mutableStateOf(false) }
    val gpsBlocked = !isGpsEnabled || !hasLocationPermission

    Box(modifier = modifier.fillMaxSize()) {
        // TOP CLUSTER: Header Bar + Turn Banner + Status Chips
        Column(
            modifier = Modifier
                .align(if (isWideScreen) Alignment.TopStart else Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .fillMaxWidth(if (isWideScreen) 0.42f else 1f)
        ) {
            // Top bar: ODAQ mark + odaq Maps | Audio, Route Overview
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 4.dp)
            ) {
                LiquidGlassPanel(
                    isDark = true,
                    highContrastHud = true,
                    shape = RoundedCornerShape(20.dp),
                    elevation = 4.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        OdaqBrandMark(size = 20.dp, isDark = true)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "odaq Maps",
                            color = OdaqColors.OffWhite,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.2).sp
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HudCircleButton(
                        icon = if (voiceEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = strings.voiceGuidance,
                        tint = if (voiceEnabled) OdaqColors.OffWhite else OdaqColors.SlateTextDark,
                        onClick = onToggleVoice
                    )
                    HudCircleButton(
                        icon = Icons.Rounded.Map,
                        contentDescription = strings.routeOverview,
                        tint = OdaqColors.OffWhite,
                        onClick = onRouteOverview
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Primary Turn Instruction Banner (High-Contrast Deep Navy Liquid Glass)
            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = RoundedCornerShape(26.dp),
                elevation = 12.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Solid ODAQ Cobalt Blue Rounded Turn Square
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(OdaqColors.OdaqBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = maneuverIcon(maneuver?.type ?: 8),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        // Remaining distance + "sonra" + road/turn instruction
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
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = GeoMath.formatDistance(
                                            navState.distanceToNextManeuverMeters,
                                            language,
                                            distanceUnit
                                        ),
                                        color = OdaqColors.OffWhite,
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.6).sp
                                    )
                                    if (language == AppLanguage.TURKISH) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = strings.afterLabel,
                                            color = OdaqColors.SlateTextDark,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(bottom = 3.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = maneuver?.instruction?.takeIf { it.isNotBlank() }
                                    ?: maneuver?.streetName?.takeIf { it.isNotBlank() }
                                    ?: navState.route.summary,
                                color = Color(0xFFD6DFEE),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 18.sp
                            )
                        }

                        // Right-side Lane Guidance Capsule (when real lane data is available) or Roundabout Exit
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

                    // Secondary "Then..." upcoming maneuver preview strip when close
                    if (!navState.hasArrived && afterNext != null && navState.distanceToNextManeuverMeters < 600.0) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x22FFFFFF))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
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
                                contentDescription = null,
                                tint = OdaqColors.OffWhite,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = afterNext.streetName.ifBlank { afterNext.instruction },
                                color = OdaqColors.OffWhite,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Secondary Status Chips (GPS Disabled Pause Card / Weak GPS / Recalculating)
            if (gpsBlocked) {
                Spacer(Modifier.height(10.dp))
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
                                Text(
                                    text = if (language == AppLanguage.TURKISH) "Konum Kapalı — Navigasyon Duraklatıldı" else "Location Off — Navigation Paused",
                                    color = OdaqColors.OffWhite,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (language == AppLanguage.TURKISH) "Devam etmek için cihazın konumunu açın veya navigasyonu bitirin." else "Turn on device location to resume or end navigation.",
                                    color = OdaqColors.SlateTextDark,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    if (!hasLocationPermission) onRequestLocationPermission()
                                    else onOpenLocationSettings()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (!hasLocationPermission) strings.allowLocation else strings.turnOnLocation,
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
            } else if (gpsSignalLost) {
                Spacer(Modifier.height(8.dp))
                StatusPill(Icons.Rounded.GpsOff, strings.gpsSignalLost, OdaqColors.TrafficRed)
            } else if (navState.isRecalculating) {
                Spacer(Modifier.height(8.dp))
                StatusPill(Icons.Rounded.Refresh, strings.recalculating, OdaqColors.OdaqBlue)
            } else if (!isOnline) {
                Spacer(Modifier.height(8.dp))
                StatusPill(Icons.Rounded.AltRoute, strings.trafficOfflineNote, OdaqColors.TrafficOrange)
            }
        }

        // BOTTOM LEFT: Unified Vertical Speed Capsule (Speed Limit Circle + Instant Speed)
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 14.dp, bottom = if (isWideScreen) 130.dp else 124.dp)
        ) {
            val speedVal = GeoMath.formatSpeedValue(navState.currentSpeedKmh, distanceUnit)
            val limitVal = navState.speedLimitKmh?.let { GeoMath.formatSpeedValue(it, distanceUnit) }
            val borderCol = if (navState.isSpeedExceeded) OdaqColors.TrafficRed else Color.Transparent

            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = RoundedCornerShape(28.dp),
                elevation = 8.dp,
                modifier = Modifier
                    .width(60.dp)
                    .border(
                        width = if (navState.isSpeedExceeded) 2.dp else 0.dp,
                        color = borderCol,
                        shape = RoundedCornerShape(28.dp)
                    )
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp, horizontal = 6.dp)
                ) {
                    if (limitVal != null) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(4.dp, OdaqColors.TrafficRed, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$limitVal",
                                color = OdaqColors.Obsidian,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = "$speedVal",
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (navState.isSpeedExceeded) OdaqColors.TrafficRed else OdaqColors.OffWhite
                    )
                    Text(
                        text = GeoMath.speedUnitLabel(language, distanceUnit),
                        fontSize = 10.sp,
                        color = OdaqColors.SlateTextDark,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // BOTTOM CENTER (above bottom sheet): Floating Current Road Name Pill
        if (!isWideScreen && !currentRoadName.isNullOrBlank()) {
            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = RoundedCornerShape(14.dp),
                elevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 126.dp, start = 88.dp, end = 88.dp)
            ) {
                Text(
                    text = currentRoadName,
                    color = OdaqColors.OffWhite,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        // BOTTOM RIGHT: Compact Circular Controls (Orientation/Recenter, 3D/2D, Along-Route Search)
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 14.dp, bottom = 124.dp)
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
                icon = Icons.Rounded.LocalGasStation,
                contentDescription = strings.alongRoute,
                tint = if (showAlongRouteMenu) OdaqColors.OdaqBlue else OdaqColors.OffWhite,
                onClick = { showAlongRouteMenu = !showAlongRouteMenu }
            )

            HudCircleButton(
                icon = if (navState.followCamera) Icons.Rounded.Explore else Icons.Rounded.MyLocation,
                contentDescription = "Orientation",
                tint = if (!navState.followCamera || mapOrientation == MapOrientationMode.HEADING_UP) OdaqColors.OdaqBlue else OdaqColors.OffWhite,
                onClick = {
                    if (!navState.followCamera) onRecenter() else onToggleOrientation()
                }
            )

            LiquidGlassPanel(
                isDark = true,
                highContrastHud = true,
                shape = CircleShape,
                elevation = 8.dp
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clickable { onToggle2d3d() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (mapLayer == MapLayerType.VECTOR_3D) "3D" else "2D",
                        color = if (mapLayer == MapLayerType.VECTOR_3D) OdaqColors.OdaqBlue else OdaqColors.OffWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // BOTTOM NAVIGATION SHEET: Drag Handle, Remaining Time/Distance/ETA, Alternatives, End (X)
        Column(
            modifier = Modifier
                .align(if (isWideScreen) Alignment.BottomStart else Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .fillMaxWidth(if (isWideScreen) 0.42f else 1f)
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
                shape = RoundedCornerShape(28.dp),
                elevation = 14.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 14.dp)
                ) {
                    // Centered subtle drag handle matching approved reference
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x45FFFFFF))
                    )
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = GeoMath.formatDuration(navState.remainingDurationSeconds, language),
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.5).sp,
                                    color = when {
                                        navState.route.trafficDelaySeconds >= 420 -> OdaqColors.TrafficRed
                                        navState.route.trafficDelaySeconds >= 120 -> OdaqColors.TrafficOrange
                                        else -> OdaqColors.OffWhite
                                    }
                                )
                                if (navState.route.trafficDelaySeconds >= 60) {
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(OdaqColors.TrafficOrange.copy(alpha = 0.22f))
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "+${navState.route.trafficDelaySeconds / 60} dk",
                                            color = OdaqColors.TrafficOrange,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "${GeoMath.formatDistance(navState.remainingDistanceMeters, language, distanceUnit)}  •  ${GeoMath.formatEta(navState.remainingDurationSeconds)} ${strings.arrivalLabel}",
                                fontSize = 14.sp,
                                color = OdaqColors.SlateTextDark,
                                fontWeight = FontWeight.Medium
                            )
                            if (trafficState.status == TrafficProviderStatus.ACTIVE_TOMTOM && trafficState.lastUpdatedMillis != null) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${strings.liveTraffic} • ${GeoMath.formatTimestamp(trafficState.lastUpdatedMillis)}",
                                    fontSize = 11.sp,
                                    color = OdaqColors.TrafficGreen,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        // Circular Alternative Routes Button
                        if (routes.size > 1) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(if (showAltPicker) OdaqColors.OdaqBlue else Color(0xFF1D283B))
                                    .border(1.dp, Color(0x2AFFFFFF), CircleShape)
                                    .clickable { showAltPicker = !showAltPicker },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AltRoute,
                                    contentDescription = strings.alternatives,
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                        }

                        // Circular End Navigation (X) Button matching approved reference
                        Box(
                            modifier = Modifier
                                .size(46.dp)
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
        IconButton(onClick = onClick, modifier = Modifier.size(42.dp)) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Lane Guidance Capsule matching ODAQ_MAPS_Navigation.png (↑ | ↑ | ↱ with dashed dividers & cobalt active lane).
 */
@Composable
private fun LaneGuidanceCapsule(lanes: List<LaneGuidance>) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x88141E30))
            .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(16.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        lanes.take(4).forEachIndexed { idx, lane ->
            val tint = if (lane.isValid) OdaqColors.OdaqBlue else Color(0xFF8C9BB0)
            val dir = lane.directions.firstOrNull() ?: "straight"
            val icon = when (dir) {
                "left" -> Icons.Rounded.TurnLeft
                "right" -> Icons.Rounded.TurnRight
                else -> Icons.Rounded.ArrowUpward
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            if (idx < lanes.take(4).lastIndex) {
                Canvas(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .width(1.dp)
                        .height(22.dp)
                ) {
                    drawLine(
                        color = Color(0x48FFFFFF),
                        start = Offset(0f, 0f),
                        end = Offset(0f, size.height),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    )
                }
            }
        }
    }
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
            .background(Color(0xFF1C273A))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Icon(icon, contentDescription = null, tint = OdaqColors.OdaqBlue, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (language == AppLanguage.TURKISH) category.trLabel else category.enLabel,
            color = OdaqColors.OffWhite,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun StatusPill(icon: ImageVector, text: String, accent: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xEB101724))
            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text = text, color = OdaqColors.OffWhite, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

private fun maneuverIcon(type: Int): ImageVector = when (type) {
    4, 5, 6 -> Icons.Rounded.Flag
    9, 18, 20 -> Icons.Rounded.TurnSlightRight
    10, 11, 23 -> Icons.Rounded.TurnRight
    12, 13 -> Icons.Rounded.UTurnLeft
    14, 15, 24 -> Icons.Rounded.TurnLeft
    16, 19, 21 -> Icons.Rounded.TurnSlightLeft
    26, 27 -> Icons.Rounded.RoundaboutRight
    else -> Icons.Rounded.Straight
}
