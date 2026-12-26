package org.aeix.ime

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyFeedbackTest {
    private var mode = AudioManager.RINGER_MODE_NORMAL
    private var vibrations = 0
    private val effects = mutableListOf<Int>()
    private val feedback = KeyFeedback({ mode }, { vibrations++ }, { effects.add(it) })
    private val letter = KeySpec("a", KeyAction.TEXT)

    @Test fun keyboardEffectsFollowActionsIncludingTheNumericSpaceKey() {
        listOf(letter, KeySpec("␣", KeyAction.SPACE), KeySpec("␣", KeyAction.LITERAL, outputText = " "),
            KeySpec("⌫", KeyAction.DELETE), KeySpec("搜索", KeyAction.ENTER)).forEach {
            feedback.press(it, haptics = false, sounds = true, followSystem = true)
        }
        assertEquals(0, vibrations)
        assertEquals(listOf(AudioManager.FX_KEYPRESS_STANDARD, AudioManager.FX_KEYPRESS_SPACEBAR,
            AudioManager.FX_KEYPRESS_SPACEBAR, AudioManager.FX_KEYPRESS_DELETE,
            AudioManager.FX_KEYPRESS_RETURN), effects)
    }

    @Test fun followingTheRingerAppliesModeChangesBetweenPresses() {
        mode = AudioManager.RINGER_MODE_SILENT
        feedback.press(letter, true, true, true)
        assertEquals(0, vibrations)
        mode = AudioManager.RINGER_MODE_VIBRATE
        feedback.press(letter, true, true, true)
        assertEquals(1, vibrations)
        assertEquals(emptyList<Int>(), effects)
        mode = AudioManager.RINGER_MODE_NORMAL
        feedback.press(letter, true, true, true)
        assertEquals(2, vibrations)
        assertEquals(listOf(AudioManager.FX_KEYPRESS_STANDARD), effects)
    }

    @Test fun disabledFollowUsesIndividualSwitchesWithoutQueryingTheRinger() {
        val manual = KeyFeedback({ error("Unexpected ringer query") }, { vibrations++ }, { effects.add(it) })
        manual.press(letter, true, false, false)
        manual.press(letter, false, true, false)
        assertEquals(1, vibrations)
        assertEquals(listOf(AudioManager.FX_KEYPRESS_STANDARD), effects)
    }

    @Test fun disabledFeedbackAndEmptyScrollTargetsAreSilent() {
        val silent = KeyFeedback({ error("Unexpected ringer query") }, { vibrations++ }, { effects.add(it) })
        silent.press(letter, false, false, true)
        silent.press(KeySpec("", KeyAction.TEXT), true, true, true)
        assertEquals(0, vibrations)
        assertEquals(emptyList<Int>(), effects)
    }
}
