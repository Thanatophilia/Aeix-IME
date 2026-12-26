package org.aeix.ime

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyFeedbackTest {
    private var systemHaptics = true
    private var systemSounds = true
    private var vibrations = 0
    private val effects = mutableListOf<Int>()
    private val flags = mutableListOf<Int>()
    private val volumes = mutableListOf<Float>()
    private val feedback = KeyFeedback({ systemHaptics }, { systemSounds }, {
        vibrations++
        flags.add(it)
    }, { effect, volume -> effects.add(effect); volumes.add(volume) })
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
        assertEquals(List(5) { -1f }, volumes)
    }

    @Test fun followingSystemAppliesEachFeedbackSettingIndependentlyBetweenPresses() {
        systemHaptics = false
        systemSounds = false
        feedback.press(letter, true, true, true)
        assertEquals(0, vibrations)
        assertEquals(emptyList<Int>(), effects)
        systemHaptics = true
        feedback.press(letter, true, true, true)
        assertEquals(1, vibrations)
        assertEquals(emptyList<Int>(), effects)
        systemHaptics = false
        systemSounds = true
        feedback.press(letter, true, true, true)
        assertEquals(1, vibrations)
        assertEquals(listOf(AudioManager.FX_KEYPRESS_STANDARD), effects)
        assertEquals(listOf(HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING), flags)
    }

    @Suppress("DEPRECATION")
    @Test fun disabledFollowUsesIndividualSwitchesWithoutQueryingSystemSettings() {
        val manual = KeyFeedback({ error("Unexpected haptic setting query") },
            { error("Unexpected sound setting query") }, { flags.add(it) },
            { effect, volume -> effects.add(effect); volumes.add(volume) })
        manual.press(letter, true, false, false)
        manual.press(letter, false, true, false)
        assertEquals(listOf(HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING or
            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING), flags)
        assertEquals(listOf(AudioManager.FX_KEYPRESS_STANDARD), effects)
        assertEquals(listOf(-1f), volumes)
    }

    @Test fun disabledFeedbackAndEmptyScrollTargetsAreSilent() {
        val silent = KeyFeedback({ error("Unexpected haptic setting query") },
            { error("Unexpected sound setting query") }, { vibrations++ },
            { effect, _ -> effects.add(effect) })
        silent.press(letter, false, false, true)
        silent.press(KeySpec("", KeyAction.TEXT), true, true, true)
        assertEquals(0, vibrations)
        assertEquals(emptyList<Int>(), effects)
    }

    @Test fun disabledAppSwitchDoesNotQueryTheCorrespondingSystemSetting() {
        KeyFeedback({ error("Unexpected haptic setting query") }, { true }, { vibrations++ },
            { effect, _ -> effects.add(effect) }).press(letter, false, true, true)
        KeyFeedback({ true }, { error("Unexpected sound setting query") }, { vibrations++ },
            { effect, _ -> effects.add(effect) }).press(letter, true, false, true)
        assertEquals(1, vibrations)
        assertEquals(listOf(AudioManager.FX_KEYPRESS_STANDARD), effects)
    }
}
