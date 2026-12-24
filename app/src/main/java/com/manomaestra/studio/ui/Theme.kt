package com.manomaestra.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.manomaestra.studio.R

object Tone {
    val Ink = Color(0xFF0E0F19)
    val Panel = Color(0xFF181A28)
    val PanelHi = Color(0xFF242739)
    val Line = Color(0xFF353951)
    val Coral = Color(0xFFFF6B4A)
    val Mint = Color(0xFF3EE0B5)
    val Violet = Color(0xFF9B8CFF)
    val Sun = Color(0xFFFFC93C)
    val Cloud = Color(0xFFF4F3FB)
    val Muted = Color(0xFF9DA3BC)
}

private val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_bold, FontWeight.Bold)
)

@Composable
fun StudioTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Tone.Coral,
        onPrimary = Color.White,
        secondary = Tone.Mint,
        onSecondary = Tone.Ink,
        tertiary = Tone.Violet,
        background = Tone.Ink,
        onBackground = Tone.Cloud,
        surface = Tone.Panel,
        onSurface = Tone.Cloud,
        surfaceVariant = Tone.PanelHi,
        onSurfaceVariant = Tone.Muted,
        surfaceContainer = Tone.Panel,
        surfaceContainerHigh = Tone.PanelHi,
        surfaceContainerHighest = Tone.PanelHi,
        surfaceContainerLow = Tone.Panel,
        outline = Tone.Line
    )
    val base = Typography()
    val typography = Typography(
        headlineMedium = base.headlineMedium.copy(fontFamily = Poppins, fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontFamily = Poppins, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontFamily = Poppins, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontFamily = Poppins, fontWeight = FontWeight.Medium),
        titleSmall = base.titleSmall.copy(fontFamily = Poppins, fontWeight = FontWeight.Medium),
        bodyLarge = base.bodyLarge.copy(fontFamily = Poppins),
        bodyMedium = base.bodyMedium.copy(fontFamily = Poppins),
        bodySmall = base.bodySmall.copy(fontFamily = Poppins),
        labelLarge = base.labelLarge.copy(fontFamily = Poppins, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.copy(fontFamily = Poppins),
        labelSmall = base.labelSmall.copy(fontFamily = Poppins)
    )
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
