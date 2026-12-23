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

/** «پالت الف: آبی» طبق docs/BRAND.md — همان رنگ‌های سایت فروش، آیکون و پنل. */
val DarkPalette = Palette(
    dark = true,
    bg = Color(0xFF0A0D14), surface = Color(0xFF121722), surface2 = Color(0xFF181F2D), border = Color(0xFF232B3B),
    text = Color(0xFFE8ECF4), muted = Color(0xFF9099AD),
    primary = Color(0xFF4F8CFF), onPrimary = Color(0xFF050A14),
    success = Color(0xFF20C77A), warn = Color(0xFFF5B942), error = Color(0xFFFF5C6C),
)

val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFF5F7FC), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFEEF2FA), border = Color(0xFFDBE2EF),
    text = Color(0xFF0E1524), muted = Color(0xFF566079),
    primary = Color(0xFF2F6FE4), onPrimary = Color(0xFFFFFFFF),
    success = Color(0xFF0F9D58), warn = Color(0xFFB7791F), error = Color(0xFFD93A4A),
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
