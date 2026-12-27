package org.aeix.ime

import android.content.Context

internal object PredictionPrefs {
    const val FILE = "prediction-settings"
    const val ENABLED_KEY = "next_character_enabled"
    const val MODEL_KEY = "active_model_id"
    const val BUILTIN_MODEL_ID = "builtin"
    const val PERSONAL_ENABLED_KEY = "personal_prediction_enabled"
    const val CANDIDATE_LIMIT_KEY = "candidate_limit"
    val CANDIDATE_LIMITS = listOf(5, 10, 20, MAX_PREDICTION_CANDIDATES)

    fun getCandidateLimit(context: Context): Int =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getInt(CANDIDATE_LIMIT_KEY, MAX_PREDICTION_CANDIDATES)
            .takeIf { it in CANDIDATE_LIMITS } ?: MAX_PREDICTION_CANDIDATES

    fun setCandidateLimit(context: Context, limit: Int) {
        require(limit in CANDIDATE_LIMITS)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(CANDIDATE_LIMIT_KEY, limit).apply()
    }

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
        var context = previous
        var offset = 0
        while (offset < committed.length) {
            val first = committed[offset]
            val codePoint: Int
            val end: Int
            if (Character.isHighSurrogate(first)) {
                if (offset + 1 >= committed.length || !Character.isLowSurrogate(committed[offset + 1])) {
                    context = ""
                    offset++
                    continue
                }
                codePoint = Character.toCodePoint(first, committed[offset + 1])
                end = offset + 2
            } else if (Character.isLowSurrogate(first)) {
                context = ""
                offset++
                continue
            } else {
                codePoint = first.code
                end = offset + 1
            }
            if (isHan(codePoint)) {
                context += committed.subSequence(offset, end)
                context = trimContext(context)
            } else {
                context = ""
            }
            offset = end
        }
        return context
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
