package com.milad.micloner.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.milad.micloner.R
import com.milad.micloner.data.AppSettings
import com.milad.micloner.data.ThemeMode

/** Brand palette — Persian tilework: lapis, firouzeh (turquoise), saffron. */
object Brand {
    val Lapis = Color(0xFF2E4AA8)
    val LapisDeep = Color(0xFF1B2D74)
    val Firouzeh = Color(0xFF14A39A)
    val Saffron = Color(0xFFF0A43A)
    val Porcelain = Color(0xFFF6F7FB)
    val Midnight = Color(0xFF0E1222)
}

private val LightScheme = lightColorScheme(
    primary = Brand.Lapis, onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE1FF), onPrimaryContainer = Color(0xFF0B1A5C),
    inversePrimary = Color(0xFFB7C4FF),
    secondary = Color(0xFF575E7E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE1F9), onSecondaryContainer = Color(0xFF151B36),
    tertiary = Color(0xFF00796F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFF9EF2E7), onTertiaryContainer = Color(0xFF00201C),
    background = Brand.Porcelain, onBackground = Color(0xFF171A26),
    surface = Brand.Porcelain, onSurface = Color(0xFF171A26),
    surfaceVariant = Color(0xFFE1E3F0), onSurfaceVariant = Color(0xFF454959),
    surfaceTint = Brand.Lapis,
    surfaceBright = Color(0xFFFBFBFF), surfaceDim = Color(0xFFD9DBE6),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF0F2F9),
    surfaceContainer = Color(0xFFEAECF5), surfaceContainerHigh = Color(0xFFE4E7F1),
    surfaceContainerHighest = Color(0xFFDEE1EC),
    outline = Color(0xFF75798A), outlineVariant = Color(0xFFC5C7D6),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF2C2F3C), inverseOnSurface = Color(0xFFF0F0FA),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFB7C4FF), onPrimary = Color(0xFF0F2675),
    primaryContainer = Color(0xFF2E4AA8), onPrimaryContainer = Color(0xFFDCE1FF),
    inversePrimary = Brand.Lapis,
    secondary = Color(0xFFC1C5E1), onSecondary = Color(0xFF2A3050),
    secondaryContainer = Color(0xFF3B4263), onSecondaryContainer = Color(0xFFDDE1F9),
    tertiary = Color(0xFF52DACB), onTertiary = Color(0xFF003732),
    tertiaryContainer = Color(0xFF005048), onTertiaryContainer = Color(0xFF9EF2E7),
    background = Brand.Midnight, onBackground = Color(0xFFE2E3F2),
    surface = Brand.Midnight, onSurface = Color(0xFFE2E3F2),
    surfaceVariant = Color(0xFF444859), onSurfaceVariant = Color(0xFFC5C7D6),
    surfaceTint = Color(0xFFB7C4FF),
    surfaceBright = Color(0xFF353A50), surfaceDim = Brand.Midnight,
    surfaceContainerLowest = Color(0xFF090C18), surfaceContainerLow = Color(0xFF151A2C),
    surfaceContainer = Color(0xFF191E31), surfaceContainerHigh = Color(0xFF23293D),
    surfaceContainerHighest = Color(0xFF2E3448),
    outline = Color(0xFF8F92A3), outlineVariant = Color(0xFF444859),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE2E3F2), inverseOnSurface = Color(0xFF2C2F3C),
)

private fun ColorScheme.amoled() = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0A0C14),
    surfaceContainer = Color(0xFF10131E), surfaceContainerHigh = Color(0xFF171B29),
    surfaceContainerHighest = Color(0xFF20253A),
)

val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
    Font(R.font.vazirmatn_extrabold, FontWeight.ExtraBold),
)

