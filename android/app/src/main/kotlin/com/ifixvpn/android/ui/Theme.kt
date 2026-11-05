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
    // IF Navy + Electric Blue
    bg = Color(0xFF0B0F1A), surface = Color(0xFF131A2A), surface2 = Color(0xFF1A2236), border = Color(0xFF2A3348),
    text = Color(0xFFEEF2FF), muted = Color(0xFF8B95AB),
    primary = Color(0xFF3B82F6), onPrimary = Color(0xFFFFFFFF),
    success = Color(0xFF22C55E), warn = Color(0xFFF59E0B), error = Color(0xFFEF4444),
)

val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFF4F6FB), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFE8EDF7), border = Color(0xFFD5DCEC),
    text = Color(0xFF0F172A), muted = Color(0xFF5B657A),
    primary = Color(0xFF2563EB), onPrimary = Color(0xFFFFFFFF),
    success = Color(0xFF16A34A), warn = Color(0xFFD97706), error = Color(0xFFDC2626),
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
