package org.aeix.ime

import android.content.Context

internal object InputModePrefs {
    const val FULL_PINYIN_SCHEMA = "aeix_pinyin"
    const val FLYPY_SCHEMA = "aeix_flypy"
    const val FILE = "input-settings"
    const val SCHEMA_KEY = "schema"

    fun getSchema(context: Context): String = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getString(SCHEMA_KEY, FULL_PINYIN_SCHEMA)
        .takeIf { it == FLYPY_SCHEMA } ?: FULL_PINYIN_SCHEMA

    fun setSchema(context: Context, schema: String) {
        require(schema == FULL_PINYIN_SCHEMA || schema == FLYPY_SCHEMA)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(SCHEMA_KEY, schema).apply()
    }
}
