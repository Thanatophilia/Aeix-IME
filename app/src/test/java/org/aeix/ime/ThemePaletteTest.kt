package org.aeix.ime

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePaletteTest {
    @Test fun themeModeFollowsSystemUnlessExplicitlyOverridden() {
        assertFalse(ThemeMode.SYSTEM.isDark(false))
        assertTrue(ThemeMode.SYSTEM.isDark(true))
        assertFalse(ThemeMode.LIGHT.isDark(true))
        assertTrue(ThemeMode.DARK.isDark(false))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromValue(100))
    }

    @Test fun lightColorsAndTransparentMasksRemainUnchanged() {
        for (color in listOf(0xFFFFFFFF.toInt(), 0xFF20242A.toInt(), 0xFFC5DAF5.toInt(), 0xFF24578C.toInt(), 0)) {
            assertEquals(color, ThemePalette.LIGHT.color(color))
        }
        assertEquals(0, ThemePalette.DARK.color(0))
        assertEquals(0x14000000, ThemePalette.DARK.color(0x14000000))
    }

    @Test fun normalTextAndCandidatesRemainReadableInBothPalettes() {
        val pairs = listOf(
            0xFF1C1C1E.toInt() to 0xFFF2F2F7.toInt(),
            0xFF20242A.toInt() to 0xFFFFFFFF.toInt(),
            0xFF24578C.toInt() to 0xFFF5F7FA.toInt(),
            0xFF174F7F.toInt() to 0xFFD1E2F4.toInt(),
            0xFF66707E.toInt() to 0xFFFFFFFF.toInt()
        )
        for (palette in listOf(ThemePalette.LIGHT, ThemePalette.DARK)) {
            for ((foreground, background) in pairs) {
                val first = luminance(palette.color(foreground))
                val second = luminance(palette.color(background))
                val contrast = (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)
                assertTrue("Text contrast $contrast is insufficient; dark=${palette.dark}", contrast >= 4.5)
            }
        }
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val value = ((color ushr shift) and 255) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
}
