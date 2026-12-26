package org.aeix.ime

import android.media.AudioManager

internal class KeyFeedback(
    private val ringerMode: () -> Int,
    private val vibrate: () -> Unit,
    private val playSound: (Int) -> Unit
) {
    fun press(key: KeySpec, haptics: Boolean, sounds: Boolean, followSystem: Boolean) {
        if (key.label.isEmpty() || (!haptics && !sounds)) return
        val mode = if (followSystem) ringerMode() else AudioManager.RINGER_MODE_NORMAL
        if (mode == AudioManager.RINGER_MODE_SILENT) return
        if (haptics) vibrate()
        if (sounds && mode == AudioManager.RINGER_MODE_NORMAL) {
            playSound(when {
                key.action == KeyAction.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                key.action == KeyAction.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                key.action == KeyAction.SPACE || key.outputText == " " -> AudioManager.FX_KEYPRESS_SPACEBAR
                else -> AudioManager.FX_KEYPRESS_STANDARD
            })
        }
    }
}
