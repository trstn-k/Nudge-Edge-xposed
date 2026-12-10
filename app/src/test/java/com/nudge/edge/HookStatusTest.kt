package com.nudge.edge

import com.nudge.edge.xposed.BackHookHeartbeat
import com.nudge.edge.xposed.HookFeatureStatus
import com.nudge.edge.xposed.HookFeatureStatus.State
import com.nudge.edge.xposed.HookFeatures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HookStatusTest {
    @Test
    fun `status round-trips and details stay heartbeat-safe`() {
        val status = HookFeatureStatus(State.UNSUPPORTED, "missing BackPanel.scale; x=1\nnext")
        val encoded = status.encode()
        assertEquals("unsupported:missing BackPanel.scale  x 1 next", encoded)
        assertEquals(State.UNSUPPORTED, HookFeatureStatus.decode(encoded)?.state)
        assertEquals(HookFeatureStatus(State.ACTIVE), HookFeatureStatus.decode("ok"))
        assertEquals("defaults for a, b", HookFeatureStatus.decode("partial:defaults for a, b")?.detail)
        assertNull(HookFeatureStatus.decode("weird"))
        assertNull(HookFeatureStatus.decode(null))
    }

    @Test
    fun `heartbeat with feature status`() {
        val hb = BackHookHeartbeat.parse(
            "t=1000;up=5;hook=4;fw=Vector 1.0 (1) api=101;hooks=onDraw+onMotionEvent;" +
                "f.back=partial:defaults for BackPanel.triggerLongSwipe;f.bright=unsupported:missing x"
        )!!
        assertEquals(4, hb.hookVersion)
        assertEquals(State.PARTIAL, hb.feature(HookFeatures.BACK)?.state)
        assertEquals(State.UNSUPPORTED, hb.feature("bright")?.state)
        assertNull(hb.feature("other"))
    }

    @Test
    fun `older heartbeat falls back to the installed hooks`() {
        val ok = BackHookHeartbeat.parse("t=1000;hook=3;fw=x;hooks=onDraw+onMotionEvent+onViewAttached")!!
        assertEquals(State.ACTIVE, ok.feature(HookFeatures.BACK)?.state)
        val none = BackHookHeartbeat.parse("t=1000;hook=3;fw=x;hooks=none")!!
        assertEquals(State.UNSUPPORTED, none.feature(HookFeatures.BACK)?.state)
    }
}
