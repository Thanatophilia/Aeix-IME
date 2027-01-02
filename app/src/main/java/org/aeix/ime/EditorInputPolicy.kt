package org.aeix.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.security.MessageDigest

/** Describes editor capabilities without treating them as a language lock. */
internal data class EditorInputPolicy(
    val kind: Kind,
    val supportsPredictions: Boolean,
    val supportsPersonalPredictions: Boolean,
    val allowsRimeUserDictionary: Boolean,
    val usesTerminalInput: Boolean,
    val isPassword: Boolean,
    val forceEnglishDefault: Boolean
) {
    enum class Kind {
        TEXT,
        SEARCH_OR_ADDRESS,
        ADDRESS,
        EMAIL,
        TERMINAL,
        PASSWORD,
        OTHER
    }

    fun initialChineseMode(
        preferredChinese: Boolean,
        autoEnglishForAddressFields: Boolean,
        manuallySelectedChinese: Boolean? = null
    ): Boolean = when {
        manuallySelectedChinese != null -> manuallySelectedChinese
        kind == Kind.SEARCH_OR_ADDRESS || kind == Kind.TERMINAL -> preferredChinese
        kind == Kind.ADDRESS || kind == Kind.EMAIL ->
            preferredChinese && !autoEnglishForAddressFields && !forceEnglishDefault
        kind == Kind.OTHER -> false
        else -> preferredChinese && !forceEnglishDefault
    }

    fun languagePreferenceKey(
        packageName: String?,
        fieldId: Int,
        fieldName: String?,
        inputType: Int,
        imeOptions: Int
    ): String? {
        if (packageName.isNullOrBlank()) return null
        if (kind == Kind.SEARCH_OR_ADDRESS || kind == Kind.TERMINAL) return null
        if ((kind == Kind.TEXT || kind == Kind.PASSWORD) && !forceEnglishDefault) return null
        val identity = listOf(packageName, fieldId.toString(), fieldName.orEmpty(), kind.name,
            (inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)).toString(),
            (imeOptions and EditorInfo.IME_MASK_ACTION).toString())
            .joinToString("") { "${it.length}:$it" }
        return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    companion object {
        private const val TERMUX_PACKAGE = "com.termux"

        fun from(info: EditorInfo): EditorInputPolicy = classify(
            info.inputType,
            info.imeOptions,
            info.hintText?.toString(),
            info.packageName
        )

        internal fun classify(
            inputType: Int,
            imeOptions: Int,
            hintText: String? = null,
            packageName: String? = null
        ): EditorInputPolicy {
            val inputClass = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            val action = imeOptions and EditorInfo.IME_MASK_ACTION
            val password = (inputClass == InputType.TYPE_CLASS_TEXT && variation in setOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (inputClass == InputType.TYPE_CLASS_NUMBER &&
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)

            val noClassTermuxShell = packageName == TERMUX_PACKAGE && inputClass == 0 &&
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
                (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
            val terminal = inputType == InputType.TYPE_NULL || noClassTermuxShell
            val uri = inputClass == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_URI
            val email = inputClass == InputType.TYPE_CLASS_TEXT && variation in setOf(
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            )
            val normalizedHint = hintText.orEmpty().lowercase()
            val mixedAddressHint = normalizedHint.contains("search") &&
                (normalizedHint.contains("url") || normalizedHint.contains("address") || normalizedHint.contains("website"))
            val chromeSearchOrAddress = packageName == "com.android.chrome" && inputClass == InputType.TYPE_CLASS_TEXT &&
                action in setOf(EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH)
            val searchOrAddress = !password && !terminal && (chromeSearchOrAddress ||
                (uri && action == EditorInfo.IME_ACTION_SEARCH) ||
                ((uri || inputClass == InputType.TYPE_CLASS_TEXT) && mixedAddressHint))
            val forceEnglishDefault = (imeOptions and EditorInfo.IME_FLAG_FORCE_ASCII) != 0

            val kind = when {
                password -> Kind.PASSWORD
                terminal -> Kind.TERMINAL
                searchOrAddress -> Kind.SEARCH_OR_ADDRESS
                uri -> Kind.ADDRESS
                email -> Kind.EMAIL
                inputClass == InputType.TYPE_CLASS_TEXT -> Kind.TEXT
                else -> Kind.OTHER
            }
            val noSuggestions = (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
            val allowsLearning = !password && !noSuggestions &&
                (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0
            val supportsPredictions = kind == Kind.TEXT && action != EditorInfo.IME_ACTION_SEARCH && !noSuggestions
            return EditorInputPolicy(
                kind = kind,
                supportsPredictions = supportsPredictions,
                supportsPersonalPredictions = supportsPredictions && allowsLearning,
                allowsRimeUserDictionary = allowsLearning,
                usesTerminalInput = terminal,
                isPassword = password,
                forceEnglishDefault = forceEnglishDefault
            )
        }
    }
}
