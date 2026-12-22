package com.ifixvpn.android.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import com.ifixvpn.android.R

enum class ThemeMode(val key: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark");
    companion object { fun from(k: String) = entries.firstOrNull { it.key == k } ?: SYSTEM }
}

@Immutable
data class Palette(
    val dark: Boolean,
    val bg: Color, val surface: Color, val surface2: Color, val border: Color,
    val text: Color, val muted: Color,
    val primary: Color, val onPrimary: Color,
    val success: Color, val warn: Color, val error: Color,
)

val DarkPalette = Palette(
    dark = true,
    // Veilora-inspired: deep violet night + soft purple glow (original IFIX palette)
    bg = Color(0xFF07060E), surface = Color(0xFF12101C), surface2 = Color(0xFF1B1729), border = Color(0xFF2E2942),
    text = Color(0xFFF3F0FF), muted = Color(0xFF9B93B5),
    primary = Color(0xFFA78BFA), onPrimary = Color(0xFF140F24),
    success = Color(0xFF34D399), warn = Color(0xFFFBBF24), error = Color(0xFFF87171),
)

val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFF6F3FF), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFEDE7FF), border = Color(0xFFD8D0F0),
    text = Color(0xFF1A1430), muted = Color(0xFF6B6288),
    primary = Color(0xFF7C3AED), onPrimary = Color(0xFFFFFFFF),
    success = Color(0xFF059669), warn = Color(0xFFD97706), error = Color(0xFFDC2626),
)

val LocalPalette = staticCompositionLocalOf { DarkPalette }

object Ix {
    val c: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
}

/** Vazirmatn (SIL OFL 1.1), bundled in res/font. */
val Vazir = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private fun vazirTypography(): Typography {
    val d = Typography()
    return d.copy(
        displayLarge = d.displayLarge.copy(fontFamily = Vazir), displayMedium = d.displayMedium.copy(fontFamily = Vazir),
        displaySmall = d.displaySmall.copy(fontFamily = Vazir), headlineLarge = d.headlineLarge.copy(fontFamily = Vazir),
        headlineMedium = d.headlineMedium.copy(fontFamily = Vazir), headlineSmall = d.headlineSmall.copy(fontFamily = Vazir),
        titleLarge = d.titleLarge.copy(fontFamily = Vazir), titleMedium = d.titleMedium.copy(fontFamily = Vazir),
        titleSmall = d.titleSmall.copy(fontFamily = Vazir), bodyLarge = d.bodyLarge.copy(fontFamily = Vazir),
        bodyMedium = d.bodyMedium.copy(fontFamily = Vazir), bodySmall = d.bodySmall.copy(fontFamily = Vazir),
        labelLarge = d.labelLarge.copy(fontFamily = Vazir), labelMedium = d.labelMedium.copy(fontFamily = Vazir),
        labelSmall = d.labelSmall.copy(fontFamily = Vazir),
    )
}

/** RTL, Vazirmatn, light/dark/system. */
@Composable
fun IfixTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val p = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) darkColorScheme(
        background = p.bg, surface = p.surface, surfaceVariant = p.surface2, primary = p.primary, onPrimary = p.onPrimary,
        onBackground = p.text, onSurface = p.text, error = p.error, outline = p.border,
    ) else lightColorScheme(
        background = p.bg, surface = p.surface, surfaceVariant = p.surface2, primary = p.primary, onPrimary = p.onPrimary,
        onBackground = p.text, onSurface = p.text, error = p.error, outline = p.border,
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val w = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION") run { w.statusBarColor = p.bg.toArgb(); w.navigationBarColor = p.bg.toArgb() }
            val ctl = WindowCompat.getInsetsController(w, view)
            ctl.isAppearanceLightStatusBars = !dark
            ctl.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = vazirTypography(), content = content)
    }
}
