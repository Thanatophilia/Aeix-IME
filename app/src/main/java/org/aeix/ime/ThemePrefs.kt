package org.aeix.ime

import android.content.Context
import android.content.res.Configuration

internal object ThemePrefs {
    const val FILE = "appearance-settings"
    const val MODE_KEY = "theme_mode"

    fun getMode(context: Context) = ThemeMode.fromValue(
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(MODE_KEY, ThemeMode.SYSTEM.value))

    fun setMode(context: Context, mode: ThemeMode) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(MODE_KEY, mode.value).apply()
    }

    fun isDark(context: Context, configuration: Configuration = context.resources.configuration) =
        getMode(context).isDark(configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)

    fun style(dark: Boolean) = if (dark) android.R.style.Theme_Material_NoActionBar
        else android.R.style.Theme_Material_Light_NoActionBar
}
