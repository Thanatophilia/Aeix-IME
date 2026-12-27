package org.aeix.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.ImageView
import android.widget.EditText
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** Shared, quiet surfaces and controls; labels name actions rather than explain them. */
internal object AeixUi {
    @Volatile private var palette = ThemePalette.LIGHT
    val isDark get() = palette.dark
    val BACKGROUND get() = color(0xFFF2F2F7.toInt())
    val SURFACE get() = color(Color.WHITE)
    val TEXT get() = color(0xFF1C1C1E.toInt())
    val SECONDARY get() = color(0xFF63636B.toInt())
    val ACCENT get() = color(0xFF24578C.toInt())
    val ACCENT_SURFACE get() = color(0xFFE8EFF7.toInt())
    val KEYBOARD get() = color(0xFFE5E7EB.toInt())

    fun setDark(dark: Boolean) {
        palette = if (dark) ThemePalette.DARK else ThemePalette.LIGHT
    }

    fun color(light: Int) = palette.color(light)

    fun tintIcon(view: ImageView) {
        view.imageTintList = if (isDark) ColorStateList.valueOf(color(0xFF20242A.toInt())) else null
    }

    @Suppress("DEPRECATION")
    fun window(window: Window) {
        window.statusBarColor = BACKGROUND
        window.navigationBarColor = BACKGROUND
        if (Build.VERSION.SDK_INT >= 29) window.decorView.isForceDarkAllowed = false
        if (Build.VERSION.SDK_INT >= 30) {
            val appearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (isDark) 0 else appearance, appearance)
        } else {
            var mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 26) mask = mask or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val flags = window.decorView.systemUiVisibility
            window.decorView.systemUiVisibility = if (isDark) flags and mask.inv() else flags or mask
        }
    }

    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density + .5f).toInt()

    fun surface(context: Context, color: Int = SURFACE, radius: Int = 14) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(context, radius).toFloat()
    }

    fun feedback(context: Context, color: Int = SURFACE, radius: Int = 12) = RippleDrawable(
        ColorStateList.valueOf(color(0x2024578C)), surface(context, color, radius), null
    )

    fun title(view: TextView) {
        view.textSize = 26f
        view.setTextColor(TEXT)
        view.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        view.setPadding(0, dp(view.context, 8), 0, dp(view.context, 16))
    }

    fun button(view: Button, primary: Boolean = false) {
        view.isAllCaps = false
        view.textSize = 16f
        view.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        view.setTextColor(if (primary) { if (isDark) 0xFF172C49.toInt() else Color.WHITE } else ACCENT)
        view.background = feedback(view.context, if (primary) ACCENT else ACCENT_SURFACE)
        view.backgroundTintList = null
        view.stateListAnimator = null
        view.elevation = 0f
        view.minHeight = dp(view.context, 48)
        view.minimumHeight = dp(view.context, 48)
        view.setPadding(dp(view.context, 12), dp(view.context, 8), dp(view.context, 12), dp(view.context, 8))
    }

    fun field(view: EditText) {
        view.backgroundTintList = null
        view.background = surface(view.context)
        view.setTextColor(TEXT)
        view.setHintTextColor(SECONDARY)
        view.setPadding(dp(view.context, 14), dp(view.context, 12), dp(view.context, 14), dp(view.context, 12))
        view.minimumHeight = dp(view.context, 48)
    }

    fun settingsControls(root: View) {
        when (root) {
            is Switch -> {
                root.textSize = 16f
                root.setTextColor(TEXT)
                root.minHeight = dp(root.context, 52)
                root.switchPadding = dp(root.context, 12)
                root.thumbTintList = ColorStateList.valueOf(Color.WHITE)
                root.trackTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(ACCENT, color(0xFFD1D1D6.toInt()))
                )
            }
            is RadioButton -> {
                root.textSize = 16f
                root.setTextColor(TEXT)
                root.buttonTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(ACCENT, SECONDARY)
                )
            }
            is SeekBar -> {
                root.thumbTintList = ColorStateList.valueOf(ACCENT)
                root.progressTintList = ColorStateList.valueOf(ACCENT)
                root.progressBackgroundTintList = ColorStateList.valueOf(color(0xFFE5E5EA.toInt()))
                root.minimumHeight = dp(root.context, 44)
            }
            is Button -> button(root)
        }
        if (root is ViewGroup) for (i in 0 until root.childCount) settingsControls(root.getChildAt(i))
    }
}
