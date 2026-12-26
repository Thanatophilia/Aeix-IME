package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyHapticsTest {
    @Test fun modernDevicesSendOneNativeClickWithoutRequestingKeyboardTap() {
        for (sdk in listOf(26, 29, 33, 36)) {
            var clicks = 0
            val taps = mutableListOf<Int>()
            KeyHaptics(sdk, { true }, { clicks++ }, { taps.add(it) }).perform(3)
            assertEquals(1, clicks)
            assertEquals(emptyList<Int>(), taps)
        }
    }

    @Test fun devicesWithoutTheNativePathKeepTheViewFeedback() {
        for ((sdk, available) in listOf(23 to true, 25 to true, 36 to false)) {
            val taps = mutableListOf<Int>()
            KeyHaptics(sdk, { available }, { error("Native click should not be requested") },
                { taps.add(it) }).perform(1)
            assertEquals(listOf(1), taps)
        }
    }
}