private fun TextStyle.vaz(weight: FontWeight, lineHeightScale: Float = 1.12f, family: FontFamily = Vazirmatn) = copy(
    fontFamily = family,
    fontWeight = weight,
    letterSpacing = 0.em,
    lineHeight = lineHeight * lineHeightScale,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

private val Base = Typography()

/** v2.1.0: the type scale in [family] (Vazirmatn, or the phone's own font from Settings → Appearance). */
private fun typographyFor(family: FontFamily) = Typography(
    displayLarge = Base.displayLarge.vaz(FontWeight.ExtraBold, 1.05f, family),
    displayMedium = Base.displayMedium.vaz(FontWeight.ExtraBold, 1.05f, family),
    displaySmall = Base.displaySmall.vaz(FontWeight.Bold, 1.05f, family),
    headlineLarge = Base.headlineLarge.vaz(FontWeight.ExtraBold, family = family),
    headlineMedium = Base.headlineMedium.vaz(FontWeight.Bold, family = family),
    headlineSmall = Base.headlineSmall.vaz(FontWeight.Bold, family = family),
    titleLarge = Base.titleLarge.vaz(FontWeight.Bold, family = family),
    titleMedium = Base.titleMedium.vaz(FontWeight.SemiBold, family = family),
    titleSmall = Base.titleSmall.vaz(FontWeight.SemiBold, family = family),
    bodyLarge = Base.bodyLarge.vaz(FontWeight.Normal, 1.15f, family),
    bodyMedium = Base.bodyMedium.vaz(FontWeight.Normal, 1.15f, family),
    bodySmall = Base.bodySmall.vaz(FontWeight.Normal, 1.15f, family),
    labelLarge = Base.labelLarge.vaz(FontWeight.Medium, family = family),
    labelMedium = Base.labelMedium.vaz(FontWeight.Medium, family = family),
    labelSmall = Base.labelSmall.vaz(FontWeight.Medium, family = family),
)

val MiTypography = typographyFor(Vazirmatn)
private val SystemTypography by lazy { typographyFor(FontFamily.Default) }

/** Type scale for the "font" setting ("vazirmatn" or "system"). */
fun typographyOf(font: String): Typography = if (font == "system") SystemTypography else MiTypography

/** Corner radii as a language: 28dp cards/sheets, 20dp groups, pills for chips & toolbar. */
val MiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Immutable
data class MiExtras(
    val saffron: Color,
    val isDark: Boolean,
    val glow: Color,
    /** v1.5.0 #69: second glow colour for aurora backgrounds (null = one-colour glow). */
    val glow2: Color? = null,
    /** v1.5.0 #69: active theme id (preset id or "my:…"). */
    val themeId: String = "ayineh",
)

/**
 * v2.0.0 layout style ("environment"), chosen in Settings → Appearance and applied app-wide:
 * spacing ([space] multiplies paddings and gaps), corner roundness ([cornerScale] multiplies every shape),
 * card treatment and the Apps screen layout (icon grid or Morphe-style list).
 */
@Immutable
data class MiLayout(
    val density: String = "comfortable",
    val corners: String = "round",
    val cards: String = "tonal",
    val appsList: Boolean = false,
) {
    val space: Float get() = when (density) { "compact" -> 0.78f; "roomy" -> 1.22f; else -> 1f }
    val cornerScale: Float get() = when (corners) { "soft" -> 0.62f; "sharp" -> 0.32f; else -> 1f }
    val outlined: Boolean get() = cards == "outlined"
    val elevated: Boolean get() = cards == "elevated"
    /** [base] scaled by the spacing setting. */
    fun sp(base: androidx.compose.ui.unit.Dp) = base * space
    /** Minimum cell width of the icon grids (Apps, Clones, folders). */
    val gridCell: androidx.compose.ui.unit.Dp get() = when (density) { "compact" -> 74.dp; "roomy" -> 96.dp; else -> 84.dp }
    /** A corner radius [base] scaled by the corner setting. */
    fun r(base: androidx.compose.ui.unit.Dp) = base * cornerScale

    companion object {
        /** Ready-made environments: id → (density, corners, cards, apps list). */
        val ENVIRONMENTS: List<Pair<String, MiLayout>> = listOf(
            "expressive" to MiLayout("comfortable", "round", "tonal", false),
            "airy" to MiLayout("roomy", "round", "elevated", false),
            "cards" to MiLayout("comfortable", "round", "outlined", true),
            "compact" to MiLayout("compact", "sharp", "outlined", true),
        )
    }
}

val LocalMiLayout = staticCompositionLocalOf { MiLayout() }

val LocalMiExtras = staticCompositionLocalOf { MiExtras(Brand.Saffron, false, Brand.Lapis.copy(alpha = 0.12f)) }

/**
 * v2.1.0 readability & motion (Settings → Appearance): contrast ("system" / "standard" / "medium" / "high"),
 * motion ("expressive" / "standard") and font ("vazirmatn" / "system").
 */
@Immutable
data class MiAppearance(
    val contrast: String = "system",
    val motion: String = "expressive",
    val font: String = "vazirmatn",
    /** v2.3.0 soft background bubbles behind the main screens. */
    val bubbles: Boolean = true,
    /** v2.3.0 bubble visibility: "normal" or "low". */
    val bubbleLevel: String = "normal",
)

val LocalMiAppearance = staticCompositionLocalOf { MiAppearance() }

/** The contrast level actually applied on screen (0 Standard, 0.5 Medium, 1 High) once "system" is resolved. */
val LocalMiContrast = staticCompositionLocalOf { 0.0 }

/** [mode] → contrast level; "system" snaps Android's contrast slider ([system], −1 … 1) to the nearest level. */
fun contrastLevelOf(mode: String, system: Float): Double = when (mode) {
    "standard" -> 0.0
    "medium" -> 0.5
    "high" -> 1.0
    else -> when { system >= 0.75f -> 1.0; system >= 0.25f -> 0.5; else -> 0.0 }
}

/** Android 14+'s contrast setting (Settings → Accessibility → Contrast), followed live; 0 on older phones. */
@Composable
fun rememberSystemContrast(): Float = if (Build.VERSION.SDK_INT >= 34) systemContrast34() else 0f

@androidx.annotation.RequiresApi(34)
@Composable
private fun systemContrast34(): Float {
    val ctx = LocalContext.current
    val ui = androidx.compose.runtime.remember(ctx) { ctx.getSystemService(android.app.UiModeManager::class.java) }
    var value by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(runCatching { ui?.contrast ?: 0f }.getOrDefault(0f)) }
    androidx.compose.runtime.DisposableEffect(ui) {
        val listener = android.app.UiModeManager.ContrastChangeListener { value = it }
        runCatching { ui?.addContrastChangeListener(ctx.mainExecutor, listener) }
        onDispose { runCatching { ui?.removeContrastChangeListener(listener) } }
    }
    return value
}

