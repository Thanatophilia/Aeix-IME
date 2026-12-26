package org.aeix.ime

import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View

internal class KeyHaptics(
    private val sdk: Int,
    private val hasVibrator: () -> Boolean,
    private val nativeClick: () -> Unit,
    private val viewTap: (Int) -> Unit
) {
    fun perform(flags: Int) {
        if (sdk >= 26 && hasVibrator()) nativeClick() else viewTap(flags)
    }

    companion object {
        @Suppress("DEPRECATION")
        fun forView(view: View): KeyHaptics {
            val vibrator = view.context.getSystemService(Vibrator::class.java)
            return KeyHaptics(Build.VERSION.SDK_INT, { vibrator?.hasVibrator() == true }, {
                val effect = if (Build.VERSION.SDK_INT >= 29) {
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                } else {
                    VibrationEffect.createOneShot(10L, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    vibrator?.vibrate(effect, VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build())
                } else {
                    vibrator?.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
                }
            }, { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, it) })
        }
    }
}
