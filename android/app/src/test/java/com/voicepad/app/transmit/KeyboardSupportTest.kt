package com.voicepad.app.transmit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The keyboard button is offered where support is known or still unknown, never where it's ruled out. */
class KeyboardSupportTest {

    @Test
    fun offersTheKeyboardUntilTheStackRulesItOut() {
        assertTrue(KeyboardSupport.SUPPORTED.showsKeyboard)
        assertTrue(KeyboardSupport.UNKNOWN.showsKeyboard)
        assertFalse(KeyboardSupport.ANDROID_TOO_OLD.showsKeyboard)
        assertFalse(KeyboardSupport.NO_BLUETOOTH.showsKeyboard)
        assertFalse(KeyboardSupport.NO_HID_PROFILE.showsKeyboard)
    }

    @Test
    fun everyWayOfLosingTheKeyboardIsExplained() {
        assertNull(KeyboardSupport.SUPPORTED.explanation("Pixel", "15"))
        assertNull(KeyboardSupport.UNKNOWN.explanation("Pixel", "15"))

        val old = KeyboardSupport.ANDROID_TOO_OLD.explanation("Old Phone", "10")!!
        assertTrue(old.contains("Android 11 or newer"))
        assertTrue(old.contains("Android 10"))

        val noBluetooth = KeyboardSupport.NO_BLUETOOTH.explanation("TV Stick", "14")!!
        assertTrue(noBluetooth.contains("no Bluetooth adapter"))

        val noProfile = KeyboardSupport.NO_HID_PROFILE.explanation("Retroid Pocket Flip2", "13")!!
        // Names the device and version, says who could fix it, and says what still works.
        assertTrue(noProfile.contains("Retroid Pocket Flip2, Android 13"))
        assertTrue(noProfile.contains("HID Device profile"))
        assertTrue(noProfile.contains("manufacturer"))
        assertTrue(noProfile.contains("Everything else still works"))
    }
}
