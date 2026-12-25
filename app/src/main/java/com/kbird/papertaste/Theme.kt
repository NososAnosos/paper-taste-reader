package com.kbird.papertaste

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// ---------- Typefaces ----------
// Spectral (Production Type, SIL OFL 1.1) — designed for long-form digital reading.
val SpectralFamily = FontFamily(
    Font(R.font.spectral_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.spectral_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.spectral_medium, FontWeight.Medium, FontStyle.Normal),
    Font(R.font.spectral_semibold, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.spectral_semibold, FontWeight.Bold, FontStyle.Normal),
)

val EditorialSans = FontFamily.SansSerif
val EditorialMono = FontFamily.Monospace

// ---------- Scholarly Palette ----------
// Light mode: warm archival paper + printer's ink + deep verdigris teal accent.
private val PaperBgLight = Color(0xFFF8F5EE)
private val PaperSurfaceLowLight = Color(0xFFF2EDE3)
private val PaperSurfaceVarLight = Color(0xFFEBE4D7)
private val InkPrimaryLight = Color(0xFF1C1B18)
private val InkSecondaryLight = Color(0xFF5A554C)
private val HairlineLight = Color(0xFFDDD5C6)
private val BorderLight = Color(0xFFBDB4A2)
private val DeepTealLight = Color(0xFF155B5E)
private val DeepTealWashLight = Color(0xFFDDEAE9)
private val DeepTealDeepLight = Color(0xFF0D3D40)
private val CautionLight = Color(0xFF8C5A18)

// Dark mode: quiet reading room charcoal + warm parchment ink + calm muted teal.
private val PaperBgDark = Color(0xFF141615)
private val PaperSurfaceLowDark = Color(0xFF191C1A)
private val PaperSurfaceVarDark = Color(0xFF212523)
private val InkPrimaryDark = Color(0xFFE8E3D8)
private val InkSecondaryDark = Color(0xFF9C9689)
private val HairlineDark = Color(0xFF2B2F2C)
private val BorderDark = Color(0xFF444A46)
private val DeepTealDark = Color(0xFF62A6A9)
private val DeepTealWashDark = Color(0xFF1B3334)
private val DeepTealDeepDark = Color(0xFFC1E0E1)
private val CautionDark = Color(0xFFC89B54)

private val PaperLightColorScheme = lightColorScheme(
    primary = DeepTealLight,
    onPrimary = PaperBgLight,
    primaryContainer = DeepTealWashLight,
    onPrimaryContainer = DeepTealDeepLight,
    secondary = InkSecondaryLight,
    onSecondary = PaperBgLight,
    secondaryContainer = PaperSurfaceVarLight,
    onSecondaryContainer = InkPrimaryLight,
    tertiary = CautionLight,
    onTertiary = PaperBgLight,
    background = PaperBgLight,
    onBackground = InkPrimaryLight,
    surface = PaperBgLight,
    onSurface = InkPrimaryLight,
    surfaceVariant = PaperSurfaceVarLight,
    onSurfaceVariant = InkSecondaryLight,
    surfaceContainerLowest = PaperBgLight,
    surfaceContainerLow = PaperSurfaceLowLight,
    surfaceContainer = PaperSurfaceLowLight,
    surfaceContainerHigh = PaperSurfaceVarLight,
    surfaceContainerHighest = PaperSurfaceVarLight,
    outline = BorderLight,
    outlineVariant = HairlineLight,
)

private val PaperDarkColorScheme = darkColorScheme(
    primary = DeepTealDark,
    onPrimary = Color(0xFF0E1A1A),
    primaryContainer = DeepTealWashDark,
    onPrimaryContainer = DeepTealDeepDark,
    secondary = InkSecondaryDark,
    onSecondary = PaperBgDark,
    secondaryContainer = PaperSurfaceVarDark,
    onSecondaryContainer = InkPrimaryDark,
    tertiary = CautionDark,
    onTertiary = PaperBgDark,
    background = PaperBgDark,
    onBackground = InkPrimaryDark,
    surface = PaperBgDark,
    onSurface = InkPrimaryDark,
    surfaceVariant = PaperSurfaceVarDark,
    onSurfaceVariant = InkSecondaryDark,
    surfaceContainerLowest = PaperBgDark,
    surfaceContainerLow = PaperSurfaceLowDark,
    surfaceContainer = PaperSurfaceLowDark,
    surfaceContainerHigh = PaperSurfaceVarDark,
    surfaceContainerHighest = PaperSurfaceVarDark,
    outline = BorderDark,
    outlineVariant = HairlineDark,
)

@Immutable
data class PaperExtras(
    val hairline: Color,
    val subtleSurface: Color,
    val barSurface: Color,
    val cautionInk: Color,
    val mutedInk: Color,
)

val LocalPaperExtras = staticCompositionLocalOf {
    PaperExtras(
        hairline = HairlineLight,
        subtleSurface = PaperSurfaceVarLight,
        barSurface = PaperSurfaceLowLight,
        cautionInk = CautionLight,
        mutedInk = InkSecondaryLight,
    )
}

// ---------- Scholarly Typography ----------
val ScholarlyTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = SpectralFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 27.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = SpectralFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = SpectralFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 23.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = SpectralFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = SpectralFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 17.5.sp,
        lineHeight = 23.5.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = EditorialSans,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 1.2.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = SpectralFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.5.sp,
        lineHeight = 26.5.sp,
        letterSpacing = 0.05.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = EditorialSans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = EditorialSans,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.5.sp,
        letterSpacing = 0.15.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = EditorialSans,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.35.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = EditorialSans,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 1.05.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = EditorialSans,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.9.sp,
    ),
)

@Composable
fun PaperTasteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) PaperDarkColorScheme else PaperLightColorScheme
    val extras = if (darkTheme) {
        PaperExtras(
            hairline = HairlineDark,
            subtleSurface = PaperSurfaceVarDark,
            barSurface = PaperSurfaceLowDark,
            cautionInk = CautionDark,
            mutedInk = InkSecondaryDark,
        )
    } else {
        PaperExtras(
            hairline = HairlineLight,
            subtleSurface = PaperSurfaceVarLight,
            barSurface = PaperSurfaceLowLight,
            cautionInk = CautionLight,
            mutedInk = InkSecondaryLight,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalPaperExtras provides extras) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ScholarlyTypography,
            content = content,
        )
    }
}
