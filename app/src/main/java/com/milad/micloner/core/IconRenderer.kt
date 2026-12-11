package com.milad.micloner.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.milad.micloner.engine.ICON_DENSITIES
import com.milad.micloner.engine.IconPngs
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin

/** Icon masks offered in the editor (expressive M3 shapes). */
enum class IconShape {
    ORIGINAL, SQUIRCLE, CIRCLE, COOKIE, SUNNY, CLOVER, GEM, ARCH,
    // v1.4.0: classic launcher shapes (Nova / Pixel style) + a heart
    SQUARE, ROUNDED_SQUARE, TEARDROP, CYLINDER, PEBBLE, HEART,
}

data class IconStyle(
    val shape: IconShape = IconShape.ORIGINAL,
    /** ARGB tint, or null. */
    val tint: Int? = null,
    val tintStrength: Float = 0.75f,
    /** Hue rotation in degrees, -180..180. */
    val hue: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    /** Number badge (1..99) or null. */
    val badge: Int? = null,
    val badgeColor: Int = 0xFF14A39A.toInt(),
    /** Fill behind transparent icons when a shape mask is used. */
    val backdrop: Int = Color.WHITE,
    /** 0 = greyscale, 1 = unchanged. */
    val saturation: Float = 1f,
    /** v1.3.1 S9: with the launcher's own shape, also write adaptive layers (+ monochrome for themed icons). */
    val adaptive: Boolean = true,
    /** v1.5.0 #61 text / emoji badge ("W", "Biz", "💼"); wins over the number when set. */
    val badgeText: String? = null,
    /** v1.5.0 #62 brightness and contrast, -0.5 … 0.5 (0 = unchanged). */
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    /** v1.5.0 #63 background designer: "none" (as before), "solid", "gradient", "radial", "two_tone". */
    val bgStyle: String = "none",
    val bgColor2: Int = 0xFF2E4AA8.toInt(),
    /** Gradient / split angle in degrees. */
    val bgAngle: Float = 135f,
) {
    val hasBadge: Boolean get() = badge != null || !badgeText.isNullOrBlank()
    val designedBackground: Boolean get() = bgStyle != "none"

    /** Adaptive output applies only with the launcher's shape (our 8 shapes are fixed PNGs). */
    val wantsAdaptive: Boolean get() = adaptive && shape == IconShape.ORIGINAL

    fun toJson(): String = org.json.JSONObject().apply {
        put("shape", shape.name); put("tint", tint ?: org.json.JSONObject.NULL); put("tintStrength", tintStrength.toDouble())
        put("hue", hue.toDouble()); put("flipH", flipH); put("flipV", flipV); put("badge", badge ?: org.json.JSONObject.NULL)
        put("badgeColor", badgeColor); put("backdrop", backdrop); put("saturation", saturation.toDouble()); put("adaptive", adaptive)
        badgeText?.let { put("badgeText", it) }; put("brightness", brightness.toDouble()); put("contrast", contrast.toDouble())
        put("bgStyle", bgStyle); put("bgColor2", bgColor2); put("bgAngle", bgAngle.toDouble())
    }.toString()

    companion object {
        fun fromJson(s: String?): IconStyle? = runCatching {
            val o = org.json.JSONObject(s!!)
            IconStyle(
                shape = runCatching { IconShape.valueOf(o.optString("shape")) }.getOrDefault(IconShape.ORIGINAL),
                tint = if (o.isNull("tint") || !o.has("tint")) null else o.getInt("tint"),
                tintStrength = o.optDouble("tintStrength", 0.45).toFloat(),
                hue = o.optDouble("hue", 0.0).toFloat(),
                flipH = o.optBoolean("flipH"), flipV = o.optBoolean("flipV"),
                badge = if (o.isNull("badge") || !o.has("badge")) null else o.getInt("badge"),
                badgeColor = o.optInt("badgeColor", 0xFF14A39A.toInt()),
                backdrop = o.optInt("backdrop", Color.WHITE),
                saturation = o.optDouble("saturation", 1.0).toFloat(),
                // clones made before 1.3.1 keep their flat icon on rebuild
                adaptive = o.optBoolean("adaptive", false),
                badgeText = o.optString("badgeText", "").takeIf { it.isNotBlank() },
                brightness = o.optDouble("brightness", 0.0).toFloat().coerceIn(-0.5f, 0.5f),
                contrast = o.optDouble("contrast", 0.0).toFloat().coerceIn(-0.5f, 0.5f),
                bgStyle = o.optString("bgStyle", "none"),
                bgColor2 = o.optInt("bgColor2", 0xFF2E4AA8.toInt()),
                bgAngle = o.optDouble("bgAngle", 135.0).toFloat(),
            )
        }.getOrNull()
    }
}

