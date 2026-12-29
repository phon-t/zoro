package app.zoro.agent.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AccentStyle(
    val label: String,
    val swatchLight: Color,
    val swatchDark: Color
) {
    SKY("Sky", Color(0xFF2860A8), Color(0xFFA6C8FF)),
    AMBER("Amber", Color(0xFF9E5616), Color(0xFFFFB876)),
    BLOSSOM("Sakura", Color(0xFF9B405A), Color(0xFFFFB1C5))
}

@Immutable
data class ZoroSemanticColors(
    val isDark: Boolean,
    val accentStyle: AccentStyle,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val mascotBackdrop: Color
)

val LocalZoroSemanticColors = staticCompositionLocalOf {
    ZoroSemanticColors(
        isDark = false,
        accentStyle = AccentStyle.SKY,
        success = Color(0xFF1B6D47),
        successContainer = Color(0xFFD4F3E1),
        warning = Color(0xFF8C4E12),
        warningContainer = Color(0xFFFFE4C9),
        mascotBackdrop = Color(0xFFC8C1B8)
    )
}

private fun materialSchemeFor(dark: Boolean, accent: AccentStyle): ColorScheme = when (accent) {
    AccentStyle.SKY -> if (dark) {
        darkColorScheme(
            primary = Color(0xFFA8C7FA),
            onPrimary = Color(0xFF062E6F),
            primaryContainer = Color(0xFF184480),
            onPrimaryContainer = Color(0xFFD3E3FD),
            secondary = Color(0xFFC2C7CF),
            onSecondary = Color(0xFF2B3038),
            secondaryContainer = Color(0xFF2B3340),
            onSecondaryContainer = Color(0xFFDDE3EE),
            background = Color(0xFF0E1014),
            onBackground = Color(0xFFE6E8EC),
            surface = Color(0xFF0E1014),
            onSurface = Color(0xFFE6E8EC),
            surfaceVariant = Color(0xFF3A3E47),
            onSurfaceVariant = Color(0xFF9AA0AC),
            surfaceContainerLowest = Color(0xFF0A0B0E),
            surfaceContainerLow = Color(0xFF16181F),
            surfaceContainer = Color(0xFF1C1F27),
            surfaceContainerHigh = Color(0xFF22262F),
            surfaceContainerHighest = Color(0xFF2B303B),
            outline = Color(0xFF6B717D),
            outlineVariant = Color(0xFF2A2E38),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410),
            errorContainer = Color(0xFF4F1D1B),
            onErrorContainer = Color(0xFFF9DEDC)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF1B5BB5),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFD8E6FF),
            onPrimaryContainer = Color(0xFF001B3F),
            secondary = Color(0xFF555E6D),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFE4E9F2),
            onSecondaryContainer = Color(0xFF151C28),
            background = Color(0xFFFAFAFC),
            onBackground = Color(0xFF17191E),
            surface = Color(0xFFFAFAFC),
            onSurface = Color(0xFF17191E),
            surfaceVariant = Color(0xFFE4E7EE),
            onSurfaceVariant = Color(0xFF5E6470),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF2F4F8),
            surfaceContainer = Color(0xFFECEEF3),
            surfaceContainerHigh = Color(0xFFE6E8EE),
            surfaceContainerHighest = Color(0xFFE0E3EA),
            outline = Color(0xFF7D8390),
            outlineVariant = Color(0xFFD8DCE5),
            error = Color(0xFFB3261E),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFF9DEDC),
            onErrorContainer = Color(0xFF410E0B)
        )
    }

    AccentStyle.AMBER -> if (dark) {
        darkColorScheme(
            primary = Color(0xFFFFB876),
            onPrimary = Color(0xFF472300),
            primaryContainer = Color(0xFF673605),
            onPrimaryContainer = Color(0xFFFFDCC0),
            secondary = Color(0xFFDCC0A6),
            onSecondary = Color(0xFF3E2A17),
            secondaryContainer = Color(0xFF3A2E23),
            onSecondaryContainer = Color(0xFFFDDDC0),
            background = Color(0xFF0F1014),
            onBackground = Color(0xFFEDE6DF),
            surface = Color(0xFF0F1014),
            onSurface = Color(0xFFEDE6DF),
            surfaceVariant = Color(0xFF423C37),
            onSurfaceVariant = Color(0xFFAAA097),
            surfaceContainerLowest = Color(0xFF0B0C0F),
            surfaceContainerLow = Color(0xFF17181E),
            surfaceContainer = Color(0xFF1D1F26),
            surfaceContainerHigh = Color(0xFF24262E),
            surfaceContainerHighest = Color(0xFF2E3038),
            outline = Color(0xFF7B7168),
            outlineVariant = Color(0xFF2E2C2A),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410),
            errorContainer = Color(0xFF4F1D1B),
            onErrorContainer = Color(0xFFF9DEDC)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF9A5416),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFFFE2C9),
            onPrimaryContainer = Color(0xFF301400),
            secondary = Color(0xFF705A46),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFF3E6DA),
            onSecondaryContainer = Color(0xFF291807),
            background = Color(0xFFFBFAF8),
            onBackground = Color(0xFF1C1916),
            surface = Color(0xFFFBFAF8),
            onSurface = Color(0xFF1C1916),
            surfaceVariant = Color(0xFFECE5DE),
            onSurfaceVariant = Color(0xFF655C54),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF4F0EB),
            surfaceContainer = Color(0xFFEEE9E3),
            surfaceContainerHigh = Color(0xFFE7E1DA),
            surfaceContainerHighest = Color(0xFFE0D9D1),
            outline = Color(0xFF887E74),
            outlineVariant = Color(0xFFDAD1C8),
            error = Color(0xFFB3261E),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFF9DEDC),
            onErrorContainer = Color(0xFF410E0B)
        )
    }

    AccentStyle.BLOSSOM -> if (dark) {
        darkColorScheme(
            primary = Color(0xFFFFB1C5),
            onPrimary = Color(0xFF5E112D),
            primaryContainer = Color(0xFF752640),
            onPrimaryContainer = Color(0xFFFFD9E2),
            secondary = Color(0xFFE0BDC6),
            onSecondary = Color(0xFF422931),
            secondaryContainer = Color(0xFF3E2D33),
            onSecondaryContainer = Color(0xFFFFD9E2),
            background = Color(0xFF100F13),
            onBackground = Color(0xFFEDE4E6),
            surface = Color(0xFF100F13),
            onSurface = Color(0xFFEDE4E6),
            surfaceVariant = Color(0xFF463C40),
            onSurfaceVariant = Color(0xFFAEA0A4),
            surfaceContainerLowest = Color(0xFF0C0B0E),
            surfaceContainerLow = Color(0xFF18161C),
            surfaceContainer = Color(0xFF1E1C22),
            surfaceContainerHigh = Color(0xFF26232B),
            surfaceContainerHighest = Color(0xFF302C35),
            outline = Color(0xFF7D6E73),
            outlineVariant = Color(0xFF322C2F),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410),
            errorContainer = Color(0xFF4F1D1B),
            onErrorContainer = Color(0xFFF9DEDC)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF9B405A),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFFFD9E2),
            onPrimaryContainer = Color(0xFF3E001A),
            secondary = Color(0xFF72565E),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFF4E4E9),
            onSecondaryContainer = Color(0xFF2B151C),
            background = Color(0xFFFBFAFB),
            onBackground = Color(0xFF1E181A),
            surface = Color(0xFFFBFAFB),
            onSurface = Color(0xFF1E181A),
            surfaceVariant = Color(0xFFEEE0E4),
            onSurfaceVariant = Color(0xFF67585D),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF4EFF1),
            surfaceContainer = Color(0xFFEEE8EA),
            surfaceContainerHigh = Color(0xFFE7E0E3),
            surfaceContainerHighest = Color(0xFFE0D8DB),
            outline = Color(0xFF887A7E),
            outlineVariant = Color(0xFFDACCD1),
            error = Color(0xFFB3261E),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFF9DEDC),
            onErrorContainer = Color(0xFF410E0B)
        )
    }
}

