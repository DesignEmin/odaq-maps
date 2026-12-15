package com.odaq.maps.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.odaq.maps.data.model.MapThemeMode
import kotlin.math.cos
import kotlin.math.sin

val LocalOdaqAmoled = staticCompositionLocalOf { false }

object OdaqColors {
    // Authentic ODAQ Brand Palette — cobalt blue, obsidian, deep navy-graphite, off-white
    // Strictly zero purple, zero neon or glowing effects
    val OdaqBlue = Color(0xFF055BFF)
    val OdaqBlueLight = Color(0xFF5398FF)
    val OdaqBlueSoft = Color(0xFF1B6EF3)
    val OdaqBluePressed = Color(0xFF0446C8)
    val OdaqBlueRoute = Color(0xFF0B63F6)
    val OdaqBlueRouteCasing = Color(0xFF082E78)

    val PureBlack = Color(0xFF000000)
    val Obsidian = Color(0xFF0B1018)
    val GraphiteDark = Color(0xFF131B29)
    val GraphiteMid = Color(0xFF1E293D)
    val GraphiteBorder = Color(0xFF34445F)

    val AmoledSurface = Color(0xFF090C11)
    val AmoledVariant = Color(0xFF161C27)
    val AmoledBorder = Color(0xFF2B364A)

    val OffWhite = Color(0xFFF4F6FA)
    val OffWhiteElevated = Color(0xFFFFFFFF)
    val OffWhiteVariant = Color(0xFFE9EEF5)
    val OffWhiteBorder = Color(0xFFD2DBE6)
    val SlateTextLight = Color(0xFF475569)
    val SlateTextDark = Color(0xFFBCC9DC)

    // Traffic indicators (balanced green / orange / red)
    val TrafficGreen = Color(0xFF18B567)
    val TrafficOrange = Color(0xFFEF921E)
    val TrafficRed = Color(0xFFE03E3E)
}

private val OdaqDarkColorScheme = darkColorScheme(
    primary = OdaqColors.OdaqBlueLight,
    onPrimary = Color.White,
    secondary = OdaqColors.OdaqBlueSoft,
    onSecondary = Color.White,
    background = OdaqColors.Obsidian,
    onBackground = OdaqColors.OffWhite,
    surface = OdaqColors.GraphiteDark,
    onSurface = OdaqColors.OffWhite,
    surfaceVariant = OdaqColors.GraphiteMid,
    onSurfaceVariant = OdaqColors.SlateTextDark,
    outline = OdaqColors.GraphiteBorder,
    error = OdaqColors.TrafficRed
)

private val OdaqAmoledColorScheme = darkColorScheme(
    primary = OdaqColors.OdaqBlueLight,
    onPrimary = Color.White,
    secondary = OdaqColors.OdaqBlueSoft,
    onSecondary = Color.White,
    background = OdaqColors.PureBlack,
    onBackground = OdaqColors.OffWhite,
    surface = OdaqColors.AmoledSurface,
    onSurface = OdaqColors.OffWhite,
    surfaceVariant = OdaqColors.AmoledVariant,
    onSurfaceVariant = OdaqColors.SlateTextDark,
    outline = OdaqColors.AmoledBorder,
    error = OdaqColors.TrafficRed
)

private val OdaqLightColorScheme = lightColorScheme(
    primary = OdaqColors.OdaqBlue,
    onPrimary = Color.White,
    secondary = OdaqColors.OdaqBluePressed,
    onSecondary = Color.White,
    background = OdaqColors.OffWhite,
    onBackground = OdaqColors.Obsidian,
    surface = OdaqColors.OffWhiteElevated,
    onSurface = OdaqColors.Obsidian,
    surfaceVariant = OdaqColors.OffWhiteVariant,
    onSurfaceVariant = OdaqColors.SlateTextLight,
    outline = OdaqColors.OffWhiteBorder,
    error = OdaqColors.TrafficRed
)

@Composable
fun resolveIsDark(themeMode: MapThemeMode): Boolean {
    return when (themeMode) {
        MapThemeMode.DARK, MapThemeMode.AMOLED -> true
        MapThemeMode.LIGHT -> false
        MapThemeMode.AUTO -> isSystemInDarkTheme()
    }
}

