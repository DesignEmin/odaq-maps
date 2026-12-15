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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.odaq.maps.data.model.MapThemeMode

object OdaqColors {
    // Authentic ODAQ Brand Palette — zero purple, zero neon
    val OdaqBlue = Color(0xFF1B6EF3)
    val OdaqBluePressed = Color(0xFF1454BE)
    val OdaqBlueRoute = Color(0xFF1F6FEB)
    val OdaqBlueRouteCasing = Color(0xFF0F3B82)

    val Obsidian = Color(0xFF0A0C0F)
    val GraphiteDark = Color(0xFF14181F)
    val GraphiteMid = Color(0xFF1E242E)
    val GraphiteBorder = Color(0xFF2D3644)

    val OffWhite = Color(0xFFF4F6F9)
    val OffWhiteElevated = Color(0xFFFFFFFF)
    val OffWhiteBorder = Color(0xFFD7DEE8)
    val SlateTextLight = Color(0xFF475569)
    val SlateTextDark = Color(0xFF9AA5B4)

    // Traffic indicators (balanced green / orange / red)
    val TrafficGreen = Color(0xFF1E9E5A)
    val TrafficOrange = Color(0xFFE68A1E)
    val TrafficRed = Color(0xFFD93838)
}

private val OdaqDarkColorScheme = darkColorScheme(
    primary = OdaqColors.OdaqBlue,
    onPrimary = Color.White,
    secondary = Color(0xFF3A7EF5),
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

private val OdaqLightColorScheme = lightColorScheme(
    primary = OdaqColors.OdaqBlue,
    onPrimary = Color.White,
    secondary = Color(0xFF1454BE),
    onSecondary = Color.White,
    background = OdaqColors.OffWhite,
    onBackground = OdaqColors.Obsidian,
    surface = OdaqColors.OffWhiteElevated,
    onSurface = OdaqColors.Obsidian,
    surfaceVariant = Color(0xFFE7ECF2),
    onSurfaceVariant = OdaqColors.SlateTextLight,
    outline = OdaqColors.OffWhiteBorder,
    error = OdaqColors.TrafficRed
)

@Composable
fun resolveIsDark(themeMode: MapThemeMode): Boolean {
    return when (themeMode) {
        MapThemeMode.DARK -> true
        MapThemeMode.LIGHT -> false
        MapThemeMode.AUTO -> isSystemInDarkTheme()
    }
}

@Composable
fun OdaqMapsTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) OdaqDarkColorScheme else OdaqLightColorScheme,
        content = content
    )
}

/**
 * Premium ODAQ Liquid Glass container:
 * Crisp frosted depth, vertical specular gradient, and refined 1dp hairline border.
 */
@Composable
fun LiquidGlassPanel(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val bgBrush = if (isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xE81A2029),
                Color(0xDE11151C)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xF0FAFBFC),
                Color(0xE4EEF2F7)
            )
        )
    }
    val borderBrush = if (isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0x38FFFFFF),
                Color(0x14FFFFFF)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xB8FFFFFF),
                Color(0x280F172A)
            )
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush)
            .border(BorderStroke(1.dp, borderBrush), shape),
        content = content
    )
}

/**
 * Geometric ODAQ ring + matte ODAQ Blue core dot brand mark.
 */
@Composable
fun OdaqBrandMark(
    size: Dp = 26.dp,
    isDark: Boolean = true,
    showNorthPointer: Boolean = true,
    modifier: Modifier = Modifier
) {
    val ringColor = if (isDark) OdaqColors.OffWhite else OdaqColors.Obsidian
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val outerR = w * 0.36f
        val strokeW = w * 0.10f

        drawCircle(
            color = ringColor,
            radius = outerR,
            center = Offset(cx, cy),
            style = Stroke(width = strokeW)
        )
        drawCircle(
            color = OdaqColors.OdaqBlue,
            radius = w * 0.16f,
            center = Offset(cx, cy)
        )
        if (showNorthPointer) {
            val pointer = Path().apply {
                moveTo(cx, h * 0.02f)
                lineTo(cx + w * 0.09f, h * 0.16f)
                lineTo(cx - w * 0.09f, h * 0.16f)
                close()
            }
            drawPath(pointer, color = OdaqColors.OdaqBlue)
        }
    }
}
