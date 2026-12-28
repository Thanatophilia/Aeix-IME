package org.aeix.ime

import android.content.Context

internal object PredictionPrefs {
    const val FILE = "prediction-settings"
    const val ENABLED_KEY = "next_character_enabled"
    const val MODEL_KEY = "active_model_id"
    const val BUILTIN_MODEL_ID = "builtin"
    const val PERSONAL_ENABLED_KEY = "personal_prediction_enabled"

    fun isEnabled(context: Context): Boolean = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getBoolean(ENABLED_KEY, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(ENABLED_KEY, enabled).apply()
    }

    fun getActiveModelId(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(MODEL_KEY, BUILTIN_MODEL_ID) ?: BUILTIN_MODEL_ID

    fun setActiveModelId(context: Context, modelId: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(MODEL_KEY, modelId).apply()
    }

    fun isPersonalEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(PERSONAL_ENABLED_KEY, true)

    fun setPersonalEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(PERSONAL_ENABLED_KEY, enabled).apply()
    }

    fun hasBuiltinIndex(context: Context): Boolean =
        context.assets.list("prediction").orEmpty().toList().contains(PhrasePredictionIndex.ASSET_NAME)

    fun isIndexAvailable(context: Context): Boolean =
        PredictionModelStore.activeModel(context) != null
}

/** Holds at most four trailing adjacent Han code points. Non-Han input clears the chain. */
internal object PredictionContext {
    private const val MAX_CONTEXT_CHARS = 4

    fun append(previous: String, committed: CharSequence): String {
        // Only the trailing Han run can survive. Bound UI-thread work even on long pastes.
        if (committed.isEmpty()) return previous
        var start = committed.length
        var count = 0
        while (start > 0 && count < MAX_CONTEXT_CHARS) {
            val codePoint = Character.codePointBefore(committed, start)
            if (!isHan(codePoint)) break
            start -= Character.charCount(codePoint)
            count++
        }
        if (count == 0) return ""
        val suffix = committed.subSequence(start, committed.length).toString()
        return if (start > 0 || count == MAX_CONTEXT_CHARS) suffix else trimContext(previous + suffix)
    }

    fun fromBeforeCursor(text: CharSequence?): String =
        if (text == null) "" else append("", text)

    private fun trimContext(text: String): String {
        var start = text.length
        var count = 0
        while (start > 0 && count < MAX_CONTEXT_CHARS) {
            val last = text[start - 1]
            start = if (Character.isLowSurrogate(last) && start >= 2 &&
                Character.isHighSurrogate(text[start - 2])) start - 2 else start - 1
            count++
        }
        return text.substring(start)
    }

    private fun isHan(codePoint: Int): Boolean =
        codePoint in 0x3400..0x9fff || codePoint in 0x20000..0x2fa1f
}
