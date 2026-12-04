package com.secureqr.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val XqrControlShape = RoundedCornerShape(0.dp)

private val LatinFonts = FontFamily(
    Font(R.font.din_regular, FontWeight.Normal),
    Font(R.font.din_bold, FontWeight.Bold),
)
private val ArabicFonts = FontFamily(
    Font(R.font.plex_regular, FontWeight.Normal),
    Font(R.font.plex_semibold, FontWeight.SemiBold),
)

private fun typography(fonts: FontFamily): Typography {
    val defaults = Typography()
    return Typography(
        displayLarge = defaults.displayLarge.copy(fontFamily = fonts),
        displayMedium = defaults.displayMedium.copy(fontFamily = fonts),
        displaySmall = defaults.displaySmall.copy(fontFamily = fonts),
        headlineLarge = defaults.headlineLarge.copy(fontFamily = fonts),
        headlineMedium = defaults.headlineMedium.copy(fontFamily = fonts),
        headlineSmall = defaults.headlineSmall.copy(fontFamily = fonts,
            fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = defaults.titleLarge.copy(fontFamily = fonts,
            fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = defaults.titleMedium.copy(fontFamily = fonts,
            fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = defaults.titleSmall.copy(fontFamily = fonts,
            fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = defaults.bodyLarge.copy(fontFamily = fonts,
            fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = defaults.bodyMedium.copy(fontFamily = fonts,
            fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = defaults.bodySmall.copy(fontFamily = fonts,
            fontSize = 12.sp, lineHeight = 18.sp),
        labelLarge = defaults.labelLarge.copy(fontFamily = fonts,
            fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = defaults.labelMedium.copy(fontFamily = fonts,
            fontSize = 12.sp, lineHeight = 18.sp),
        labelSmall = defaults.labelSmall.copy(fontFamily = fonts,
            fontSize = 11.sp, lineHeight = 16.sp),
    )
}

private val colors = darkColorScheme(
    primary = Color.White, onPrimary = Color(0xFF080808),
    primaryContainer = Color(0xFF202020), onPrimaryContainer = Color.White,
    secondary = Color(0xFFD0D0D0), onSecondary = Color(0xFF080808),
    secondaryContainer = Color(0xFF252525), onSecondaryContainer = Color(0xFFF5F5F5),
    tertiary = Color(0xFFD0D0D0), onTertiary = Color(0xFF080808),
    tertiaryContainer = Color(0xFF252525), onTertiaryContainer = Color(0xFFF5F5F5),
    background = Color(0xFF080808), onBackground = Color.White,
    surface = Color(0xFF101010), onSurface = Color.White,
    surfaceDim = Color(0xFF0C0C0C), surfaceBright = Color(0xFF282828),
    surfaceContainerLowest = Color(0xFF080808), surfaceContainerLow = Color(0xFF101010),
    surfaceContainer = Color(0xFF161616), surfaceContainerHigh = Color(0xFF202020),
    surfaceContainerHighest = Color(0xFF282828),
    surfaceVariant = Color(0xFF202020), onSurfaceVariant = Color(0xFFB8B8B8),
    outline = Color(0xFF737373), outlineVariant = Color(0xFF383838),
    error = Color.White, onError = Color(0xFF080808),
    errorContainer = Color(0xFF282828), onErrorContainer = Color.White,
    inverseSurface = Color.White, inverseOnSurface = Color(0xFF080808),
    inversePrimary = Color(0xFF080808), surfaceTint = Color.White,
)

@Composable
internal fun XqrTheme(content: @Composable () -> Unit) {
    val arabic = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "ar"
    MaterialTheme(colorScheme = colors, typography = typography(if (arabic) ArabicFonts else LatinFonts),
        shapes = Shapes(
            extraSmall = XqrControlShape,
            small = XqrControlShape,
            medium = XqrControlShape,
            large = XqrControlShape,
            extraLarge = XqrControlShape,
        ), content = content)
}

@Composable
internal fun XqrWordmark() {
    Image(painterResource(R.drawable.xqr_wordmark), stringResource(R.string.app_name),
        modifier = Modifier.width(96.dp).height(36.dp))
}

