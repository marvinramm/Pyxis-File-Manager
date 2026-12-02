package app.pyxis.files.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import app.pyxis.files.settings.AppSettings
import app.pyxis.files.settings.Shape
import app.pyxis.files.settings.ThemeMode

/** Accent presets offered in the settings (seed colors). */
val AccentPresets = listOf(
    0xFF4F46E5, // Indigo
    0xFF7C3AED, // Violet
    0xFF0891B2, // Cyan
    0xFF059669, // Emerald
    0xFF65A30D, // Lime
    0xFFD97706, // Amber
    0xFFEA580C, // Orange
    0xFFE11D48, // Rose
    0xFFDB2777, // Pink
    0xFF475569, // Slate
)

private fun hsl(h: Float, s: Float, l: Float): Color =
    Color(ColorUtils.HSLToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))))

/** Builds a complete Material 3 color scheme from a single seed color. */
fun schemeFromSeed(seed: Long, dark: Boolean, pureBlack: Boolean): ColorScheme {
    val out = FloatArray(3)
    ColorUtils.colorToHSL(Color(seed).toArgb(), out)
    val h = out[0]
    val s = out[1].coerceIn(0.35f, 0.9f)
    val ns = (s * 0.16f).coerceAtMost(0.14f) // neutral saturation
    val nvs = (s * 0.28f).coerceAtMost(0.22f) // neutral-variant saturation
    val th = h + 55f // tertiary hue
    return if (!dark) lightColorScheme(
        primary = hsl(h, s, 0.42f), onPrimary = Color.White,
        primaryContainer = hsl(h, s, 0.91f), onPrimaryContainer = hsl(h, s, 0.16f),
        inversePrimary = hsl(h, s * 0.85f, 0.8f),
        secondary = hsl(h, s * 0.32f, 0.40f), onSecondary = Color.White,
        secondaryContainer = hsl(h, s * 0.45f, 0.90f), onSecondaryContainer = hsl(h, s * 0.4f, 0.15f),
        tertiary = hsl(th, s * 0.6f, 0.40f), onTertiary = Color.White,
        tertiaryContainer = hsl(th, s * 0.7f, 0.90f), onTertiaryContainer = hsl(th, s * 0.6f, 0.15f),
        background = hsl(h, ns, 0.985f), onBackground = hsl(h, ns, 0.11f),
        surface = hsl(h, ns, 0.985f), onSurface = hsl(h, ns, 0.11f),
        surfaceVariant = hsl(h, nvs, 0.905f), onSurfaceVariant = hsl(h, nvs, 0.30f),
        surfaceTint = hsl(h, s, 0.42f),
        inverseSurface = hsl(h, ns, 0.19f), inverseOnSurface = hsl(h, ns, 0.95f),
        outline = hsl(h, nvs, 0.49f), outlineVariant = hsl(h, nvs, 0.80f),
        surfaceBright = hsl(h, ns, 0.985f), surfaceDim = hsl(h, ns, 0.86f),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = hsl(h, ns + 0.05f, 0.965f),
        surfaceContainer = hsl(h, ns + 0.06f, 0.95f),
        surfaceContainerHigh = hsl(h, ns + 0.06f, 0.935f),
        surfaceContainerHighest = hsl(h, ns + 0.06f, 0.915f),
    ) else {
        val base = if (pureBlack) 0f else 0.075f
        darkColorScheme(
            primary = hsl(h, s * 0.9f, 0.80f), onPrimary = hsl(h, s, 0.20f),
            primaryContainer = hsl(h, s * 0.6f, 0.30f), onPrimaryContainer = hsl(h, s, 0.91f),
            inversePrimary = hsl(h, s, 0.42f),
            secondary = hsl(h, s * 0.35f, 0.80f), onSecondary = hsl(h, s * 0.3f, 0.20f),
            secondaryContainer = hsl(h, s * 0.25f, 0.28f), onSecondaryContainer = hsl(h, s * 0.4f, 0.90f),
            tertiary = hsl(th, s * 0.6f, 0.80f), onTertiary = hsl(th, s * 0.6f, 0.20f),
            tertiaryContainer = hsl(th, s * 0.45f, 0.30f), onTertiaryContainer = hsl(th, s * 0.6f, 0.90f),
            background = hsl(h, ns, base), onBackground = hsl(h, ns, 0.90f),
            surface = hsl(h, ns, base), onSurface = hsl(h, ns, 0.90f),
            surfaceVariant = hsl(h, nvs, 0.28f), onSurfaceVariant = hsl(h, nvs, 0.80f),
            surfaceTint = hsl(h, s * 0.9f, 0.80f),
            inverseSurface = hsl(h, ns, 0.90f), inverseOnSurface = hsl(h, ns, 0.19f),
            outline = hsl(h, nvs, 0.58f), outlineVariant = hsl(h, nvs, 0.30f),
            surfaceBright = hsl(h, ns, base + 0.17f), surfaceDim = hsl(h, ns, base),
            surfaceContainerLowest = hsl(h, ns, (base - 0.03f).coerceAtLeast(0f)),
            surfaceContainerLow = hsl(h, ns + 0.04f, base + 0.035f),
            surfaceContainer = hsl(h, ns + 0.04f, base + 0.05f),
            surfaceContainerHigh = hsl(h, ns + 0.04f, base + 0.085f),
            surfaceContainerHighest = hsl(h, ns + 0.04f, base + 0.12f),
        )
    }
}