/** Built-in icon presets. [badge] true = number badge with the clone's own index. */
enum class BuiltInPreset(val nameRes: Int, private val make: () -> IconStyle, val badge: Boolean = true) {
    MIRROR(com.milad.micloner.R.string.preset_mirror, { IconStyle(flipH = true, badgeColor = 0xFF2E4AA8.toInt()) }),
    NEON(com.milad.micloner.R.string.preset_neon, {
        IconStyle(shape = IconShape.SUNNY, tint = 0xFF00E5FF.toInt(), tintStrength = 0.5f, hue = 40f, backdrop = 0xFF0B1030.toInt(), badgeColor = 0xFFFF2E93.toInt())
    }),
    MONO(com.milad.micloner.R.string.preset_mono, { IconStyle(shape = IconShape.CIRCLE, saturation = 0f, badgeColor = 0xFF1C1E2B.toInt()) }),
    SAFFRON(com.milad.micloner.R.string.preset_saffron, {
        IconStyle(shape = IconShape.COOKIE, tint = 0xFFF0A43A.toInt(), tintStrength = 0.5f, backdrop = 0xFFFFF4E0.toInt(), badgeColor = 0xFFB86A00.toInt())
    }),
    NIGHT(com.milad.micloner.R.string.preset_night, {
        IconStyle(shape = IconShape.SQUIRCLE, tint = 0xFF1C1E2B.toInt(), tintStrength = 0.55f, saturation = 0.7f, backdrop = 0xFF0E1222.toInt(), badgeColor = 0xFF5B7BFF.toInt())
    }),
    PASTEL(com.milad.micloner.R.string.preset_pastel, {
        IconStyle(shape = IconShape.CLOVER, tint = 0xFFF8BBD0.toInt(), tintStrength = 0.35f, saturation = 0.6f, backdrop = 0xFFFFF7FA.toInt(), badgeColor = 0xFFE0566F.toInt())
    }),
    TWIN(com.milad.micloner.R.string.preset_twin, { IconStyle(shape = IconShape.GEM, hue = 180f, badgeColor = 0xFF14A39A.toInt()) });

    fun style(index: Int): IconStyle = make().let { if (badge) it.copy(badge = index) else it }
}

/** Distinct colour for clone [i] of [n] in a batch (evenly spread hues). */
fun batchColor(i: Int, n: Int, saturation: Float = 0.62f, value: Float = 0.92f): Int =
    Color.HSVToColor(floatArrayOf(((i * 360f / n.coerceAtLeast(1)) + 200f) % 360f, saturation, value))

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
object IconRenderer {
    const val SIZE = 192

    fun polygon(shape: IconShape): RoundedPolygon? = when (shape) {
        IconShape.ORIGINAL -> null
        IconShape.SQUIRCLE -> MaterialShapes.Square
        IconShape.CIRCLE -> MaterialShapes.Circle
        IconShape.COOKIE -> MaterialShapes.Cookie9Sided
        IconShape.SUNNY -> MaterialShapes.Sunny
        IconShape.CLOVER -> MaterialShapes.Clover4Leaf
        IconShape.GEM -> MaterialShapes.Gem
        IconShape.ARCH -> MaterialShapes.Arch
        IconShape.HEART -> MaterialShapes.Heart
        IconShape.SQUARE, IconShape.ROUNDED_SQUARE, IconShape.TEARDROP, IconShape.CYLINDER, IconShape.PEBBLE -> null
    }

