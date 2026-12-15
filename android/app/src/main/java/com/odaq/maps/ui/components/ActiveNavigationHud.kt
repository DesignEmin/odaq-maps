package com.odaq.maps.ui.components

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RoundaboutRight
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.LaneGuidance
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.TrafficProviderStatus
import com.odaq.maps.data.model.TrafficState
import com.odaq.maps.ui.ActiveNavState
import com.odaq.maps.ui.theme.LiquidGlassPanel
import com.odaq.maps.ui.theme.OdaqColors
import com.odaq.maps.util.GeoMath
import com.odaq.maps.util.OdaqStrings

/**
 * Distraction-free Active Navigation HUD:
 * - Top: Upcoming turn icon, exact remaining meters, road name, roundabout exit, lane guidance.
 * - Middle: Clear unobstructed view of the 3D map, matte ODAQ Blue route, ODAQ puck & live traffic.
 * - Side controls: Instant speed & speed-limit indicator, mute/unmute, recenter.
 * - Bottom: Remaining duration, distance, ETA, alternative route switcher, and End Navigation.
 */
@Composable
fun ActiveNavigationHud(
    navState: ActiveNavState,
    routes: List<NavigationRoute>,
    selectedRouteIndex: Int,
    trafficState: TrafficState,
    gpsSignalLost: Boolean,
    isOnline: Boolean,
    voiceEnabled: Boolean,
    isDark: Boolean,
    language: AppLanguage,
    isWideScreen: Boolean,
    onSelectRoute: (Int) -> Unit,
    onToggleVoice: () -> Unit,
    onRecenter: () -> Unit,
    onEndNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = OdaqStrings.of(language)
    val maneuver = navState.nextManeuver ?: navState.currentManeuver
    var showAltPicker by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        // TOP SECTION: Upcoming Maneuver + Street Name + Lane Guidance
        Column(
            modifier = Modifier
                .align(if (isWideScreen) Alignment.TopStart else Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .fillMaxWidth(if (isWideScreen) 0.44f else 1f)
        ) {
            LiquidGlassPanel(
                isDark = true, // High-contrast obsidian glass for daylight & night readability
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(OdaqColors.OdaqBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = maneuverIcon(maneuver?.type ?: 8),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (navState.hasArrived) {
                                    strings.arrived
                                } else {
                                    GeoMath.formatDistance(navState.distanceToNextManeuverMeters, language)
                                },
                                color = OdaqColors.OffWhite,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp
                            )
                            Text(
                                text = maneuver?.streetName?.takeIf { it.isNotBlank() }
                                    ?: maneuver?.instruction
                                    ?: navState.route.summary,
                                color = Color(0xFFD5DCE6),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (maneuver?.roundaboutExitCount != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OdaqColors.GraphiteMid)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "${maneuver.roundaboutExitCount}.",
                                    color = OdaqColors.OffWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }

                    // Lane guidance strip when available
                    val lanes = maneuver?.lanes.orEmpty()
                    if (lanes.isNotEmpty() && !navState.hasArrived) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            lanes.forEach { lane ->
                                LaneBadge(lane = lane)
                            }
                        }
                    }
                }
            }

            // Secondary Status Chips (GPS Lost / Recalculating / Offline Traffic Note)
            if (gpsSignalLost) {
                Spacer(Modifier.height(8.dp))
                StatusPill(
                    icon = Icons.Rounded.GpsOff,
                    text = strings.gpsSignalLost,
                    accent = OdaqColors.TrafficRed
                )
            } else if (navState.isRecalculating) {
                Spacer(Modifier.height(8.dp))
                StatusPill(
                    icon = Icons.Rounded.Refresh,
                    text = strings.recalculating,
                    accent = OdaqColors.OdaqBlue
                )
            } else if (!isOnline) {
                Spacer(Modifier.height(8.dp))
                StatusPill(
                    icon = Icons.Rounded.AltRoute,
                    text = strings.trafficOfflineNote,
                    accent = OdaqColors.TrafficOrange
                )
            }
        }

        // RIGHT FLOATING QUICK CONTROLS: Mute & Recenter (minimal, uncluttered)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiquidGlassPanel(isDark = isDark, shape = CircleShape) {
                IconButton(onClick = onToggleVoice, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (voiceEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = strings.voiceGuidance,
                        tint = if (voiceEnabled) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!navState.followCamera) {
                LiquidGlassPanel(isDark = isDark, shape = CircleShape) {
                    IconButton(onClick = onRecenter, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = "Recenter",
                            tint = OdaqColors.OdaqBlue
                        )
                    }
                }
            }
        }

        // BOTTOM LEFT: Speedometer & Speed Limit Pill
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 14.dp, bottom = 108.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val borderCol = if (navState.isSpeedExceeded) OdaqColors.TrafficRed else Color.Transparent
            LiquidGlassPanel(
                isDark = isDark,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.border(
                    width = if (navState.isSpeedExceeded) 2.dp else 0.dp,
                    color = borderCol,
                    shape = RoundedCornerShape(18.dp)
                )
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "${navState.currentSpeedKmh}",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (navState.isSpeedExceeded) OdaqColors.TrafficRed else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "km/s",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (navState.speedLimitKmh != null) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(4.dp, OdaqColors.TrafficRed, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${navState.speedLimitKmh}",
                        color = OdaqColors.Obsidian,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                }
            }
        }

        // BOTTOM SECTION: Remaining Duration, Distance, ETA, Alternatives, End Button
        Column(
            modifier = Modifier
                .align(if (isWideScreen) Alignment.BottomStart else Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .fillMaxWidth(if (isWideScreen) 0.44f else 1f)
        ) {
            if (showAltPicker && routes.size > 1) {
                LiquidGlassPanel(
                    isDark = isDark,
                    shape = RoundedCornerShape(18.dp),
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
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable {
                                        onSelectRoute(idx)
                                        showAltPicker = false
                                    }
                                    .padding(vertical = 8.dp, horizontal = 10.dp)
                            ) {
                                Column {
                                    Text(
                                        text = GeoMath.formatDuration(r.durationSeconds, language),
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = GeoMath.formatDistance(r.distanceMeters, language),
                                        color = if (selected) Color(0xFFE0ECFF) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            LiquidGlassPanel(
                isDark = isDark,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = GeoMath.formatDuration(navState.remainingDurationSeconds, language),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    navState.route.trafficDelaySeconds >= 420 -> OdaqColors.TrafficRed
                                    navState.route.trafficDelaySeconds >= 120 -> OdaqColors.TrafficOrange
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "${GeoMath.formatDistance(navState.remainingDistanceMeters, language)} • ${GeoMath.formatEta(navState.remainingDurationSeconds)}",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (trafficState.status == TrafficProviderStatus.ACTIVE_TOMTOM && trafficState.lastUpdatedMillis != null) {
                            Text(
                                text = "${strings.liveTraffic} • ${GeoMath.formatTimestamp(trafficState.lastUpdatedMillis)}",
                                fontSize = 11.sp,
                                color = OdaqColors.TrafficGreen
                            )
                        }
                    }

                    if (routes.size > 1) {
                        IconButton(
                            onClick = { showAltPicker = !showAltPicker },
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AltRoute,
                                contentDescription = strings.alternatives,
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }

                    Button(
                        onClick = onEndNavigation,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OdaqColors.TrafficRed,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.endNavigation, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LaneBadge(lane: LaneGuidance) {
    val tint = if (lane.isValid) Color.White else Color(0xFF6B7686)
    val bg = if (lane.isValid) OdaqColors.OdaqBlue.copy(alpha = 0.25f) else Color(0x18FFFFFF)
    val dir = lane.directions.firstOrNull() ?: "straight"
    val icon = when (dir) {
        "left" -> Icons.Rounded.TurnLeft
        "right" -> Icons.Rounded.TurnRight
        else -> Icons.Rounded.ArrowUpward
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun StatusPill(icon: ImageVector, text: String, accent: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xE014181F))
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
