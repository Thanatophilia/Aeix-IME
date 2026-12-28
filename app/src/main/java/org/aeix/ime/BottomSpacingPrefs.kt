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

    /** Match Fcitx5: protect nav and mandatory gesture areas, then fall back to system gestures. */
    fun systemBottomInsetPx(navPx: Int, mandatoryGesturePx: Int, systemGesturePx: Int, navFramePx: Int): Int {
        val primary = maxOf(navPx, mandatoryGesturePx)
        return if (primary > 0) primary else if (systemGesturePx > 0) maxOf(systemGesturePx, navFramePx) else 0
    }

    fun navigationInsets(insets: WindowInsets, context: Context): Insets {
        val sdk = android.os.Build.VERSION.SDK_INT
        val navLeft: Int
        val navBottom: Int
        val navRight: Int
        val mandatory: Int
        val gestures: Int
        if (sdk >= 30) {
            val nav = insets.getInsets(WindowInsets.Type.navigationBars())
            navLeft = nav.left
            navBottom = nav.bottom
            navRight = nav.right
            mandatory = insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom
            gestures = insets.getInsets(WindowInsets.Type.systemGestures()).bottom
        } else {
            @Suppress("DEPRECATION")
            run {
                navLeft = insets.systemWindowInsetLeft
                navBottom = insets.systemWindowInsetBottom
                navRight = insets.systemWindowInsetRight
            }
            if (sdk >= 29) {
                @Suppress("DEPRECATION")
                run {
                    mandatory = insets.mandatorySystemGestureInsets.bottom
                    gestures = insets.systemGestureInsets.bottom
                }
            } else {
                mandatory = 0
                gestures = 0
            }
        }
        val primary = maxOf(navBottom, mandatory)
        if (primary > 0 || gestures <= 0) return Insets(navLeft, maxOf(primary, 0), navRight)
        val frameId = context.resources.getIdentifier("navigation_bar_frame_height", "dimen", "android")
        val fallbackFrame = (48 * context.resources.displayMetrics.density + .5f).toInt()
        val navFrame = if (frameId > 0) runCatching { context.resources.getDimensionPixelSize(frameId) }.getOrDefault(fallbackFrame) else fallbackFrame
        return Insets(navLeft, systemBottomInsetPx(navBottom, mandatory, gestures, navFrame), navRight)
    }

    data class Insets(val left: Int, val bottom: Int, val right: Int)
}
