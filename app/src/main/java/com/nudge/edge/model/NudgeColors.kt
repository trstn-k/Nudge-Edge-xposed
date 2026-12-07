package com.nudge.edge.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * User-customisable colors for the volume slider HUD and the edge pops.
 *
 * Dark and Light Mode each keep their own [ColorPalette]. Two color modes, chosen with
 * [NudgeSettings.advancedColors]:
 *  - Simple (default): one base color (housing + edge pops) and one accent color (slider fill).
 *    Track and icon colors are derived from the base, the icon on the fill from the accent.
 *  - Advanced: every slot is picked individually.
 *
 * Every custom color is nullable: `null` means "use the stock color", which for the HUD still follows
 * [NudgeSettings.lightMode]. The stock values below are exactly the constants that used to be hardcoded
 * in VolumeSliderHud / EdgePopCanvas, so nothing changes until the user picks a color.
 *
 * All values are ARGB ints (android.graphics.Color layout); this file is plain Kotlin so it can be unit tested.
 */
object NudgeColorDefaults {
    const val HUD_HOUSING_DARK: Int = 0xFF000000.toInt()
    const val HUD_HOUSING_LIGHT: Int = 0xFFFFFFFF.toInt()

    const val HUD_TRACK: Int = 0xFF2C2C2E.toInt()

    const val HUD_FILL_DARK: Int = 0xFFFFFFFF.toInt()
    const val HUD_FILL_LIGHT: Int = 0xFF000000.toInt()

    /** Icon / counter drawn over the unfilled track. */
    const val HUD_ICON_DARK: Int = 0xFFFFFFFF.toInt()
    const val HUD_ICON_LIGHT: Int = 0xFF1C1C1E.toInt()

    /** Icon / counter drawn over the filled part of the pill. */
    const val HUD_ICON_ON_FILL_DARK: Int = 0xFF6E6E73.toInt()
    const val HUD_ICON_ON_FILL_LIGHT: Int = 0xFFFFFFFF.toInt()

    const val EDGE_POP: Int = 0xFF000000.toInt()
}

/** Resolved (never null) HUD palette, ARGB ints. */
data class HudColors(
    val housing: Int,
    val track: Int,
    val fill: Int,
    val icon: Int,
    val iconOnFill: Int
) {
    companion object {
        fun stock(lightMode: Boolean): HudColors = if (lightMode) {
            HudColors(
                housing = NudgeColorDefaults.HUD_HOUSING_LIGHT,
                track = NudgeColorDefaults.HUD_TRACK,
                fill = NudgeColorDefaults.HUD_FILL_LIGHT,
                icon = NudgeColorDefaults.HUD_ICON_LIGHT,
                iconOnFill = NudgeColorDefaults.HUD_ICON_ON_FILL_LIGHT
            )
        } else {
            HudColors(
                housing = NudgeColorDefaults.HUD_HOUSING_DARK,
                track = NudgeColorDefaults.HUD_TRACK,
                fill = NudgeColorDefaults.HUD_FILL_DARK,
                icon = NudgeColorDefaults.HUD_ICON_DARK,
                iconOnFill = NudgeColorDefaults.HUD_ICON_ON_FILL_DARK
            )
        }
    }
}

/**
 * The colors of one theme. Dark and Light Mode each have their own palette
 * ([NudgeSettings.darkPalette] / [NudgeSettings.lightPalette]); null = stock color of that mode.
 * Simple mode uses [baseColor] / [accentColor], advanced mode the per-slot colors.
 */
data class ColorPalette(
    val baseColor: Int? = null,
    val accentColor: Int? = null,
    val hudHousingColor: Int? = null,
    val hudTrackColor: Int? = null,
    val hudFillColor: Int? = null,
    val hudIconColor: Int? = null,
    val hudIconOnFillColor: Int? = null,
    val edgePopColor: Int? = null
) {
    val hasSimpleColors: Boolean
        get() = baseColor != null || accentColor != null

    val hasAdvancedOverrides: Boolean
        get() = hudHousingColor != null || hudTrackColor != null || hudFillColor != null ||
            hudIconColor != null || hudIconOnFillColor != null || edgePopColor != null

    fun hasCustomColors(advanced: Boolean): Boolean = if (advanced) hasAdvancedOverrides else hasSimpleColors

    fun hudColors(lightMode: Boolean, advanced: Boolean): HudColors {
        val stock = HudColors.stock(lightMode)
        if (advanced) {
            return HudColors(
                housing = hudHousingColor ?: stock.housing,
                track = hudTrackColor ?: stock.track,
                fill = hudFillColor ?: stock.fill,
                icon = hudIconColor ?: stock.icon,
                iconOnFill = hudIconOnFillColor ?: stock.iconOnFill
            )
        }
        val base = baseColor
        val accent = accentColor
        return HudColors(
            housing = base ?: stock.housing,
            track = base?.let { NudgeColorDerivation.track(it, lightMode) } ?: stock.track,
            fill = accent ?: stock.fill,
            icon = base?.let { NudgeColorDerivation.icon(it, lightMode) } ?: stock.icon,
            iconOnFill = accent?.let { NudgeColorDerivation.onAccent(it) } ?: stock.iconOnFill
        )
    }

    fun edgePopColor(advanced: Boolean): Int =
        (if (advanced) edgePopColor else baseColor) ?: NudgeColorDefaults.EDGE_POP

    /** The accent (simple) or custom fill (advanced); null while the stock fill is used. */
    fun customAccentColor(advanced: Boolean): Int? = if (advanced) hudFillColor else accentColor

    /**
     * First switch to advanced: start from what simple mode shows. Only colors the user actually picked
     * are copied, so stock slots keep their stock value. A palette that already has advanced colors is kept.
     */
    fun seededForAdvanced(lightMode: Boolean): ColorPalette {
        if (hasAdvancedOverrides || !hasSimpleColors) return this
        val simple = hudColors(lightMode, advanced = false)
        return copy(
            hudHousingColor = baseColor?.let { simple.housing },
            hudTrackColor = baseColor?.let { simple.track },
            hudIconColor = baseColor?.let { simple.icon },
            edgePopColor = baseColor,
            hudFillColor = accentColor?.let { simple.fill },
            hudIconOnFillColor = accentColor?.let { simple.iconOnFill }
        )
    }
}

