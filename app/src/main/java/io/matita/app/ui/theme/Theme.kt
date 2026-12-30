// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.matita.core.profile.UiMode
import io.matita.core.settings.AppSettings
import io.matita.core.settings.ThemePref
import io.matita.engine.format.DocFamily

/*
 * Matita: calm, modern, professional. Cool neutral grounds, white surfaces
 * grouped with soft corners, a single cobalt accent for primary actions and
 * selection. Document-family colours appear only as small icon tints.
 */
object Brand {
    val Accent = Color(0xFF3451D1)
    val Text = Color(0xFF3451D1)
    val Sheet = Color(0xFF1B8A57)
    val Slides = Color(0xFFC2541F) // deep enough for white text (4.5:1)
    val Pdf = Color(0xFFD23F3F)
    val Scan = Color(0xFF7A4DD6)
    val Files = Color(0xFF5B6270)
    val Amber = Color(0xFFC98A12)
    /** Tools that are not a document type: neutral square, no hue. */
    val Neutral = Color(0xFF000001)

    fun family(f: DocFamily): Color = when (f) {
        DocFamily.TEXT -> Text
        DocFamily.SPREADSHEET -> Sheet
        DocFamily.PRESENTATION -> Slides
        DocFamily.PDF -> Pdf
        DocFamily.IMAGE -> Scan
        DocFamily.OTHER -> Files
    }
}

private val Light = lightColorScheme(
    primary = Brand.Accent, onPrimary = Color.White,
    primaryContainer = Color(0xFFE2E7FF), onPrimaryContainer = Color(0xFF0F1F66),
    secondary = Color(0xFF575E70), onSecondary = Color.White,
    // Chosen things (chips, tabs, tonal buttons) carry a clear cobalt tint, not a grey.
    secondaryContainer = Color(0xFFE0E6FF), onSecondaryContainer = Color(0xFF142070),
    tertiary = Color(0xFF1B8A57), tertiaryContainer = Color(0xFFD5F2E2), onTertiaryContainer = Color(0xFF0A3D24),
    background = Color(0xFFF6F7F9), onBackground = Color(0xFF15171B),
    surface = Color(0xFFF6F7F9), onSurface = Color(0xFF15171B),
    surfaceVariant = Color(0xFFE9EAEE), onSurfaceVariant = Color(0xFF5A5E67),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF1F2F5),
    surfaceContainer = Color(0xFFEBECF0), surfaceContainerHigh = Color(0xFFE5E6EB), surfaceContainerHighest = Color(0xFFDFE0E6),
    outline = Color(0xFF878B94), outlineVariant = Color(0xFFDDDEE3),
    error = Color(0xFFC62828), errorContainer = Color(0xFFFDE7E7), onErrorContainer = Color(0xFF5F1010),
    // Every role set: nothing falls back to Material's default lilac (snackbars, scrims, tints).
    inverseSurface = Color(0xFF23252B), inverseOnSurface = Color(0xFFF1F2F5), inversePrimary = Color(0xFFAAB8FF),
    surfaceTint = Brand.Accent, surfaceBright = Color.White, surfaceDim = Color(0xFFDCDDE2), scrim = Color.Black,
)

private val Dark = darkColorScheme(
    // Dark: a livelier cobalt, chosen things clearly tinted, cards lifted off the ground.
    primary = Color(0xFF9DAFFF), onPrimary = Color(0xFF09175A),
    primaryContainer = Color(0xFF2B3D9E), onPrimaryContainer = Color(0xFFE4E8FF),
    secondary = Color(0xFFBFC4D2), onSecondary = Color(0xFF282D38),
    secondaryContainer = Color(0xFF263569), onSecondaryContainer = Color(0xFFE1E6FF),
    tertiary = Color(0xFF7FD6A7), tertiaryContainer = Color(0xFF16452D), onTertiaryContainer = Color(0xFFC9F1DA),
    background = Color(0xFF0D0E11), onBackground = Color(0xFFECEDF1),
    surface = Color(0xFF0D0E11), onSurface = Color(0xFFECEDF1),
    surfaceVariant = Color(0xFF25282E), onSurfaceVariant = Color(0xFFB0B4BD),
    surfaceContainerLowest = Color(0xFF1A1C21), surfaceContainerLow = Color(0xFF15171B),
    surfaceContainer = Color(0xFF1E2025), surfaceContainerHigh = Color(0xFF272A30), surfaceContainerHighest = Color(0xFF31343B),
    outline = Color(0xFF737782), outlineVariant = Color(0xFF32353C),
    error = Color(0xFFFF8A80), errorContainer = Color(0xFF5C1A1A), onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE7E8EC), inverseOnSurface = Color(0xFF1B1D22), inversePrimary = Brand.Accent,
    surfaceTint = Color(0xFF9DAFFF), surfaceBright = Color(0xFF2C2F35), surfaceDim = Color(0xFF0D0E11), scrim = Color.Black,
)

