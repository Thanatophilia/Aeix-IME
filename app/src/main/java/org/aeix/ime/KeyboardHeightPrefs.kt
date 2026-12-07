package org.aeix.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Point
import android.os.Build
import android.view.WindowManager
import kotlin.math.roundToInt

internal object KeyboardHeightPrefs {
    const val MIN_PERCENT = 20
    const val MAX_PERCENT = 50
    const val DEFAULT_PERCENT = 30

    private fun key(context: Context) = if (
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    ) "height_percent_landscape" else "height_percent_portrait"

    fun get(context: Context) = context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE)
        .getInt(key(context), DEFAULT_PERCENT).coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun set(context: Context, percent: Int) {
        context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE).edit()
            .putInt(key(context), percent.coerceIn(MIN_PERCENT, MAX_PERCENT)).apply()
    }

    // Window/display bounds remain stable while the IME resizes the editor.
    fun windowHeightPx(context: Context): Int {
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) manager.currentWindowMetrics.bounds.height() else {
            @Suppress("DEPRECATION")
            Point().also { manager.defaultDisplay.getRealSize(it) }.y
        }
    }

    fun heightPx(windowHeightPx: Int, percent: Int): Int =
        (windowHeightPx.coerceAtLeast(0) * percent.coerceIn(MIN_PERCENT, MAX_PERCENT) / 100f).roundToInt()
}