/** Palette of the given theme (default: the active one). */
fun NudgeSettings.palette(light: Boolean = lightMode): ColorPalette = if (light) lightPalette else darkPalette

fun NudgeSettings.hudColors(light: Boolean = lightMode): HudColors = palette(light).hudColors(light, advancedColors)

fun NudgeSettings.edgePopColor(light: Boolean = lightMode): Int = palette(light).edgePopColor(advancedColors)

val NudgeSettings.resolvedEdgePopColor: Int
    get() = edgePopColor(lightMode)

/** The user's accent (simple mode) or custom fill (advanced mode); null while the stock fill is used. */
fun NudgeSettings.customAccentColor(light: Boolean = lightMode): Int? = palette(light).customAccentColor(advancedColors)

/** True when the active theme's palette has any custom color in the active color mode. */
val NudgeSettings.hasCustomColors: Boolean
    get() = palette().hasCustomColors(advancedColors)

/**
 * Simple-mode color math. Shifts lightness in HSL so a tinted base gives a tinted track and icon,
 * and checks WCAG contrast so icons never disappear into the track or the fill.
 */
object NudgeColorDerivation {
    private const val TRACK_STEP = 0.16f
    private const val ICON_LIGHT_L = 0.95f
    private const val ICON_DARK_L = 0.12f
    private const val MIN_ICON_CONTRAST = 3.0

    /** Dark mode: a lighter version of the housing; light mode: a darker one (flipped if there is no room). */
    fun track(housing: Int, lightMode: Boolean): Int {
        val hsl = toHsl(housing)
        val direction = if (lightMode) -1f else 1f
        var l = hsl[2] + direction * TRACK_STEP
        if (l < 0.04f || l > 0.96f) l = hsl[2] - direction * TRACK_STEP
        return fromHsl(hsl[0], hsl[1], l.coerceIn(0f, 1f), alpha(housing))
    }

    /**
     * Icon on the track: a much lighter (dark mode) or much darker (light mode) version of the housing,
     * switched to the other end when it would not stand out from the track.
     */
    fun icon(housing: Int, lightMode: Boolean): Int {
        val track = track(housing, lightMode)
        val hsl = toHsl(housing)
        val preferred = fromHsl(hsl[0], hsl[1], if (lightMode) ICON_DARK_L else ICON_LIGHT_L, 0xFF)
        val other = fromHsl(hsl[0], hsl[1], if (lightMode) ICON_LIGHT_L else ICON_DARK_L, 0xFF)
        return pickContrasting(track, preferred, other)
    }

    /** Icon on the fill: darker version of a light accent, light version of a dark accent. */
    fun onAccent(accent: Int): Int {
        val hsl = toHsl(accent)
        val darker = fromHsl(hsl[0], hsl[1], hsl[2] * 0.44f, 0xFF)
        val lighter = fromHsl(hsl[0], hsl[1], ICON_LIGHT_L, 0xFF)
        return if (luminance(accent) > 0.4) {
            pickContrasting(accent, darker, fromHsl(hsl[0], hsl[1], ICON_DARK_L, 0xFF))
        } else {
            pickContrasting(accent, lighter, fromHsl(hsl[0], hsl[1], ICON_DARK_L, 0xFF))
        }
    }

    private fun pickContrasting(background: Int, preferred: Int, fallback: Int): Int {
        val first = contrast(background, preferred)
        if (first >= MIN_ICON_CONTRAST) return preferred
        return if (contrast(background, fallback) > first) fallback else preferred
    }

    /** WCAG contrast ratio (alpha ignored). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** WCAG relative luminance (alpha ignored). */
    fun luminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(red(argb)) + 0.7152 * channel(green(argb)) + 0.0722 * channel(blue(argb))
    }

    /** [h (0..360), s, l] */
    fun toHsl(argb: Int): FloatArray {
        val r = red(argb) / 255f
        val g = green(argb) / 255f
        val b = blue(argb) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val l = (maxC + minC) / 2f
        val d = maxC - minC
        if (d == 0f) return floatArrayOf(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (maxC) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        return floatArrayOf(if (h < 0f) h + 360f else h, s.coerceIn(0f, 1f), l)
    }

    fun fromHsl(h: Float, s: Float, l: Float, alpha: Int): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun to255(v: Float) = Math.round((v + m) * 255f).coerceIn(0, 255)
        return (alpha.coerceIn(0, 255) shl 24) or (to255(r) shl 16) or (to255(g) shl 8) or to255(b)
    }

    private fun alpha(argb: Int) = (argb ushr 24) and 0xFF
    private fun red(argb: Int) = (argb shr 16) and 0xFF
    private fun green(argb: Int) = (argb shr 8) and 0xFF
    private fun blue(argb: Int) = argb and 0xFF
}