/** WCAG AAA-oriented variants: pure black/white text, strong outlines. */
private val LightContrast = Light.copy(
    primary = Color(0xFF0B1F8A), onBackground = Color.Black, onSurface = Color.Black,
    onSurfaceVariant = Color.Black, outline = Color.Black, outlineVariant = Color(0xFF333333),
    background = Color.White, surface = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF2F2F2), surfaceContainerHigh = Color(0xFFEAEAEA),
)
private val DarkContrast = Dark.copy(
    primary = Color(0xFFD6DDFF), onBackground = Color.White, onSurface = Color.White,
    onSurfaceVariant = Color.White, outline = Color.White, outlineVariant = Color(0xFFCCCCCC),
    background = Color.Black, surface = Color.Black, surfaceContainerLow = Color.Black,
    surfaceContainer = Color(0xFF111111), surfaceContainerHigh = Color(0xFF1C1C1C),
)

/** Animation policy for the whole UI (user setting or the system's "remove animations"). */
val LocalReduceMotion = staticCompositionLocalOf { false }
val LocalUiMode = staticCompositionLocalOf { UiMode.BALANCED }
val LocalHighContrast = staticCompositionLocalOf { false }

@Composable
fun MatitaTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemePref.SYSTEM -> isSystemInDarkTheme()
        ThemePref.LIGHT -> false
        ThemePref.DARK -> true
    }
    val scheme: ColorScheme = when {
        settings.highContrast && dark -> DarkContrast
        settings.highContrast -> LightContrast
        dark -> Dark
        else -> Light
    }
    val ctx = LocalContext.current
    val systemNoAnim = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val reduce = settings.reduceMotion ?: systemNoAnim
    // Simple mode starts a little larger; the user's own scale multiplies on top of the system's.
    val modeBoost = if (settings.mode == UiMode.SIMPLE) 1.12f else 1f
    val base = LocalDensity.current
    // At 100 % Android's own (non-linear, Android 14+) text scaling is kept as is. Matita's extra
    // size multiplies it, but never beyond twice the normal size: layouts stay usable.
    val extra = settings.textScale * modeBoost
    val density = if (extra == 1f) base else Density(base.density, (base.fontScale * extra).coerceAtMost(2.0f))
    // Status and navigation bar icons readable on the app's own background, also when the theme is forced.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            // The window behind the first frame matches the theme: no flash of the wrong colour.
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(scheme.background.toArgb()))
        }
    }

    CompositionLocalProvider(
        LocalDensity provides density,
        LocalReduceMotion provides reduce,
        LocalUiMode provides settings.mode,
        LocalHighContrast provides settings.highContrast,
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography(), shapes = shapes, content = content)
    }
}

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** Figtree (SIL OFL 1.1), variable weight, bundled: readable, contemporary and calm. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val Figtree = FontFamily(
    listOf(400, 500, 600, 700, 800).map { w ->
        Font(io.matita.app.R.font.figtree, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

private fun typography(): Typography {
    val t = Typography()
    fun TextStyle.f(weight: FontWeight, tracking: Float = 0f) = copy(fontFamily = Figtree, fontWeight = weight, letterSpacing = tracking.sp)
    return Typography(
        displayLarge = t.displayLarge.f(FontWeight.W700, -1.2f), displayMedium = t.displayMedium.f(FontWeight.W700, -1f),
        displaySmall = t.displaySmall.f(FontWeight.W700, -0.8f),
        headlineLarge = t.headlineLarge.f(FontWeight.W700, -0.6f), headlineMedium = t.headlineMedium.f(FontWeight.W700, -0.4f),
        headlineSmall = t.headlineSmall.f(FontWeight.W600, -0.2f),
        titleLarge = t.titleLarge.f(FontWeight.W600, -0.1f), titleMedium = t.titleMedium.f(FontWeight.W600), titleSmall = t.titleSmall.f(FontWeight.W600),
        bodyLarge = t.bodyLarge.f(FontWeight.W400).copy(lineHeight = 25.sp), bodyMedium = t.bodyMedium.f(FontWeight.W400), bodySmall = t.bodySmall.f(FontWeight.W400),
        labelLarge = t.labelLarge.f(FontWeight.W600), labelMedium = t.labelMedium.f(FontWeight.W500), labelSmall = t.labelSmall.f(FontWeight.W500),
    )
}

