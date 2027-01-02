package org.aeix.ime

import android.content.Context

internal object EditorLanguagePrefs {
    const val FILE = "editor-language-choices"
    private const val MAX_CHOICES = 64

    fun get(context: Context, key: String?): Boolean? {
        if (key == null) return null
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return if (preferences.contains(key)) preferences.getBoolean(key, false) else null
    }

    fun set(context: Context, key: String?, chinese: Boolean) {
        if (key == null) return
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val keys = preferences.all.keys
        val update = preferences.edit()
        if (key !in keys && keys.size >= MAX_CHOICES) {
            keys.sorted().take(keys.size - MAX_CHOICES + 1).forEach { update.remove(it) }
        }
        update.putBoolean(key, chinese).apply()
    }
}
