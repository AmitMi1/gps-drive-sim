package io.github.amitmi1.gpsdrivesim.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

/** Colors beyond the Material roles: mock state, fast-forward, and the map's own marks. */
@Immutable
data class SimColors(
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val mock: Color,
    val mockContainer: Color,
    val onMockContainer: Color,
    val warp: Color,
    val onWarp: Color,
    val route: Color,
    val start: Color,
    val destination: Color,
)

private val LightSim = SimColors(
    warning = Color(0xFF7A4F00),
    warningContainer = Color(0xFFFCEDCB),
    onWarningContainer = Color(0xFF3D2700),
    mock = Color(0xFF5A3FB5),
    mockContainer = Color(0xFFEDE8FC),
    onMockContainer = Color(0xFF27136B),
    warp = Color(0xFF9E005A),
    onWarp = Color(0xFFFFFFFF),
    route = Color(0xFF2160D4),
    start = Color(0xFF177048),
    destination = Color(0xFFBC2C50),
)

private val DarkSim = SimColors(
    warning = Color(0xFFF5C264),
    warningContainer = Color(0xFF43300A),
    onWarningContainer = Color(0xFFFFE3AE),
    mock = Color(0xFFC3B3FF),
    mockContainer = Color(0xFF2E2256),
    onMockContainer = Color(0xFFE6DEFF),
    warp = Color(0xFFFF93C8),
    onWarp = Color(0xFF4A0028),
    route = Color(0xFF74A9FF),
    start = Color(0xFF62D29A),
    destination = Color(0xFFFF8FA4),
)

private val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF0B6468),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD5EEEF),
    onPrimaryContainer = Color(0xFF00282A),
    secondaryContainer = Color(0xFFD5EEEF),
    onSecondaryContainer = Color(0xFF00282A),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFCE8E6),
    onErrorContainer = Color(0xFF5A100B),
    background = Color(0xFFFCFCFD),
    onBackground = Color(0xFF11171C),
    surface = Color(0xFFFCFCFD),
    onSurface = Color(0xFF11171C),
    surfaceVariant = Color(0xFFE9ECEE),
    onSurfaceVariant = Color(0xFF4F5A63),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F8F9),
    surfaceContainer = Color(0xFFF3F5F6),
    surfaceContainerHigh = Color(0xFFE9ECEE),
    surfaceContainerHighest = Color(0xFFE2E6E9),
    outline = Color(0xFF6E7881),
    outlineVariant = Color(0xFFDCE1E5),
)

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF7AD5D9),
    onPrimary = Color(0xFF003638),
    primaryContainer = Color(0xFF0E4A4D),
    onPrimaryContainer = Color(0xFFC2F0F2),
    secondaryContainer = Color(0xFF0E4A4D),
    onSecondaryContainer = Color(0xFFC2F0F2),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF47191A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111518),
    onBackground = Color(0xFFE8EDF0),
    surface = Color(0xFF111518),
    onSurface = Color(0xFFE8EDF0),
    surfaceVariant = Color(0xFF252C32),
    onSurfaceVariant = Color(0xFFAEB8C0),
    surfaceContainerLowest = Color(0xFF0C0F12),
    surfaceContainerLow = Color(0xFF151A1E),
    surfaceContainer = Color(0xFF1A2025),
    surfaceContainerHigh = Color(0xFF252C32),
    surfaceContainerHighest = Color(0xFF2E363D),
    outline = Color(0xFF8B959D),
    outlineVariant = Color(0xFF323A41),
)

/** Tabular figures, so readouts don't jitter as digits change. */
private const val TNUM = "tnum"

private val SimTypography: Typography = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
        titleSmall = t.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = t.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = t.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Normal),
    )
}

/** Large numeric readouts. */
object Readout {
    /** Speed now. */
    val hero = TextStyle(fontSize = 68.sp, lineHeight = 72.sp, fontWeight = FontWeight.Light, fontFeatureSettings = TNUM)
    /** Countdowns, route length. */
    val large = TextStyle(fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight.Light, fontFeatureSettings = TNUM)
    /** Target, time to arrive, metrics. */
    val medium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = TNUM)
    /** Numbers inside body text. */
    val body = TextStyle(fontFeatureSettings = TNUM)
}

val LocalSimColors = staticCompositionLocalOf { LightSim }

/** Access to [SimColors] in the current theme. */
object SimTheme {
    val colors: SimColors
        @Composable get() = LocalSimColors.current
}

/**
 * The app's theme. The app is English-only, so it is always left-to-right, also on Hebrew or
 * Arabic phones, where values like "50 km/h" and "10×" would otherwise be mirrored. A bottom sheet
 * sets the direction again from the phone's language, so its content uses [LeftToRight] too.
 */
@Composable
fun GpsDriveSimTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, typography = SimTypography) {
        CompositionLocalProvider(
            LocalSimColors provides if (dark) DarkSim else LightSim,
            LocalLayoutDirection provides LayoutDirection.Ltr,
            content = content,
        )
    }
}

/** Left-to-right for content that does not get the theme's direction, such as a bottom sheet. */
@Composable
fun LeftToRight(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/** The app's look: follow the phone's setting, or always light, or always dark. */
enum class ThemeChoice(val label: String) {
    System("System default"),
    Light("Light"),
    Dark("Dark");

    @Composable
    fun isDark(): Boolean = when (this) {
        System -> isSystemInDarkTheme()
        Light -> false
        Dark -> true
    }
}
