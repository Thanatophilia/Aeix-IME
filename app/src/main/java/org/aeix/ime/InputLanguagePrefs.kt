package org.aeix.ime

import android.content.Context

internal object InputLanguagePrefs {
    const val FILE = "input-language"
    const val CHINESE_KEY = "chinese"
    const val AUTO_ENGLISH_ADDRESS_KEY = "auto_english_address_fields"
    const val SHOW_PINYIN_IN_EDITOR_KEY = "show_pinyin_in_editor"

    fun isChinese(context: Context): Boolean = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getBoolean(CHINESE_KEY, false)

    fun setChinese(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(CHINESE_KEY, enabled).apply()
    }

    fun autoEnglishForAddressFields(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(AUTO_ENGLISH_ADDRESS_KEY, true)

    fun setAutoEnglishForAddressFields(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(AUTO_ENGLISH_ADDRESS_KEY, enabled).apply()
    }

    fun showPinyinInEditor(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(SHOW_PINYIN_IN_EDITOR_KEY, true)

    fun setShowPinyinInEditor(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(SHOW_PINYIN_IN_EDITOR_KEY, enabled).apply()
    }
}
