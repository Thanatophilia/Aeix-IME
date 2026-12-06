package org.aeix.ime

import android.content.Context
import android.content.res.Configuration
import android.view.WindowInsets
import kotlin.math.ceil

internal object BottomSpacingPrefs {
    private const val FILE = "keyboard-layout"
    private const val KEY_PORTRAIT = "bottom_spacing_portrait_dp"
    private const val KEY_LANDSCAPE = "bottom_spacing_landscape_dp"
    const val MAX_DP = 64

    private fun key(context: Context) = if (
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    ) KEY_LANDSCAPE else KEY_PORTRAIT

    fun get(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getInt(key(context), 0).coerceIn(0, MAX_DP)

    fun set(context: Context, valueDp: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(key(context), valueDp.coerceIn(0, MAX_DP)).apply()
    }

    fun pxToDp(px: Int, density: Float) = if (px > 0 && density > 0f) ceil(px / density).toInt() else 0

    /** Subtract only the bottom area the IME window already positions below its content. */
    fun remainingSystemInset(requestedPx: Int, windowGapPx: Int, reportedPx: Int): Int {
        val alreadyReserved = if (windowGapPx in 1..(reportedPx + 1)) windowGapPx else 0
        return (requestedPx - alreadyReserved).coerceAtLeast(0)
    }

    @Suppress("DEPRECATION")
    fun navigationInsets(insets: WindowInsets): Insets = if (android.os.Build.VERSION.SDK_INT >= 30) {
        val nav = insets.getInsets(WindowInsets.Type.navigationBars())
        Insets(nav.left, nav.bottom, nav.right)
    } else {
        Insets(insets.systemWindowInsetLeft, insets.systemWindowInsetBottom, insets.systemWindowInsetRight)
    }

    data class Insets(val left: Int, val bottom: Int, val right: Int)
}
