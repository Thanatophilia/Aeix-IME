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
    const val MAX_LANDSCAPE_PERCENT = 70
    const val DEFAULT_PORTRAIT_PERCENT = 34
    const val DEFAULT_LANDSCAPE_PERCENT = 49

    private const val PORTRAIT_KEY = "height_percent_portrait"
    private const val LANDSCAPE_KEY = "height_percent_landscape"

    private fun migrateLandscapeDefault(context: Context) {
        val prefs = context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE)
        if (prefs.getBoolean("landscape_default_49_migrated", false)) return
        val edit = prefs.edit().putBoolean("landscape_default_49_migrated", true)
        if (prefs.getInt(LANDSCAPE_KEY, DEFAULT_LANDSCAPE_PERCENT) == DEFAULT_PORTRAIT_PERCENT) {
            edit.putInt(LANDSCAPE_KEY, DEFAULT_LANDSCAPE_PERCENT)
        }
        edit.apply()
    }

    fun getPortrait(context: Context): Int = context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE)
        .getInt(PORTRAIT_KEY, DEFAULT_PORTRAIT_PERCENT).coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun maxPercent(context: Context): Int = if (
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    ) MAX_LANDSCAPE_PERCENT else MAX_PERCENT

    fun getLandscape(context: Context): Int {
        migrateLandscapeDefault(context)
        return context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE)
            .getInt(LANDSCAPE_KEY, DEFAULT_LANDSCAPE_PERCENT).coerceIn(MIN_PERCENT, MAX_LANDSCAPE_PERCENT)
    }

    fun get(context: Context): Int = if (
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    ) getLandscape(context) else getPortrait(context)

    fun setPortrait(context: Context, percent: Int) {
        context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE).edit()
            .putInt(PORTRAIT_KEY, percent.coerceIn(MIN_PERCENT, MAX_PERCENT)).apply()
    }

    fun setLandscape(context: Context, percent: Int) {
        context.getSharedPreferences("keyboard-layout", Context.MODE_PRIVATE).edit()
            .putInt(LANDSCAPE_KEY, percent.coerceIn(MIN_PERCENT, MAX_LANDSCAPE_PERCENT))
            .putBoolean("landscape_default_49_migrated", true)
            .apply()
    }

    fun set(context: Context, percent: Int) {
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            setLandscape(context, percent)
        } else {
            setPortrait(context, percent)
        }
    }

    // Window/display bounds remain stable while the IME resizes the editor.
    fun windowHeightPx(context: Context): Int {
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) manager.currentWindowMetrics.bounds.height() else {
            @Suppress("DEPRECATION")
            Point().also { manager.defaultDisplay.getRealSize(it) }.y
        }
    }

    fun heightPx(windowHeightPx: Int, percent: Int, maxPercent: Int = MAX_PERCENT): Int =
        (windowHeightPx.coerceAtLeast(0) * percent.coerceIn(MIN_PERCENT, maxPercent) / 100f).roundToInt()
}