/** Compose ColorScheme → ThemeKit role table (the inverse of [schemeFrom]). */
fun ColorScheme.toRoles(): Map<String, Int> = mapOf(
    "primary" to primary.toArgb(), "onPrimary" to onPrimary.toArgb(), "primaryContainer" to primaryContainer.toArgb(),
    "onPrimaryContainer" to onPrimaryContainer.toArgb(), "inversePrimary" to inversePrimary.toArgb(),
    "secondary" to secondary.toArgb(), "onSecondary" to onSecondary.toArgb(), "secondaryContainer" to secondaryContainer.toArgb(),
    "onSecondaryContainer" to onSecondaryContainer.toArgb(),
    "tertiary" to tertiary.toArgb(), "onTertiary" to onTertiary.toArgb(), "tertiaryContainer" to tertiaryContainer.toArgb(),
    "onTertiaryContainer" to onTertiaryContainer.toArgb(),
    "background" to background.toArgb(), "onBackground" to onBackground.toArgb(), "surface" to surface.toArgb(), "onSurface" to onSurface.toArgb(),
    "surfaceVariant" to surfaceVariant.toArgb(), "onSurfaceVariant" to onSurfaceVariant.toArgb(), "surfaceTint" to surfaceTint.toArgb(),
    "inverseSurface" to inverseSurface.toArgb(), "inverseOnSurface" to inverseOnSurface.toArgb(),
    "error" to error.toArgb(), "onError" to onError.toArgb(), "errorContainer" to errorContainer.toArgb(), "onErrorContainer" to onErrorContainer.toArgb(),
    "outline" to outline.toArgb(), "outlineVariant" to outlineVariant.toArgb(), "scrim" to scrim.toArgb(),
    "surfaceBright" to surfaceBright.toArgb(), "surfaceDim" to surfaceDim.toArgb(),
    "surfaceContainerLowest" to surfaceContainerLowest.toArgb(), "surfaceContainerLow" to surfaceContainerLow.toArgb(),
    "surfaceContainer" to surfaceContainer.toArgb(), "surfaceContainerHigh" to surfaceContainerHigh.toArgb(),
    "surfaceContainerHighest" to surfaceContainerHighest.toArgb(),
)

