package org.aeix.ime

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle

open class AeixActivity : Activity() {
    private lateinit var appearance: SharedPreferences
    private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ThemePrefs.MODE_KEY && !isFinishing && !isDestroyed) recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = ThemePrefs.isDark(this)
        AeixUi.setDark(dark)
        setTheme(ThemePrefs.style(dark))
        super.onCreate(savedInstanceState)
        appearance = getSharedPreferences(ThemePrefs.FILE, Context.MODE_PRIVATE)
        appearance.registerOnSharedPreferenceChangeListener(themeListener)
    }

    override fun onDestroy() {
        if (::appearance.isInitialized) appearance.unregisterOnSharedPreferenceChangeListener(themeListener)
        super.onDestroy()
    }
}
