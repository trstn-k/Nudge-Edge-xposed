package com.nudge.edge

import com.nudge.edge.extrabutton.customButtonDisplayLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExtraButtonLabelTest {
    private val shizuku = "SHIZUKU_GETEVENT"
    private val accessibility = "ACCESSIBILITY"

    @Test
    fun `button seen by name through Shizuku counts as set`() {
        // getevent -ql prints known keys by name and gives no scan code: this used to show "No button set".
        assertEquals("KEY_F13", customButtonDisplayLabel(shizuku, keyCode = 0, scanCode = 0, label = "KEY_F13"))
    }

    @Test
    fun `button seen by scan code through Shizuku`() {
        assertEquals("0x2f4", customButtonDisplayLabel(shizuku, keyCode = 0, scanCode = 0x2f4, label = "0x2f4"))
        assertEquals("Scan code 756", customButtonDisplayLabel(shizuku, keyCode = 0, scanCode = 756, label = ""))
    }

    @Test
    fun `accessibility button`() {
        assertEquals("Key code 290", customButtonDisplayLabel(accessibility, keyCode = 290, scanCode = 0, label = ""))
        assertEquals("F13", customButtonDisplayLabel(accessibility, keyCode = 0, scanCode = 183, label = "F13"))
    }

    @Test
    fun `cleared button shows nothing`() {
        // SettingsRepository.setCustomButton(0, 0, "") resets to the accessibility source with zeros.
        assertNull(customButtonDisplayLabel(accessibility, keyCode = 0, scanCode = 0, label = ""))
        assertNull(customButtonDisplayLabel(shizuku, keyCode = 0, scanCode = 0, label = ""))
        // An accessibility label alone can't match anything in the service.
        assertNull(customButtonDisplayLabel(accessibility, keyCode = 0, scanCode = 0, label = "F13"))
    }
}