fun resolveIsAmoled(themeMode: MapThemeMode): Boolean = themeMode == MapThemeMode.AMOLED

@Composable
fun OdaqMapsTheme(
    darkTheme: Boolean,
    amoled: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = when {
        darkTheme && amoled -> OdaqAmoledColorScheme
        darkTheme -> OdaqDarkColorScheme
        else -> OdaqLightColorScheme
    }
    CompositionLocalProvider(LocalOdaqAmoled provides (darkTheme && amoled)) {
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides scheme.onSurface,
                content = content
            )
        }
    }
}

/**
 * Premium ODAQ Liquid Glass 2.0 Surface:
 * - Controlled high-readability frosted opacity (90-96%) so map labels behind panels NEVER bleed through.
 * - Multi-stop vertical depth gradient + crisp 1dp top-lit specular hairline border + natural ambient shadow.
 * - Explicitly provides LocalContentColor so dark/AMOLED text and icons are always high contrast.
 */
@Composable
fun LiquidGlassPanel(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    elevation: Dp = 10.dp,
    highContrastHud: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val isAmoled = LocalOdaqAmoled.current

    val bgBrush = when {
        isDark && isAmoled -> Brush.verticalGradient(
            colors = listOf(
                Color(0xF70C1017),
                Color(0xFA020306)
            )
        )
        isDark && highContrastHud -> Brush.verticalGradient(
            colors = listOf(
                Color(0xF5162032),
                Color(0xF50E1522)
            )
        )
        isDark -> Brush.verticalGradient(
            colors = listOf(
                Color(0xF4182235),
                Color(0xF2101725)
            )
        )
        else -> Brush.verticalGradient(
            colors = listOf(
                Color(0xF7FFFFFF),
                Color(0xF2F1F4F9)
            )
        )
    }

    val borderBrush = when {
        isDark && isAmoled -> Brush.verticalGradient(
            colors = listOf(
                Color(0x22FFFFFF),
                Color(0x0DFFFFFF)
            )
        )
        isDark -> Brush.verticalGradient(
            colors = listOf(
                Color(0x24FFFFFF),
                Color(0x0EFFFFFF)
            )
        )
        else -> Brush.verticalGradient(
            colors = listOf(
                Color(0xB8FFFFFF),
                Color(0x160F172A)
            )
        )
    }

    val shadowColor = if (isDark) Color(0x66000000) else Color(0x220F172A)
    val panelContentColor = if (isDark) OdaqColors.OffWhite else OdaqColors.Obsidian

    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides panelContentColor) {
        Box(
            modifier = modifier
                .shadow(
                    elevation = elevation,
                    shape = shape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                )
                .clip(shape)
                .background(bgBrush)
                .border(BorderStroke(0.75.dp, borderBrush), shape),
            content = content
        )
    }
}

/**
 * Authentic ODAQ Brand Mark:
 * Precision open circular ring (gap at 4:30 o'clock) nestled around the signature ODAQ cobalt blue dot.
 * Matches the approved ODAQ MAPS app icon and navigation bar mark.
 */
@Composable
fun OdaqBrandMark(
    size: Dp = 26.dp,
    isDark: Boolean = true,
    showNorthPointer: Boolean = false,
    modifier: Modifier = Modifier
) {
    val ringColor = if (isDark) OdaqColors.OffWhite else OdaqColors.Obsidian
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val radius = w * 0.34f
        val strokeW = w * 0.13f

        // Open circular ring: starts at 78 deg, sweeps 294 deg clockwise to 12 deg (gap centered at 45 deg)
        drawArc(
            color = ringColor,
            startAngle = 78f,
            sweepAngle = 294f,
            useCenter = false,
            topLeft = Offset(cx - radius, cy - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )

        // Signature matte ODAQ cobalt blue dot nestled in the bottom-right gap (45 deg)
        val rad45 = Math.toRadians(45.0)
        val dotX = cx + (radius * cos(rad45)).toFloat()
        val dotY = cy + (radius * sin(rad45)).toFloat()
        drawCircle(
            color = OdaqColors.OdaqBlue,
            radius = w * 0.105f,
            center = Offset(dotX, dotY)
        )
    }
}