    /** v1.4.0 classic shapes drawn as plain paths (0..size). */
    private fun classicPath(shape: IconShape, size: Float): Path? {
        val p = Path()
        val r = RectF(0f, 0f, size, size)
        when (shape) {
            IconShape.SQUARE -> p.addRect(r, Path.Direction.CW)
            IconShape.ROUNDED_SQUARE -> p.addRoundRect(r, size * 0.22f, size * 0.22f, Path.Direction.CW)
            IconShape.TEARDROP -> { val h = size / 2; val k = size * 0.1f
                p.addRoundRect(r, floatArrayOf(h, h, h, h, k, k, h, h), Path.Direction.CW) }
            IconShape.CYLINDER -> { val rx = size / 2; val ry = size * 0.17f
                p.addRoundRect(r, floatArrayOf(rx, ry, rx, ry, rx, ry, rx, ry), Path.Direction.CW) }
            IconShape.PEBBLE -> {
                // organic rounded blob, slightly wider at the top-start like a river pebble
                val s = size
                p.moveTo(0.50f * s, 0.02f * s)
                p.cubicTo(0.80f * s, 0.00f * s, 1.00f * s, 0.18f * s, 0.99f * s, 0.48f * s)
                p.cubicTo(0.98f * s, 0.80f * s, 0.80f * s, 1.00f * s, 0.50f * s, 0.99f * s)
                p.cubicTo(0.18f * s, 0.98f * s, 0.00f * s, 0.80f * s, 0.01f * s, 0.50f * s)
                p.cubicTo(0.02f * s, 0.16f * s, 0.20f * s, 0.04f * s, 0.50f * s, 0.02f * s)
                p.close()
            }
            else -> return null
        }
        return p
    }

    /**
     * v1.4.0 vivid tint. 1.3 drew the colour on top (SRC_ATOP at partial alpha) — that greys colours out ("washed out").
     * On Android 10+ we use the COLOR blend mode: the icon keeps its light/dark detail and takes the tint's hue and
     * saturation, so colours stay rich. Older phones keep the 1.3 overlay.
     */
    fun tintPaint(t: Int, strength: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = t
        alpha = (strength.coerceIn(0f, 1f) * 255).toInt()
        if (android.os.Build.VERSION.SDK_INT >= 29) blendMode = android.graphics.BlendMode.COLOR
        else xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    }

    /** Shape path scaled to fill [size]x[size]. */
    fun maskPath(shape: IconShape, size: Float): Path? {
        classicPath(shape, size)?.let { return it }
        val poly = polygon(shape) ?: return null
        val p = poly.toPath(Path())
        val b = RectF(); p.computeBounds(b, true)
        val m = Matrix()
        m.setRectToRect(b, RectF(0f, 0f, size, size), Matrix.ScaleToFit.FILL)
        p.transform(m)
        return p
    }

