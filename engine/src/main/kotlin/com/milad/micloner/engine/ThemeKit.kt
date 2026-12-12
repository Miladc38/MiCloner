package com.milad.micloner.engine

import com.milad.micloner.engine.color.ColorUtils
import com.milad.micloner.engine.color.Hct
import com.milad.micloner.engine.color.TonalPalette

/**
 * v1.5.0 #69 theme presets & "My themes".
 *
 * A theme is a few seeds (primary, optional tertiary, accent) plus a style; [scheme] turns it into every Material 3
 * colour role for light or dark. Tones and palettes come from Material Color Utilities (HCT + TonalPalette, Apache-2.0,
 * ported in engine/color); the role→tone table follows MCU `Scheme` + the M3 surface-container tokens.
 * Pure JVM, so the whole table is unit-tested for contrast.
 */
object ThemeKit {
    enum class Style { TONAL, VIBRANT, FIDELITY, MONO }

    data class Spec(
        val id: String,
        val name: String,
        val primary: Int,
        val tertiary: Int? = null,
        val accent: Int? = null,
        val style: Style = Style.TONAL,
        /** Corner radius multiplier, 0.5 (crisp) … 1.5 (very round). */
        val corners: Float = 1f,
        /** Background glow strength, 0 … 1. */
        val glow: Float = 0.6f,
        /** Second glow colour (aurora) or null for one-colour glow. */
        val aurora: Boolean = false,
        /** Neutral tint, 0 (grey) … 1 (strongly tinted surfaces). */
        val tint: Float = 0.5f,
    )

    /** Persian-inspired built-ins; "ayineh" is Mi Cloner's own hand-tuned palette and is drawn by the app itself. */
    val PRESETS: List<Spec> = listOf(
        Spec("ayineh", "Āyineh", 0xFF2E4AA8.toInt(), 0xFF14A39A.toInt(), 0xFFF0A43A.toInt(), Style.FIDELITY, 1f, 0.6f, false, 0.5f),
        Spec("firouzeh", "Firouzeh", 0xFF0E9F95.toInt(), 0xFF2E4AA8.toInt(), 0xFFF0A43A.toInt(), Style.FIDELITY, 1.1f, 0.7f, true, 0.55f),
        Spec("anar", "Anār", 0xFFB3123A.toInt(), 0xFFD4A017.toInt(), 0xFFFFC857.toInt(), Style.VIBRANT, 1f, 0.75f, true, 0.6f),
        Spec("zafaran", "Zafarān", 0xFFE8890C.toInt(), 0xFF9E1B32.toInt(), 0xFFFFD166.toInt(), Style.FIDELITY, 1.2f, 0.7f, true, 0.55f),
        Spec("yalda", "Yaldā", 0xFF4B2A8C.toInt(), 0xFFC2185B.toInt(), 0xFFFF8A65.toInt(), Style.VIBRANT, 1f, 0.85f, true, 0.7f),
        Spec("jangal", "Jangal", 0xFF2F6B3A.toInt(), 0xFFB98B2E.toInt(), 0xFFE9C46A.toInt(), Style.TONAL, 1.1f, 0.55f, false, 0.6f),
        Spec("kavir", "Kavir", 0xFFC0703E.toInt(), 0xFF2E86AB.toInt(), 0xFFF4D35E.toInt(), Style.FIDELITY, 1.3f, 0.6f, true, 0.65f),
        Spec("khazar", "Khazar", 0xFF0B5D8C.toInt(), 0xFF3BB2A0.toInt(), 0xFF9AE6E0.toInt(), Style.TONAL, 0.9f, 0.7f, true, 0.6f),
        Spec("shokufeh", "Shokufeh", 0xFFD9668A.toInt(), 0xFF6A994E.toInt(), 0xFFFFB4C6.toInt(), Style.TONAL, 1.4f, 0.65f, true, 0.6f),
        Spec("morakkab", "Morakkab", 0xFF2B2B2B.toInt(), null, 0xFFE0E0E0.toInt(), Style.MONO, 0.7f, 0.25f, false, 0f),
        // v2.0.0: three more accents
        Spec("shab", "Shab", 0xFF3949AB.toInt(), 0xFF7986CB.toInt(), 0xFFB3E5FC.toInt(), Style.TONAL, 1f, 0.8f, true, 0.7f),
        Spec("nilufar", "Nilufar", 0xFF7E57C2.toInt(), 0xFFEC407A.toInt(), 0xFFF8BBD0.toInt(), Style.VIBRANT, 1.2f, 0.7f, true, 0.6f),
        Spec("mes", "Mes", 0xFFB0603A.toInt(), 0xFF00897B.toInt(), 0xFFFFB74D.toInt(), Style.FIDELITY, 1f, 0.6f, false, 0.55f),
    )

    fun preset(id: String): Spec? = PRESETS.firstOrNull { it.id == id }

