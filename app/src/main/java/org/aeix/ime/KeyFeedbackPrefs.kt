package org.aeix.ime

import android.content.Context

internal class KeyFeedbackPrefs(context: Context) {
    private val preferences = context.getSharedPreferences("input-settings", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = preferences.getBoolean("key_haptics", false)
        set(value) { preferences.edit().putBoolean("key_haptics", value).apply() }
}