/** v1.5.0 #69: a ThemeKit role table → Compose ColorScheme. */
fun schemeFrom(m: Map<String, Int>, dark: Boolean, base: ColorScheme = if (dark) darkColorScheme() else lightColorScheme()): ColorScheme {
    fun c(k: String) = Color(m.getValue(k))
    return base.copy(
        primary = c("primary"), onPrimary = c("onPrimary"), primaryContainer = c("primaryContainer"), onPrimaryContainer = c("onPrimaryContainer"),
        inversePrimary = c("inversePrimary"),
        secondary = c("secondary"), onSecondary = c("onSecondary"), secondaryContainer = c("secondaryContainer"), onSecondaryContainer = c("onSecondaryContainer"),
        tertiary = c("tertiary"), onTertiary = c("onTertiary"), tertiaryContainer = c("tertiaryContainer"), onTertiaryContainer = c("onTertiaryContainer"),
        background = c("background"), onBackground = c("onBackground"), surface = c("surface"), onSurface = c("onSurface"),
        surfaceVariant = c("surfaceVariant"), onSurfaceVariant = c("onSurfaceVariant"), surfaceTint = c("surfaceTint"),
        inverseSurface = c("inverseSurface"), inverseOnSurface = c("inverseOnSurface"),
        error = c("error"), onError = c("onError"), errorContainer = c("errorContainer"), onErrorContainer = c("onErrorContainer"),
        outline = c("outline"), outlineVariant = c("outlineVariant"), scrim = c("scrim"),
        surfaceBright = c("surfaceBright"), surfaceDim = c("surfaceDim"),
        surfaceContainerLowest = c("surfaceContainerLowest"), surfaceContainerLow = c("surfaceContainerLow"), surfaceContainer = c("surfaceContainer"),
        surfaceContainerHigh = c("surfaceContainerHigh"), surfaceContainerHighest = c("surfaceContainerHighest"),
    )
}

/** Mi Cloner's own hand-tuned palette ("Āyineh"), also used for theme previews. */
fun brandScheme(dark: Boolean): ColorScheme = if (dark) DarkScheme else LightScheme

/** Resolves a theme id against the presets and "My themes". */
fun resolveTheme(id: String, myThemesJson: String): com.milad.micloner.engine.ThemeKit.Spec =
    com.milad.micloner.engine.ThemeKit.preset(id)
        ?: com.milad.micloner.ui.settings.MyThemes.parse(myThemesJson).firstOrNull { it.id == id }
        ?: com.milad.micloner.engine.ThemeKit.PRESETS.first()

fun shapesFor(corners: Float): Shapes = if (corners == 1f) MiShapes else Shapes(
    extraSmall = RoundedCornerShape((8 * corners).dp), small = RoundedCornerShape((12 * corners).dp),
    medium = RoundedCornerShape((20 * corners).dp), large = RoundedCornerShape((28 * corners).dp), extraLarge = RoundedCornerShape((36 * corners).dp),
)

@Composable
private fun animate(c: Color, label: String): Color =
    // v2.3.1 ~300 ms ease (quick dark / light switch on Home, presets): smooth, no activity restart
    androidx.compose.animation.animateColorAsState(c, androidx.compose.animation.core.tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = label).value

/** Every role eases to the new theme (no flash when switching presets). */
@Composable
private fun animated(t: ColorScheme): ColorScheme = t.copy(
    primary = animate(t.primary, "p"), onPrimary = animate(t.onPrimary, "op"), primaryContainer = animate(t.primaryContainer, "pc"),
    onPrimaryContainer = animate(t.onPrimaryContainer, "opc"), inversePrimary = animate(t.inversePrimary, "ip"),
    secondary = animate(t.secondary, "s"), onSecondary = animate(t.onSecondary, "os"), secondaryContainer = animate(t.secondaryContainer, "sc"),
    onSecondaryContainer = animate(t.onSecondaryContainer, "osc"),
    tertiary = animate(t.tertiary, "t"), onTertiary = animate(t.onTertiary, "ot"), tertiaryContainer = animate(t.tertiaryContainer, "tc"),
    onTertiaryContainer = animate(t.onTertiaryContainer, "otc"),
    background = animate(t.background, "bg"), onBackground = animate(t.onBackground, "obg"), surface = animate(t.surface, "su"),
    onSurface = animate(t.onSurface, "osu"), surfaceVariant = animate(t.surfaceVariant, "sv"), onSurfaceVariant = animate(t.onSurfaceVariant, "osv"),
    surfaceTint = animate(t.surfaceTint, "st"), outline = animate(t.outline, "ol"), outlineVariant = animate(t.outlineVariant, "olv"),
    surfaceBright = animate(t.surfaceBright, "sb"), surfaceDim = animate(t.surfaceDim, "sd"),
    surfaceContainerLowest = animate(t.surfaceContainerLowest, "c0"), surfaceContainerLow = animate(t.surfaceContainerLow, "c1"),
    surfaceContainer = animate(t.surfaceContainer, "c2"), surfaceContainerHigh = animate(t.surfaceContainerHigh, "c3"),
    surfaceContainerHighest = animate(t.surfaceContainerHighest, "c4"),
    inverseSurface = animate(t.inverseSurface, "is"), inverseOnSurface = animate(t.inverseOnSurface, "ios"),
)