    /** Rasterise an app icon drawable. Adaptive icons are drawn unmasked (full bleed) when [fullBleed]. */
    fun drawableToBitmap(d: Drawable, size: Int = SIZE, fullBleed: Boolean = false): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (fullBleed && d is AdaptiveIconDrawable) {
            val inset = size / 4
            d.background?.let { it.setBounds(-inset, -inset, size + inset, size + inset); it.draw(c) }
            d.foreground?.let { it.setBounds(-inset, -inset, size + inset, size + inset); it.draw(c) }
        } else {
            d.setBounds(0, 0, size, size); d.draw(c)
        }
        return bmp
    }

    private fun hueMatrix(degrees: Float): ColorMatrix {
        val a = Math.toRadians(degrees.toDouble())
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val lr = 0.213f; val lg = 0.715f; val lb = 0.072f
        return ColorMatrix(floatArrayOf(
            lr + c * (1 - lr) + s * (-lr), lg + c * (-lg) + s * (-lg), lb + c * (-lb) + s * (1 - lb), 0f, 0f,
            lr + c * (-lr) + s * 0.143f, lg + c * (1 - lg) + s * 0.140f, lb + c * (-lb) + s * (-0.283f), 0f, 0f,
            lr + c * (-lr) + s * (-(1 - lr)), lg + c * (-lg) + s * lg, lb + c * (1 - lb) + s * lb, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ))
    }

    /**
     * v1.5.0 #62 colour matrix: saturation → hue → contrast → brightness (same order and formulas as TwinnDroid's
     * IconFactory.colorMatrix — standard ColorMatrix maths, written here independently).
     */
    fun colorMatrix(style: IconStyle): ColorMatrix? {
        if (style.hue == 0f && style.saturation == 1f && style.contrast == 0f && style.brightness == 0f) return null
        val m = ColorMatrix()
        if (style.saturation != 1f) m.setSaturation(style.saturation.coerceIn(0f, 2f))
        if (style.hue != 0f) m.postConcat(hueMatrix(style.hue))
        if (style.contrast != 0f) {
            val k = 1f + style.contrast * 2f
            val t = 128f * (1f - k)
            m.postConcat(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, t, 0f, k, 0f, 0f, t, 0f, 0f, k, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        }
        if (style.brightness != 0f) {
            val b = style.brightness * 255f
            m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, b, 0f, 1f, 0f, 0f, b, 0f, 0f, 1f, 0f, b, 0f, 0f, 0f, 1f, 0f)))
        }
        return m
    }

    /** v1.5.0 #63: the designed background (solid, linear gradient, radial glow or a diagonal two-tone split). */
    fun drawDesignedBackground(c: Canvas, s: Float, style: IconStyle) {
        val a = Math.toRadians(style.bgAngle.toDouble())
        val dx = (cos(a) * s / 2).toFloat(); val dy = (sin(a) * s / 2).toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style.bgStyle) {
            "gradient" -> { p.shader = android.graphics.LinearGradient(s / 2 - dx, s / 2 - dy, s / 2 + dx, s / 2 + dy, style.backdrop, style.bgColor2, android.graphics.Shader.TileMode.CLAMP); c.drawRect(0f, 0f, s, s, p) }
            "radial" -> { p.shader = android.graphics.RadialGradient(s * 0.42f, s * 0.36f, s * 0.78f, style.backdrop, style.bgColor2, android.graphics.Shader.TileMode.CLAMP); c.drawRect(0f, 0f, s, s, p) }
            "two_tone" -> {
                c.drawColor(style.backdrop)
                c.save(); c.rotate(style.bgAngle - 135f, s / 2, s / 2)
                val path = Path().apply { moveTo(s * 2, -s); lineTo(s * 2, s * 2); lineTo(-s, s * 2); close() }
                p.color = style.bgColor2; c.drawPath(path, p); c.restore()
            }
            else -> c.drawColor(style.backdrop)
        }
    }

    /**
     * @param source square-ish bitmap: the app icon (full-bleed if adaptive) or a cropped gallery image.
     * @param sourceIsMasked true when [source] already carries the system mask (original drawable).
     */
    fun render(source: Bitmap, style: IconStyle, size: Int = SIZE): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val s = size.toFloat()
        val mask = maskPath(style.shape, s)

        val layer = c.saveLayer(0f, 0f, s, s, null)
        if (mask != null) {
            c.clipPath(mask)
            if (style.designedBackground) drawDesignedBackground(c, s, style) else c.drawColor(style.backdrop)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        colorMatrix(style)?.let { paint.colorFilter = ColorMatrixColorFilter(it) }
        c.save()
        c.scale(if (style.flipH) -1f else 1f, if (style.flipV) -1f else 1f, s / 2, s / 2)
        val dst = RectF(0f, 0f, s, s)
        c.drawBitmap(source, null, dst, paint)
        c.restore()
        style.tint?.let { t ->
            c.drawRect(dst, tintPaint(t, style.tintStrength))
            // COLOR blend also paints transparent pixels; without a shape mask, cut back to the icon's own alpha.
            if (mask == null && android.os.Build.VERSION.SDK_INT >= 29) {
                c.save()
                c.scale(if (style.flipH) -1f else 1f, if (style.flipV) -1f else 1f, s / 2, s / 2)
                c.drawBitmap(source, null, dst, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
                c.restore()
            }
        }
        c.restoreToCount(layer)

        if (!style.badgeText.isNullOrBlank()) drawTextBadge(c, s, style.badgeText, style.badgeColor)
        else style.badge?.let { n -> drawBadge(c, s, n, style.badgeColor) }
        return out
    }

    /** v1.5.0 #61: letters or emoji in a circle (1–2 characters) or a pill (longer), bottom-end corner. */
    private fun drawTextBadge(c: Canvas, s: Float, raw: String, color: Int, cx0: Float? = null, cy0: Float? = null, r0: Float? = null, mono: Boolean = false) {
        val text = badgeLabel(raw)
        val r = r0 ?: s * 0.2f
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val glyphs = java.text.BreakIterator.getCharacterInstance().let { b -> b.setText(text); var n = 0; while (b.next() != java.text.BreakIterator.DONE) n++; n }
            textSize = r * (if (glyphs <= 1) 1.25f else if (glyphs == 2) 0.95f else 0.85f)
        }
        val w = tp.measureText(text)
        val half = maxOf(r, w / 2 + r * 0.45f).coerceAtMost(s * 0.46f)
        val cx = cx0 ?: (s - half - s * 0.02f); val cy = cy0 ?: (s - r - s * 0.02f)
        if (!mono) c.drawRoundRect(RectF(cx - half - s * 0.025f, cy - r - s * 0.025f, cx + half + s * 0.025f, cy + r + s * 0.025f), r + s * 0.025f, r + s * 0.025f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE })
        c.drawRoundRect(RectF(cx - half, cy - r, cx + half, cy + r), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = if (mono) Color.WHITE else color })
        val lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255
        tp.color = if (lum > 0.62) 0xFF101322.toInt() else Color.WHITE
        if (mono) tp.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        if (w > half * 2 - r * 0.3f) tp.textScaleX = ((half * 2 - r * 0.3f) / w).coerceIn(0.6f, 1f)
        val fm = tp.fontMetrics
        c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2, tp)
    }

    /** Up to 4 user-perceived characters (an emoji with modifiers counts as one). */
    fun badgeLabel(raw: String): String {
        val t = raw.trim()
        val b = java.text.BreakIterator.getCharacterInstance(); b.setText(t)
        var end = 0; var n = 0
        while (n < 4) { val nx = b.next(); if (nx == java.text.BreakIterator.DONE) break; end = nx; n++ }
        return t.substring(0, end)
    }

    private fun drawBadge(c: Canvas, s: Float, n: Int, color: Int) {
        val r = s * 0.2f
        drawBadgeAt(c, s - r - s * 0.02f, s - r - s * 0.02f, r, s, n, color)
    }

    private fun drawBadgeAt(c: Canvas, cx: Float, cy: Float, r: Float, s: Float, n: Int, color: Int) {
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE }
        c.drawCircle(cx, cy, r + s * 0.025f, ring)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        c.drawCircle(cx, cy, r, fill)
        val lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = if (lum > 0.62) 0xFF101322.toInt() else Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = r * (if (n >= 10) 1.05f else 1.3f)
        }
        val fm = text.fontMetrics
        c.drawText(n.toString(), cx, cy - (fm.ascent + fm.descent) / 2, text)
    }

    // ---- v1.3.1 S9: adaptive layers ----------------------------------------------------------------

    private fun stylePaint(style: IconStyle): Paint {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        colorMatrix(style)?.let { paint.colorFilter = ColorMatrixColorFilter(it) }
        return paint
    }

    /** One 108 dp layer at [px]: the drawable full-bleed, with the style's colour/flip/tint. */
    private fun layer(d: Drawable?, px: Int, style: IconStyle, opaqueFallback: Int?): Bitmap {
        val raw = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        Canvas(raw).let { c -> if (d != null) { d.setBounds(0, 0, px, px); d.draw(c) } else opaqueFallback?.let { c.drawColor(it) } }
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val s = px.toFloat()
        val l = c.saveLayer(0f, 0f, s, s, null)
        c.save(); c.scale(if (style.flipH) -1f else 1f, if (style.flipV) -1f else 1f, s / 2, s / 2)
        c.drawBitmap(raw, 0f, 0f, stylePaint(style)); c.restore()
        style.tint?.let { t ->
            // adaptive layers have transparent areas (foreground) → keep the alpha-preserving overlay here
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t; alpha = (style.tintStrength.coerceIn(0f, 1f) * 255).toInt(); xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
            c.drawRect(0f, 0f, s, s, tp)
        }
        c.restoreToCount(l)
        raw.recycle()
        return out
    }

    /** Badge inside the 66 dp safe zone (fully visible under any launcher mask). */
    private fun adaptiveBadge(c: Canvas, px: Int, n: Int, color: Int, mono: Boolean) {
        val visible = px * 72f / 108f
        val r = visible * 0.17f
        val off = visible * 0.22f
        val cx = px / 2f + off; val cy = px / 2f + off
        if (!mono) { drawBadgeAt(c, cx, cy, r, visible, n, color); return }
        // themed icon: solid disc with the number cut out (the system tints it)
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE })
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = r * (if (n >= 10) 1.05f else 1.3f); xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        val fm = text.fontMetrics
        c.drawText(n.toString(), cx, cy - (fm.ascent + fm.descent) / 2, text)
    }

    /** Text badge inside the 66 dp safe zone (adaptive layers / themed icon cut-out). */
    private fun adaptiveTextBadge(c: Canvas, px: Int, text: String, color: Int, mono: Boolean) {
        val visible = px * 72f / 108f
        val r = visible * 0.17f
        val off = visible * 0.22f
        drawTextBadge(c, px.toFloat(), text, color, px / 2f + off - (badgeLabel(text).length.coerceAtLeast(2) - 2) * r * 0.25f, px / 2f + off, r, mono)
    }

    /** v1.5.0 #63: only the foreground of an adaptive icon, full-bleed (so the designed background shows). */
    fun foregroundOnly(d: Drawable, size: Int = SIZE): Bitmap? {
        if (d !is AdaptiveIconDrawable) return null
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val inset = size / 4
        d.foreground?.let { it.setBounds(-inset, -inset, size + inset, size + inset); it.draw(Canvas(bmp)) }
        return bmp
    }

    /**
     * Adaptive layers for a source [AdaptiveIconDrawable] (null for legacy icons — those keep the flat PNG).
     * Monochrome = the app's own monochrome layer (API 33) or else the foreground's alpha.
     */
    fun adaptiveLayers(d: Drawable?, style: IconStyle): com.milad.micloner.engine.AdaptiveIconPngs? {
        if (d !is AdaptiveIconDrawable || !style.wantsAdaptive) return null
        val monoSrc = if (android.os.Build.VERSION.SDK_INT >= 33) d.monochrome else null
        val fg = LinkedHashMap<String, ByteArray>(); val bg = LinkedHashMap<String, ByteArray>(); val mono = LinkedHashMap<String, ByteArray>()
        for ((q, px) in com.milad.micloner.engine.ADAPTIVE_LAYER_PX) {
            val b = if (style.designedBackground) Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { drawDesignedBackground(Canvas(it), px.toFloat(), style) }
                else layer(d.background, px, style, Color.WHITE)
            val f = layer(d.foreground, px, style, null)
            if (!style.badgeText.isNullOrBlank()) adaptiveTextBadge(Canvas(f), px, style.badgeText, style.badgeColor, mono = false)
            else style.badge?.let { adaptiveBadge(Canvas(f), px, it, style.badgeColor, mono = false) }
            val m = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val mc = Canvas(m)
            val white = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = android.graphics.PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN) }
            if (monoSrc != null) {
                val raw = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                monoSrc.setBounds(0, 0, px, px); monoSrc.draw(Canvas(raw))
                mc.save(); mc.scale(if (style.flipH) -1f else 1f, if (style.flipV) -1f else 1f, px / 2f, px / 2f)
                mc.drawBitmap(raw, 0f, 0f, white); mc.restore(); raw.recycle()
            } else {
                // foreground alpha (badge excluded; it's drawn as a cut-out disc below)
                val fgPlain = layer(d.foreground, px, style.copy(tint = null), null)
                mc.drawBitmap(fgPlain, 0f, 0f, white); fgPlain.recycle()
            }
            if (!style.badgeText.isNullOrBlank()) adaptiveTextBadge(mc, px, style.badgeText, style.badgeColor, mono = true)
            else style.badge?.let { adaptiveBadge(mc, px, it, style.badgeColor, mono = true) }
            bg[q] = toPng(b); fg[q] = toPng(f); mono[q] = toPng(m)
            b.recycle(); f.recycle(); m.recycle()
        }
        return com.milad.micloner.engine.AdaptiveIconPngs(fg, bg, mono)
    }

    fun toPng(bmp: Bitmap): ByteArray = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    /** One PNG per launcher density, downscaled from the 192px master. */
    fun densityPngs(master: Bitmap, adaptive: com.milad.micloner.engine.AdaptiveIconPngs? = null): IconPngs = IconPngs(
        ICON_DENSITIES.mapValues { (_, px) ->
            val scaled = if (master.width == px) master else Bitmap.createScaledBitmap(master, px, px, true)
            toPng(scaled)
        },
        adaptive,
    )

    /** Center-crop any bitmap to a square. */
    fun squareCrop(b: Bitmap): Bitmap {
        val side = minOf(b.width, b.height)
        return Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
    }
}
