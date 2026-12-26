package org.aeix.ime

import android.content.Context

internal class PairedPunctuationPrefs(context: Context) {
    private val preferences = context.getSharedPreferences("input-settings", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = preferences.getBoolean("paired_punctuation", false)
        set(value) { preferences.edit().putBoolean("paired_punctuation", value).apply() }
}
