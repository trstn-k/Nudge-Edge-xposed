package com.nudge.edge

import com.nudge.edge.model.ColorPalette
import com.nudge.edge.model.HudColors
import com.nudge.edge.model.NudgeColorDerivation
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.model.customAccentColor
import com.nudge.edge.model.hasCustomColors
import com.nudge.edge.model.hudColors
import com.nudge.edge.model.palette
import com.nudge.edge.model.resolvedEdgePopColor
import com.nudge.edge.ui.settings.formatArgbHex
import com.nudge.edge.ui.settings.parseArgbHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NudgeColorsTest {

    private val samples = listOf(
        0xFF000000, 0xFFFFFFFF, 0xFF1C1C1E, 0xFF2C2C2E, 0xFF636366, 0xFF808080, 0xFFBDBDBD,
        0xFF0A84FF, 0xFF64D2FF, 0xFF30D158, 0xFFFF9F0A, 0xFFFF453A, 0xFFBF5AF2, 0xFF003366,
        0xFFFFEB3B, 0x99000000
    ).map { it.toInt() }

    @Test
    fun stockDarkPaletteMatchesLegacyConstants() {
        for (advanced in listOf(false, true)) {
            val settings = NudgeSettings(advancedColors = advanced)
            val colors = settings.hudColors()
            assertEquals(0xFF000000.toInt(), colors.housing)
            assertEquals(0xFF2C2C2E.toInt(), colors.track)
            assertEquals(0xFFFFFFFF.toInt(), colors.fill)
            assertEquals(0xFFFFFFFF.toInt(), colors.icon)
            assertEquals(0xFF6E6E73.toInt(), colors.iconOnFill)
            assertEquals(0xFF000000.toInt(), settings.resolvedEdgePopColor)
            assertFalse(settings.hasCustomColors)
            assertNull(settings.customAccentColor())
        }
    }

    @Test
    fun stockLightPaletteMatchesLegacyLightMode() {
        for (advanced in listOf(false, true)) {
            val settings = NudgeSettings(lightMode = true, advancedColors = advanced)
            val colors = settings.hudColors()
            assertEquals(0xFFFFFFFF.toInt(), colors.housing)
            assertEquals(0xFF2C2C2E.toInt(), colors.track)
            assertEquals(0xFF000000.toInt(), colors.fill)
            assertEquals(0xFF1C1C1E.toInt(), colors.icon)
            assertEquals(0xFFFFFFFF.toInt(), colors.iconOnFill)
            // Edge pops never followed light mode.
            assertEquals(0xFF000000.toInt(), settings.resolvedEdgePopColor)
        }
    }

    @Test
    fun advancedColorsOverrideOnlyTheirSlot() {
        val grey = 0xFF3A3A3C.toInt()
        val settings = NudgeSettings(
            advancedColors = true,
            darkPalette = ColorPalette(hudHousingColor = grey, edgePopColor = grey)
        )
        val colors = settings.hudColors()
        assertEquals(grey, colors.housing)
        assertEquals(HudColors.stock(false).track, colors.track)
        assertEquals(grey, settings.resolvedEdgePopColor)
        assertTrue(settings.hasCustomColors)
    }

    @Test
    fun simpleModeIgnoresAdvancedSlotsAndViceVersa() {
        val red = 0xFFFF453A.toInt()
        val blue = 0xFF0A84FF.toInt()
        val simple = NudgeSettings(darkPalette = ColorPalette(baseColor = red, hudHousingColor = blue, edgePopColor = blue))
        assertEquals(red, simple.hudColors().housing)
        assertEquals(red, simple.resolvedEdgePopColor)
        val advanced = simple.copy(advancedColors = true)
        assertEquals(blue, advanced.hudColors().housing)
        assertEquals(blue, advanced.resolvedEdgePopColor)
    }

    @Test
    fun simpleBaseColorsHousingAndPopsAndDerivesTheRest() {
        val base = 0xFF003366.toInt()
        val accent = 0xFF30D158.toInt()
        val settings = NudgeSettings(darkPalette = ColorPalette(baseColor = base, accentColor = accent))
        val colors = settings.hudColors()
        assertEquals(base, colors.housing)
        assertEquals(base, settings.resolvedEdgePopColor)
        assertEquals(accent, colors.fill)
        assertEquals(accent, settings.customAccentColor())
        assertEquals(NudgeColorDerivation.track(base, false), colors.track)
        assertEquals(NudgeColorDerivation.icon(base, false), colors.icon)
        assertEquals(NudgeColorDerivation.onAccent(accent), colors.iconOnFill)
        assertTrue(settings.hasCustomColors)
    }

    @Test
    fun darkAndLightModeUseTheirOwnPalette() {
        val red = 0xFFFF453A.toInt()
        val blue = 0xFF0A84FF.toInt()
        val settings = NudgeSettings(
            darkPalette = ColorPalette(baseColor = red),
            lightPalette = ColorPalette(baseColor = blue)
        )
        assertEquals(red, settings.hudColors().housing)
        assertEquals(red, settings.resolvedEdgePopColor)
        val light = settings.copy(lightMode = true)
        assertEquals(blue, light.hudColors().housing)
        assertEquals(blue, light.resolvedEdgePopColor)
        assertEquals(blue, light.palette().baseColor)
        // Either palette can be resolved regardless of the active theme.
        assertEquals(blue, settings.hudColors(light = true).housing)
        assertEquals(NudgeColorDerivation.track(blue, true), settings.hudColors(light = true).track)
    }

    @Test
    fun seedingAdvancedCopiesOnlyPickedColors() {
        val base = 0xFF003366.toInt()
        val seeded = ColorPalette(baseColor = base).seededForAdvanced(lightMode = false)
        assertEquals(base, seeded.hudHousingColor)
        assertEquals(base, seeded.edgePopColor)
        assertEquals(NudgeColorDerivation.track(base, false), seeded.hudTrackColor)
        assertNull(seeded.hudFillColor)
        assertNull(seeded.hudIconOnFillColor)
        // Existing advanced colors win.
        val existing = ColorPalette(baseColor = base, hudFillColor = 0xFFFFFFFF.toInt())
        assertEquals(existing, existing.seededForAdvanced(lightMode = false))
    }

    @Test
    fun trackIsLighterInDarkModeAndDarkerInLightMode() {
        val dark = 0xFF1C1C1E.toInt()
        val light = 0xFFEEEEEE.toInt()
        assertTrue(lum(NudgeColorDerivation.track(dark, lightMode = false)) > lum(dark))
        assertTrue(lum(NudgeColorDerivation.track(light, lightMode = true)) < lum(light))
        // No room in the preferred direction: flips instead of returning the same color.
        assertTrue(lum(NudgeColorDerivation.track(0xFFFFFFFF.toInt(), lightMode = false)) < 1.0)
        assertTrue(lum(NudgeColorDerivation.track(0xFF000000.toInt(), lightMode = true)) > 0.0)
        // Black housing in dark mode gives roughly the stock charcoal track.
        val track = NudgeColorDerivation.track(0xFF000000.toInt(), lightMode = false)
        assertTrue(NudgeColorDerivation.contrast(track, 0xFF2C2C2E.toInt()) < 1.15)
    }

    @Test
    fun derivedIconsAlwaysStandOut() {
        for (lightMode in listOf(false, true)) {
            for (base in samples) {
                val track = NudgeColorDerivation.track(base, lightMode)
                val icon = NudgeColorDerivation.icon(base, lightMode)
                assertNotEquals(track, icon)
                assertNotEquals(track, base)
                assertTrue(
                    "icon ${formatArgbHex(icon)} on track ${formatArgbHex(track)}",
                    NudgeColorDerivation.contrast(track, icon) >= 3.0
                )
            }
        }
        for (accent in samples) {
            val onFill = NudgeColorDerivation.onAccent(accent)
            assertTrue(
                "icon ${formatArgbHex(onFill)} on fill ${formatArgbHex(accent)}",
                NudgeColorDerivation.contrast(accent, onFill) >= 3.0
            )
        }
    }

    @Test
    fun hslRoundTrip() {
        for (c in samples) {
            val hsl = NudgeColorDerivation.toHsl(c)
            val back = NudgeColorDerivation.fromHsl(hsl[0], hsl[1], hsl[2], (c ushr 24) and 0xFF)
            assertTrue("${formatArgbHex(c)} -> ${formatArgbHex(back)}", NudgeColorDerivation.contrast(c, back) < 1.02)
            assertEquals((c ushr 24) and 0xFF, (back ushr 24) and 0xFF)
        }
    }

    @Test
    fun hexRoundTrip() {
        assertEquals(0xFF3A3A3C.toInt(), parseArgbHex("#3A3A3C"))
        assertEquals(0xFF3A3A3C.toInt(), parseArgbHex("3a3a3c"))
        assertEquals(0x80FF0000.toInt(), parseArgbHex("#80FF0000"))
        assertNull(parseArgbHex("#12345"))
        assertNull(parseArgbHex("#GG0000"))
        assertEquals("#3A3A3C", formatArgbHex(0xFF3A3A3C.toInt()))
        assertEquals("#80FF0000", formatArgbHex(0x80FF0000.toInt()))
    }

    private fun lum(c: Int) = NudgeColorDerivation.luminance(c)
}
