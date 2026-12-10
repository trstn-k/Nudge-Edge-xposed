package com.nudge.edge

import com.nudge.edge.xposed.BackHookConfig
import com.nudge.edge.xposed.BrightnessMath
import com.nudge.edge.xposed.BrightnessMath.Direction
import com.nudge.edge.xposed.BrightnessSwipeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BrightnessSwipeTest {
    private val max = BrightnessMath.GAMMA_SPACE_MAX

    private fun assertNear(expected: Int, actual: Int, tolerance: Int) =
        assertTrue("expected $expected ± $tolerance, was $actual", abs(expected - actual) <= tolerance)

    @Test
    fun `gamma curve matches AOSP endpoints and round-trips`() {
        assertEquals(0f, BrightnessMath.gammaToLinear(0, 0f, 1f), 1e-6f)
        assertEquals(1f, BrightnessMath.gammaToLinear(max, 0f, 1f), 1e-4f)
        // AOSP: half the slider is 1/12 of the linear range.
        assertEquals(1f / 12f, BrightnessMath.gammaToLinear(max / 2, 0f, 1f), 1e-3f)
        for (g in listOf(0, 100, 5000, 20000, 32767, 40000, 60000, max)) {
            val linear = BrightnessMath.gammaToLinear(g, 0.002f, 1f)
            assertTrue("g=$g", abs(BrightnessMath.linearToGamma(linear, 0.002f, 1f) - g) <= 2)
        }
        var last = -1f
        for (g in 0..max step 1000) {
            val l = BrightnessMath.gammaToLinear(g, 0f, 1f)
            assertTrue(l >= last)
            last = l
        }
    }

    @Test
    fun `linear mode when gamma conversion is disabled`() {
        assertEquals(0.5f, BrightnessMath.gammaToLinear(max / 2, 0f, 1f, disableGamma = true), 1e-3f)
        assertNear(max / 2, BrightnessMath.linearToGamma(0.5f, 0f, 1f, disableGamma = true), 1)
    }

    @Test
    fun `relative slider starts at current value and re-anchors at the ends`() {
        val s = BrightnessMath.RelativeSlider(startGamma = max / 2, anchorX = 100f, pxPerFullRange = 1000f)
        assertEquals(max / 2, s.gamma)
        assertFalse(s.moveTo(350f))
        assertNear(max / 2 + max / 4, s.gamma, 2)
        assertTrue(s.moveTo(900f)) // hits the top: haptic tick
        assertEquals(max, s.gamma)
        assertFalse(s.moveTo(1200f)) // stays at the top, no second tick
        s.moveTo(1100f) // dragging back lowers it right away
        assertNear(max - max / 10, s.gamma, 2)
    }

    @Test
    fun `only clearly horizontal drags are taken over`() {
        val slop = 10f
        assertEquals(Direction.UNDECIDED, BrightnessMath.classify(5f, 2f, slop))
        assertEquals(Direction.HORIZONTAL, BrightnessMath.classify(25f, 5f, slop))
        assertEquals(Direction.HORIZONTAL, BrightnessMath.classify(-25f, 5f, slop))
        assertEquals(Direction.VERTICAL, BrightnessMath.classify(2f, 15f, slop))
        assertEquals(Direction.VERTICAL, BrightnessMath.classify(20f, 12f, slop)) // diagonal: the shade's
        assertEquals(Direction.UNDECIDED, BrightnessMath.classify(15f, 9f, slop))
    }

    @Test
    fun `take-over sensitivity moves the threshold`() {
        val slop = 10f
        // Higher: shorter and more diagonal drags count (down to 45° at 2×).
        assertEquals(Direction.UNDECIDED, BrightnessMath.classify(8f, 1f, slop))
        assertEquals(Direction.HORIZONTAL, BrightnessMath.classify(8f, 1f, slop, takeover = 2f))
        assertEquals(Direction.HORIZONTAL, BrightnessMath.classify(9f, 8f, slop, takeover = 2f))
        // Lower: a drag the default takes over is still undecided.
        assertEquals(Direction.UNDECIDED, BrightnessMath.classify(15f, 2f, slop, takeover = 0.5f))
        assertEquals(Direction.HORIZONTAL, BrightnessMath.classify(25f, 5f, slop, takeover = 0.5f))
        // A clearly downward drag always stays the shade's.
        assertEquals(Direction.VERTICAL, BrightnessMath.classify(2f, 15f, slop, takeover = 2f))
    }

    @Test
    fun `config round-trips and old strings keep it off`() {
        val config = BackHookConfig(
            enabled = true,
            brightness = BrightnessSwipeConfig(
                enabled = true, lengthDp = 240f, thicknessDp = 30f, sensitivity = 1.5f,
                deadZoneLeftDp = 16f, deadZoneRightDp = 8f, hideDelayMs = 1500, onLockScreen = true,
                takeover = 1.5f, coverStatusBar = true, cornerAuto = false, cornerInsetDp = -12f, popDepthDp = 56f
            )
        )
        assertEquals(config.brightness, BackHookConfig.parse(config.serialize()).brightness)
        val v3 = "v=3;en=1;prot=28.0;h=140.0;chev=1;glow=0;theme=dark;color=ff000000;glowc=ffffffff"
        assertEquals(BrightnessSwipeConfig(), BackHookConfig.parse(v3).brightness)
        assertFalse(BackHookConfig.parse("0").brightness.enabled)
        // Out-of-range values are clamped.
        val wild = BackHookConfig.parse("br=1;brlen=9999;brth=1;brsens=50;brhide=5").brightness
        assertEquals(BrightnessSwipeConfig.MAX_LENGTH_DP, wild.lengthDp)
        assertEquals(BrightnessSwipeConfig.MIN_THICKNESS_DP, wild.thicknessDp)
        assertEquals(BrightnessSwipeConfig.MAX_SENSITIVITY, wild.sensitivity)
        assertEquals(BrightnessSwipeConfig.MIN_HIDE_DELAY_MS, wild.hideDelayMs)
        assertEquals(BrightnessSwipeConfig.MAX_TAKEOVER, BackHookConfig.parse("brtake=9").brightness.takeover)
    }

    @Test
    fun `corner correction and pop depth`() {
        val d = BrightnessSwipeConfig()
        assertTrue(d.cornerAuto)
        assertEquals(BrightnessSwipeConfig.DEFAULT_POP_DEPTH_DP, d.popDepthDp)
        assertTrue(BackHookConfig.parse("br=1").brightness.cornerAuto)
        // Strings from hook-version-9 apps: brcorner=-1 meant automatic, a value >= 0 was manual.
        assertTrue(BackHookConfig.parse("brcorner=-1.0").brightness.cornerAuto)
        BackHookConfig.parse("brcorner=12.0").brightness.let {
            assertFalse(it.cornerAuto)
            assertEquals(12f, it.cornerInsetDp)
        }
        // With brcauto, negative insets are real values; out of range is clamped.
        assertEquals(-10f, BackHookConfig.parse("brcauto=0;brcorner=-10").brightness.cornerInsetDp)
        assertEquals(
            BrightnessSwipeConfig.MIN_CORNER_INSET_DP,
            BackHookConfig.parse("brcauto=0;brcorner=-500").brightness.cornerInsetDp
        )
        assertEquals(
            BrightnessSwipeConfig.MAX_POP_DEPTH_DP,
            BackHookConfig.parse("brpop=900").brightness.popDepthDp
        )
    }
}
