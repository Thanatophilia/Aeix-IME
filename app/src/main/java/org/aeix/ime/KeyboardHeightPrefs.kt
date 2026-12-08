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
    const val DEFAULT_PORTRAIT_PERCENT = 34
    const val DEFAULT_LANDSCAPE_PERCENT = 49

    private fun key(context: Context) = if (
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    ) "height_percent_landscape" else "height_percent_portrait"

    private fun defaultPercent(context: Context) = if (
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    ) DEFAULT_LANDSCAPE_PERCENT else DEFAULT_PORTRAIT_PERCENT

    private fun migrateLandscapeDefault(context: Context) {
        val prefs = context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE)
        if (context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE ||
            prefs.getBoolean("landscape_default_49_migrated", false)) return
        val edit = prefs.edit().putBoolean("landscape_default_49_migrated", true)
        if (prefs.getInt("height_percent_landscape", DEFAULT_LANDSCAPE_PERCENT) == DEFAULT_PORTRAIT_PERCENT) {
            edit.putInt("height_percent_landscape", DEFAULT_LANDSCAPE_PERCENT)
        }
        edit.apply()
    }

    fun get(context: Context): Int {
        migrateLandscapeDefault(context)
        return context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE)
            .getInt(key(context), defaultPercent(context)).coerceIn(MIN_PERCENT, MAX_PERCENT)
    }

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
