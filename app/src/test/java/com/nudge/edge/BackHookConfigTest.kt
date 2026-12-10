package com.nudge.edge

import com.nudge.edge.model.ColorPalette
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.xposed.BackHookConfig
import com.nudge.edge.xposed.BackHookContract
import com.nudge.edge.xposed.BackHookHeartbeat
import com.nudge.edge.xposed.BackHookUiState
import com.nudge.edge.xposed.BackPopColors
import com.nudge.edge.xposed.BackPopCustomColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackHookConfigTest {

    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun roundTrip() {
        val config = BackHookConfig(
            enabled = true,
            protrusionDp = 32f,
            heightDp = 160f,
            chevron = false,
            glow = true,
            dark = BackPopColors(bulge = 0xCC3A3A3C.toInt(), chevron = 0xFF0A84FF.toInt(), glow = 0x80FF453A.toInt()),
            light = BackPopColors(bulge = white, chevron = null, glow = black),
            theme = BackHookConfig.THEME_SYSTEM
        )
        assertEquals(config, BackHookConfig.parse(config.serialize()))
    }

    @Test
    fun olderStringsStillParse() {
        val v1 = BackHookConfig.parse("v=1;en=1;color=ff000000;prot=28.0;h=140.0;chev=1;glow=0")
        assertTrue(v1.enabled)
        assertEquals(BackPopColors(bulge = black, chevron = null, glow = white), v1.dark)
        assertEquals(v1.dark, v1.light)
        assertEquals(BackHookConfig.THEME_DARK, v1.theme)
        val v2 = BackHookConfig.parse("v=2;en=1;color=ff112233;prot=28.0;h=140.0;chev=1;glow=1;chevc=ffff0000;glowc=ff00ff00")
        assertEquals(BackPopColors(0xFF112233.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt()), v2.dark)
        assertEquals(v2.dark, v2.light)
    }

    @Test
    fun themeRulePicksTheColorSet() {
        val dark = BackPopColors(bulge = black)
        val light = BackPopColors(bulge = white)
        fun config(theme: String) = BackHookConfig(dark = dark, light = light, theme = theme)
        assertEquals(dark, config(BackHookConfig.THEME_DARK).colorsFor(systemIsLight = true))
        assertEquals(light, config(BackHookConfig.THEME_LIGHT).colorsFor(systemIsLight = false))
        assertEquals(light, config(BackHookConfig.THEME_SYSTEM).colorsFor(systemIsLight = true))
        assertEquals(dark, config(BackHookConfig.THEME_SYSTEM).colorsFor(systemIsLight = false))
    }

    @Test
    fun emergencyValuesDisable() {
        assertFalse(BackHookConfig.parse(null).enabled)
        assertFalse(BackHookConfig.parse("").enabled)
        assertFalse(BackHookConfig.parse("0").enabled)
        assertFalse(BackHookConfig.parse("garbage;;==;").enabled)
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        val parsed = BackHookConfig.parse("v=1;en=1;color=zz;prot=500;h=1")
        assertTrue(parsed.enabled)
        assertEquals(black, parsed.dark.bulge)
        assertEquals(BackHookConfig.MAX_PROTRUSION_DP, parsed.protrusionDp, 0.001f)
        assertEquals(BackHookConfig.MIN_HEIGHT_DP, parsed.heightDp, 0.001f)
    }

    @Test
    fun stockPopFollowsTheHudLikeTheVolumeSlider() {
        val config = BackHookUiState(enabled = true).toConfig(NudgeSettings())
        // Dark: black pop, automatic (white) chevron, white glow; light: white pop, dark chevron, black glow.
        assertEquals(BackPopColors(bulge = black, chevron = null, glow = white), config.dark)
        assertEquals(BackPopColors(bulge = white, chevron = null, glow = black), config.light)
        assertEquals(white, BackHookConfig.autoChevronColor(config.dark.bulge))
        assertEquals(0xFF1C1C1E.toInt(), BackHookConfig.autoChevronColor(config.light.bulge))
        assertEquals(BackHookConfig.THEME_DARK, config.theme)
        assertEquals(BackHookConfig.THEME_LIGHT, BackHookUiState().toConfig(NudgeSettings(lightMode = true)).theme)
        assertEquals(
            BackHookConfig.THEME_SYSTEM,
            BackHookUiState().toConfig(NudgeSettings(followSystemTheme = true)).theme
        )
    }

    @Test
    fun simpleModeUsesEachThemesBaseAndAccent() {
        val darkBase = 0xFF003366.toInt()
        val darkAccent = 0xFFFF9F0A.toInt()
        val lightBase = 0xFFEEEEEE.toInt()
        val custom = 0xFF30D158.toInt()
        val state = BackHookUiState(darkColors = BackPopCustomColors(custom, custom, custom))
        val settings = NudgeSettings(
            darkPalette = ColorPalette(baseColor = darkBase, accentColor = darkAccent),
            lightPalette = ColorPalette(baseColor = lightBase)
        )
        val config = state.toConfig(settings)
        // Advanced-only colors are ignored in simple mode.
        assertEquals(BackPopColors(bulge = darkBase, chevron = darkAccent, glow = darkAccent), config.dark)
        assertEquals(BackPopColors(bulge = lightBase, chevron = null, glow = black), config.light)
    }

    @Test
    fun advancedModeUsesCustomColorsPerTheme() {
        val housing = 0xFF3A3A3C.toInt()
        val fill = 0xFFBF5AF2.toInt()
        val custom = 0xFF30D158.toInt()
        val settings = NudgeSettings(
            advancedColors = true,
            darkPalette = ColorPalette(hudHousingColor = housing, hudFillColor = fill)
        )
        val followed = BackHookUiState().toConfig(settings)
        assertEquals(BackPopColors(bulge = housing, chevron = fill, glow = fill), followed.dark)
        val picked = BackHookUiState(lightColors = BackPopCustomColors(custom, custom, custom)).toConfig(settings)
        assertEquals(followed.dark, picked.dark)
        assertEquals(BackPopColors(custom, custom, custom), picked.light)
    }

    @Test
    fun autoChevronContrastsWithPop() {
        assertEquals(white, BackHookConfig.autoChevronColor(0xFF1C1C1E.toInt()))
        assertEquals(0xFF1C1C1E.toInt(), BackHookConfig.autoChevronColor(white))
        assertEquals(white, BackHookConfig.autoChevronColor(0x20FFFFFF))
    }

    @Test
    fun heartbeatParse() {
        val hb = BackHookHeartbeat.parse("t=1765000000000;up=1234;hook=3;fw=Vector 1.0 (100) api=102;hooks=onDraw+onMotionEvent")
        assertEquals(1765000000000L, hb!!.timeMillis)
        assertEquals("Vector 1.0 (100) api=102", hb.framework)
        assertEquals("onDraw+onMotionEvent", hb.hooks)
        assertEquals(3, hb.hookVersion)
        assertEquals(3 < BackHookContract.HOOK_VERSION, hb.isOutdated)
        assertFalse(BackHookHeartbeat.parse("t=1;hook=${BackHookContract.HOOK_VERSION}")!!.isOutdated)
        assertTrue(BackHookHeartbeat.parse("t=1;hook=2")!!.isOutdated)
        assertNull(BackHookHeartbeat.parse("nonsense"))
    }
}
