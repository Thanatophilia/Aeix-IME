package org.aeix.ime

import android.content.Context

internal object InputModePrefs {
    const val FULL_PINYIN_SCHEMA = "aeix_pinyin"
    const val FLYPY_SCHEMA = "aeix_flypy"
    const val FILE = "input-settings"
    const val SCHEMA_KEY = "schema"
    const val FLYPY_HINTS_KEY = "show_flypy_key_hints"

    fun getSchema(context: Context): String = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getString(SCHEMA_KEY, FULL_PINYIN_SCHEMA)
        .takeIf { it == FLYPY_SCHEMA } ?: FULL_PINYIN_SCHEMA

    fun setSchema(context: Context, schema: String) {
        require(schema == FULL_PINYIN_SCHEMA || schema == FLYPY_SCHEMA)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(SCHEMA_KEY, schema).apply()
    }

    fun getFlypyHintsEnabled(context: Context): Boolean = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getBoolean(FLYPY_HINTS_KEY, true)

    fun setFlypyHintsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(FLYPY_HINTS_KEY, enabled).apply()
    }
}
