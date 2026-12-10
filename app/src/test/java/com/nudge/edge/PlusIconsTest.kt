package com.nudge.edge

import com.nudge.edge.plus.PlusIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlusIconsTest {
    @Test
    fun `catalog has about 150 unique ids`() {
        assertTrue(PlusIcons.ids.size >= 150)
        assertEquals(PlusIcons.ids.size, PlusIcons.ids.toSet().size)
    }

    @Test
    fun `every id resolves and unknown ids mean Default`() {
        PlusIcons.ids.forEach { assertTrue(it, PlusIcons.isKnown(it)) }
        assertFalse(PlusIcons.isKnown("NoSuchIcon"))
        assertFalse(PlusIcons.isKnown(null))
    }

    @Test
    fun `labels and search`() {
        assertEquals("Flashlight on", PlusIcons.label("FlashlightOn"))
        assertEquals("Do not disturb on", PlusIcons.label("DoNotDisturbOn"))
        assertTrue(PlusIcons.matches("FlashlightOn", "flash"))
        assertTrue(PlusIcons.matches("FlashlightOn", "light on"))
        assertTrue(PlusIcons.matches("PlayArrow", "media"))
        assertFalse(PlusIcons.matches("PlayArrow", "torch"))
        assertTrue(PlusIcons.matches("PlayArrow", "  "))
    }
}