/**
 * Clean, understated native Android Material 3 typography (no quirky variable-font kerning,
 * no oversized AI-template headings).
 */
val ZoroM3Typography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.2).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.1).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 22.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.5.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.5.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.5.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp
    )
)

val ZoroM3Shapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ZoroTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentStyle: AccentStyle = AccentStyle.SKY,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = materialSchemeFor(dark = dark, accent = accentStyle)
    val semantic = if (dark) {
        ZoroSemanticColors(
            isDark = true,
            accentStyle = accentStyle,
            success = Color(0xFF7EDBA6),
            successContainer = Color(0xFF153B27),
            warning = Color(0xFFFFB876),
            warningContainer = Color(0xFF42280B),
            mascotBackdrop = Color(0xFF282C36)
        )
    } else {
        ZoroSemanticColors(
            isDark = false,
            accentStyle = accentStyle,
            success = Color(0xFF1B6D47),
            successContainer = Color(0xFFD4F3E1),
            warning = Color(0xFF8C4E12),
            warningContainer = Color(0xFFFFE4C9),
            mascotBackdrop = Color(0xFFC8C1B8)
        )
    }

    CompositionLocalProvider(LocalZoroSemanticColors provides semantic) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ZoroM3Typography,
            shapes = ZoroM3Shapes,
            content = content
        )
    }
}
