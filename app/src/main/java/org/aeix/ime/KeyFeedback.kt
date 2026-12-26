package org.aeix.ime

import android.media.AudioManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View

internal class KeyFeedback(
    private val systemHaptics: () -> Boolean,
    private val systemSounds: () -> Boolean,
    private val vibrate: (Int) -> Unit,
    private val playSound: (Int, Float) -> Unit
) {
    @Suppress("DEPRECATION")
    fun press(key: KeySpec, haptics: Boolean, sounds: Boolean, followSystem: Boolean) {
        if (key.label.isEmpty() || (!haptics && !sounds)) return
        if (haptics && (!followSystem || systemHaptics())) {
            val flags = HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING or
                if (followSystem) 0 else HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            vibrate(flags)
        }
        if (sounds && (!followSystem || systemSounds())) {
            playSound(when {
                key.action == KeyAction.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                key.action == KeyAction.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                key.action == KeyAction.SPACE || key.outputText == " " -> AudioManager.FX_KEYPRESS_SPACEBAR
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }, -1f)
        }
    }

    fun click(prefs: KeyFeedbackPrefs, action: KeyAction = KeyAction.TEXT) {
        press(KeySpec("feedback", action), prefs.haptics, prefs.sounds, prefs.followSystem)
    }

    companion object {
        @Suppress("DEPRECATION")
        fun forView(view: View, playSound: (Int, Float) -> Unit = { effect, volume ->
            view.context.getSystemService(AudioManager::class.java)?.playSoundEffect(effect, volume)
        }): KeyFeedback {
            val resolver = view.context.contentResolver
            val haptics = KeyHaptics.forView(view)
            return KeyFeedback(
                systemHaptics = { Settings.System.getInt(resolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) == 1 },
                systemSounds = { Settings.System.getInt(resolver, Settings.System.SOUND_EFFECTS_ENABLED, 0) == 1 },
                vibrate = haptics::perform,
                playSound = playSound
            )
        }
    }
}
