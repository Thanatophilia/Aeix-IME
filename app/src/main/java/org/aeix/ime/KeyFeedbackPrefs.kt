package org.aeix.ime

import android.content.Context

internal class KeyFeedbackPrefs(context: Context) {
    private val preferences = context.getSharedPreferences("input-settings", Context.MODE_PRIVATE)

    var haptics: Boolean
        get() = preferences.getBoolean("key_haptics", true)
        set(value) { preferences.edit().putBoolean("key_haptics", value).apply() }

    var sounds: Boolean
        get() = preferences.getBoolean("key_sounds", false)
        set(value) { preferences.edit().putBoolean("key_sounds", value).apply() }

    var followSystem: Boolean
        get() = preferences.getBoolean("key_follow_system", true)
        set(value) { preferences.edit().putBoolean("key_follow_system", value).apply() }
}