private fun blacken(scheme: ColorScheme): ColorScheme = scheme.copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0B0E), surfaceContainer = Color(0xFF111115),
    surfaceContainerHigh = Color(0xFF18181D), surfaceContainerHighest = Color(0xFF202026),
)

fun shapesFor(shape: Shape): Shapes = when (shape) {
    Shape.SHARP -> Shapes(
        extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(4.dp), medium = RoundedCornerShape(6.dp),
        large = RoundedCornerShape(8.dp), extraLarge = RoundedCornerShape(12.dp)
    )
    Shape.ROUNDED -> Shapes(
        extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(30.dp)
    )
    Shape.EXTRA_ROUNDED -> Shapes(
        extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(24.dp),
        large = RoundedCornerShape(32.dp), extraLarge = RoundedCornerShape(40.dp)
    )
}

private val base = Typography()
val PyxisTypography = base.copy(
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

fun isDark(settings: AppSettings, system: Boolean): Boolean = when (settings.themeMode) {
    ThemeMode.SYSTEM -> system
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun PyxisTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = isDark(settings, isSystemInDarkTheme())
    val context = LocalContext.current
    val scheme = remember(settings.dynamicColor, settings.accent, settings.pureBlack, dark) {
        val dynamic = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val s = when {
            dynamic && dark -> dynamicDarkColorScheme(context)
            dynamic -> dynamicLightColorScheme(context)
            else -> schemeFromSeed(settings.accent, dark, settings.pureBlack)
        }
        if (dark && settings.pureBlack) blacken(s) else s
    }
    MaterialTheme(
        colorScheme = scheme,
        shapes = shapesFor(settings.shape),
        typography = PyxisTypography,
        content = content,
    )
}

/** Brand colors for file-type icons, readable on light and dark surfaces. */
object TypeColors {
    val folder = Color(0xFF5B8DEF)
    val image = Color(0xFF22A06B)
    val video = Color(0xFFE5484D)
    val audio = Color(0xFFF76B15)
    val doc = Color(0xFF3E63DD)
    val pdf = Color(0xFFDC3E42)
    val sheet = Color(0xFF30A46C)
    val slides = Color(0xFFF59E0B)
    val text = Color(0xFF8B8D98)
    val code = Color(0xFF8E4EC6)
    val archive = Color(0xFFA18072)
    val apk = Color(0xFF46A758)
    val other = Color(0xFF8B8D98)
}