/**
 * v2.1.0: the colour scheme for a theme in light or dark, the way the whole app draws it — preset / My theme /
 * brand palette or the phone's wallpaper colours, then the contrast level, then pure black. Shared by [MiClonerTheme]
 * and the Appearance preview (which shows the other mode too).
 */
@Composable
fun miColorScheme(settings: AppSettings, themeId: String, myThemesJson: String, dark: Boolean, contrast: Double): ColorScheme {
    val ctx = LocalContext.current
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val spec = androidx.compose.runtime.remember(themeId, myThemesJson) { resolveTheme(themeId, myThemesJson) }
    val dynamic = settings.dynamicColor && Build.VERSION.SDK_INT >= 31
    return androidx.compose.runtime.remember(spec, dark, dynamic, settings.amoled, contrast, config) {
        val base = if (dynamic && Build.VERSION.SDK_INT >= 31) {
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        } else if (spec.id != "ayineh") schemeFrom(com.milad.micloner.engine.ThemeKit.scheme(spec, dark), dark)
        else if (dark) DarkScheme else LightScheme
        val boosted = if (contrast > 0.0) schemeFrom(com.milad.micloner.engine.ThemeKit.withContrast(base.toRoles(), contrast), dark, base) else base
        if (dark && settings.amoled) boosted.amoled() else boosted
    }
}

@Composable
fun MiClonerTheme(
    settings: AppSettings,
    themeId: String = "ayineh",
    myThemesJson: String = "[]",
    textScale: Float = 1f,
    layout: MiLayout = MiLayout(),
    appearance: MiAppearance = MiAppearance(),
    content: @Composable () -> Unit,
) {
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val spec = androidx.compose.runtime.remember(themeId, myThemesJson) { resolveTheme(themeId, myThemesJson) }
    val custom = spec.id != "ayineh"
    val kit = androidx.compose.runtime.remember(spec, dark) { if (custom) com.milad.micloner.engine.ThemeKit.scheme(spec, dark) else null }
    val systemContrast = rememberSystemContrast()
    // On Android 14+ the wallpaper colours already follow the phone's contrast setting; boost them only on request.
    val followsSystem = appearance.contrast == "system"
    val contrast = if (followsSystem && settings.dynamicColor && Build.VERSION.SDK_INT >= 34) 0.0
        else contrastLevelOf(appearance.contrast, systemContrast)
    val scheme = miColorScheme(settings, themeId, myThemesJson, dark, contrast)
    val glowStrength = if (custom) spec.glow else 0.6f
    val glowBase = if (kit != null && !settings.dynamicColor) Color(kit.getValue("glow")) else (if (dark) scheme.tertiary else scheme.primary)
    val extras = MiExtras(
        saffron = kit?.let { Color(it.getValue("accent")) } ?: Brand.Saffron,
        isDark = dark,
        glow = glowBase.copy(alpha = (if (dark) 0.16f else 0.12f) * (glowStrength / 0.6f).coerceIn(0f, 1.6f)),
        glow2 = if (custom && spec.aurora && kit != null) Color(kit.getValue("glow2")).copy(alpha = if (dark) 0.14f else 0.10f) else null,
        themeId = spec.id,
    )
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scaled = androidx.compose.ui.unit.Density(density.density, density.fontScale * textScale.coerceIn(0.85f, 1.4f))
    val animatedScheme = animated(scheme)
    androidx.compose.runtime.CompositionLocalProvider(
        LocalMiExtras provides extras, LocalMiLayout provides layout, LocalMiAppearance provides appearance, LocalMiContrast provides contrast,
        androidx.compose.ui.platform.LocalDensity provides scaled,
        androidx.compose.material3.LocalContentColor provides animatedScheme.onSurface,
    ) {
        MaterialExpressiveTheme(
            colorScheme = animatedScheme,
            motionScheme = if (appearance.motion == "standard") MotionScheme.standard() else MotionScheme.expressive(),
            shapes = shapesFor((if (custom) spec.corners else 1f) * layout.cornerScale),
            typography = typographyOf(appearance.font),
            content = content,
        )
    }
}

/** Readable foreground (dark ink or white) for any dynamic accent/saffron badge background. */
fun onAccentColor(bg: Color): Color = if (bg.luminance() > 0.4f) Color(0xFF1B1300) else Color.White