    /** Every Material 3 colour role (names as in Compose `ColorScheme`) → ARGB. */
    fun scheme(spec: Spec, dark: Boolean): Map<String, Int> {
        val src = Hct.fromInt(spec.primary)
        val h = src.hue
        val tSeed = spec.tertiary?.let(Hct::fromInt)
        val (p, s, t) = when (spec.style) {
            Style.TONAL -> Triple(TonalPalette.fromHueAndChroma(h, 40.0), TonalPalette.fromHueAndChroma(h, 16.0),
                tSeed?.let { TonalPalette.fromHueAndChroma(it.hue, 28.0) } ?: TonalPalette.fromHueAndChroma(h + 60.0, 24.0))
            Style.VIBRANT -> Triple(TonalPalette.fromHueAndChroma(h, maxOf(src.chroma, 64.0)), TonalPalette.fromHueAndChroma(h + 15.0, 24.0),
                tSeed?.let { TonalPalette.fromHueAndChroma(it.hue, maxOf(it.chroma, 40.0)) } ?: TonalPalette.fromHueAndChroma(h + 90.0, 40.0))
            Style.FIDELITY -> Triple(TonalPalette.fromHueAndChroma(h, maxOf(src.chroma, 36.0)), TonalPalette.fromHueAndChroma(h, maxOf(src.chroma / 3.0, 14.0)),
                tSeed?.let { TonalPalette.fromHueAndChroma(it.hue, maxOf(it.chroma, 32.0)) } ?: TonalPalette.fromHueAndChroma(h + 60.0, 32.0))
            Style.MONO -> Triple(TonalPalette.fromHueAndChroma(h, 0.0), TonalPalette.fromHueAndChroma(h, 0.0), TonalPalette.fromHueAndChroma(h, 0.0))
        }
        val nc = if (spec.style == Style.MONO) 0.0 else 2.0 + 8.0 * spec.tint
        val n = TonalPalette.fromHueAndChroma(h, nc)
        val nv = TonalPalette.fromHueAndChroma(h, nc * 1.6)
        val e = TonalPalette.fromHueAndChroma(25.0, 84.0)
        val m = LinkedHashMap<String, Int>()
        fun put(k: String, pal: TonalPalette, light: Int, darkTone: Int) { m[k] = pal.tone(if (dark) darkTone else light) }
        put("primary", p, 40, 80); put("onPrimary", p, 100, 20); put("primaryContainer", p, 90, 30); put("onPrimaryContainer", p, 10, 90)
        put("inversePrimary", p, 80, 40)
        put("secondary", s, 40, 80); put("onSecondary", s, 100, 20); put("secondaryContainer", s, 90, 30); put("onSecondaryContainer", s, 10, 90)
        put("tertiary", t, 40, 80); put("onTertiary", t, 100, 20); put("tertiaryContainer", t, 90, 30); put("onTertiaryContainer", t, 10, 90)
        put("error", e, 40, 80); put("onError", e, 100, 20); put("errorContainer", e, 90, 30); put("onErrorContainer", e, 10, 90)
        put("background", n, 98, 6); put("onBackground", n, 10, 90); put("surface", n, 98, 6); put("onSurface", n, 10, 90)
        put("surfaceVariant", nv, 90, 30); put("onSurfaceVariant", nv, 30, 80); put("surfaceTint", p, 40, 80)
        put("inverseSurface", n, 20, 90); put("inverseOnSurface", n, 95, 20)
        put("outline", nv, 50, 60); put("outlineVariant", nv, 80, 30)
        put("surfaceBright", n, 98, 24); put("surfaceDim", n, 87, 6)
        put("surfaceContainerLowest", n, 100, 4); put("surfaceContainerLow", n, 96, 10); put("surfaceContainer", n, 94, 12)
        put("surfaceContainerHigh", n, 92, 17); put("surfaceContainerHighest", n, 90, 22)
        put("scrim", n, 0, 0)
        // accent (Mi Cloner's "saffron" role: badges, sparkles) — kept bright enough on both backgrounds
        val acc = Hct.fromInt(spec.accent ?: t.tone(70))
        m["accent"] = Hct.from(acc.hue, acc.chroma, if (dark) maxOf(acc.tone, 70.0) else acc.tone.coerceIn(55.0, 78.0)).toInt()
        m["glow"] = (if (dark) t.tone(70) else p.tone(50))
        m["glow2"] = (if (dark) p.tone(60) else t.tone(60))
        return m
    }

    /** WCAG contrast ratio of two opaque colours. */
    fun contrast(a: Int, b: Int): Double {
        val la = ColorUtils.yFromLstar(ColorUtils.lstarFromArgb(a)); val lb = ColorUtils.yFromLstar(ColorUtils.lstarFromArgb(b))
        val hi = maxOf(la, lb); val lo = minOf(la, lb)
        return (hi + 5.0) / (lo + 5.0)
    }

    /** A fresh id for "My themes". */
    fun newId(): String = "my:" + java.util.UUID.randomUUID().toString().take(8)
}
