package org.aeix.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorInputPolicyTest {
    @Test fun noPersonalizedLearningKeepsOrdinaryPredictionsWithoutPersonalData() {
        val policy = EditorInputPolicy.classify(
            InputType.TYPE_CLASS_TEXT,
            EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        )
        assertTrue(policy.supportsPredictions)
        assertFalse(policy.supportsPersonalPredictions)
        assertFalse(policy.allowsRimeUserDictionary)
        assertTrue(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = true))
    }

    @Test fun normalTextEditorsAllowPersonalPredictions() {
        val policy = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_DONE)
        assertTrue(policy.supportsPredictions)
        assertTrue(policy.supportsPersonalPredictions)
        assertTrue(policy.allowsRimeUserDictionary)
    }

    @Test fun noSuggestionsDisablesPostCommitPredictionsAndLearning() {
        val policy = EditorInputPolicy.classify(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            EditorInfo.IME_ACTION_DONE
        )
        assertFalse(policy.supportsPredictions)
        assertFalse(policy.supportsPersonalPredictions)
        assertFalse(policy.allowsRimeUserDictionary)
        assertTrue(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = true))
    }

    @Test fun allPasswordVariantsDisablePersonalPredictions() {
        val types = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        )
        for (type in types) {
            val policy = EditorInputPolicy.classify(type, EditorInfo.IME_ACTION_DONE)
            assertTrue(policy.isPassword)
            assertFalse(policy.supportsPersonalPredictions)
            assertFalse(policy.allowsRimeUserDictionary)
        }
    }

    @Test fun chromeOmniboxUsesCurrentLanguageAndDisablesPredictions() {
        val policy = EditorInputPolicy.classify(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            EditorInfo.IME_ACTION_GO,
            packageName = "com.android.chrome"
        )

        assertEquals(EditorInputPolicy.Kind.SEARCH_OR_ADDRESS, policy.kind)
        assertTrue(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = true))
        assertFalse(policy.supportsPredictions)
    }

    @Test fun searchOrAddressFieldsIgnoreAsciiDefaultAndKeepTheSelectedLanguage() {
        val uri = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        val policies = listOf(
            EditorInputPolicy.classify(uri, EditorInfo.IME_ACTION_SEARCH),
            EditorInputPolicy.classify(uri, EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_FORCE_ASCII,
                packageName = "com.android.chrome"),
            EditorInputPolicy.classify(uri, EditorInfo.IME_ACTION_GO, hintText = "Search or type URL")
        )

        for (policy in policies) {
            assertEquals(EditorInputPolicy.Kind.SEARCH_OR_ADDRESS, policy.kind)
            assertTrue(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = true))
        }
    }

    @Test fun dedicatedAddressAndEmailFieldsCanChooseEnglishByDefault() {
        val url = EditorInputPolicy.classify(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            EditorInfo.IME_ACTION_GO
        )
        val email = EditorInputPolicy.classify(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            EditorInfo.IME_ACTION_NEXT
        )

        for (policy in listOf(url, email)) {
            assertFalse(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = true))
            assertTrue(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = false))
        }
        assertEquals(EditorInputPolicy.Kind.ADDRESS, url.kind)
        assertEquals(EditorInputPolicy.Kind.EMAIL, email.kind)
    }

    @Test fun termuxNullInputUsesTerminalPathAndInheritsCurrentLanguage() {
        val policy = EditorInputPolicy.classify(
            InputType.TYPE_NULL,
            EditorInfo.IME_ACTION_NONE,
            packageName = "com.termux"
        )

        assertEquals(EditorInputPolicy.Kind.TERMINAL, policy.kind)
        assertTrue(policy.usesTerminalInput)
        assertTrue(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = true))
        assertFalse(policy.supportsPredictions)
    }

    @Test fun termuxNoClassVisiblePasswordPatternIsRecognizedAsTerminal() {
        val inputType = InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val policy = EditorInputPolicy.classify(inputType, EditorInfo.IME_ACTION_NONE, packageName = "com.termux")

        assertEquals(EditorInputPolicy.Kind.TERMINAL, policy.kind)
        assertTrue(policy.usesTerminalInput)
        assertFalse(policy.isPassword)
    }

    @Test fun realPasswordRestrictionsRemainIndependentFromLanguageMode() {
        val policy = EditorInputPolicy.classify(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            EditorInfo.IME_ACTION_DONE
        )

        assertEquals(EditorInputPolicy.Kind.PASSWORD, policy.kind)
        assertTrue(policy.isPassword)
        assertTrue(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = true))
        assertFalse(policy.supportsPredictions)
    }

    @Test fun numericEditorsHonorEnglishDefaultHints() {
        val policy = EditorInputPolicy.classify(
            InputType.TYPE_CLASS_NUMBER,
            EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_FORCE_ASCII
        )

        assertEquals(EditorInputPolicy.Kind.OTHER, policy.kind)
        assertTrue(policy.forceEnglishDefault)
        assertFalse(policy.initialChineseMode(preferredChinese = true, autoEnglishForAddressFields = false))
    }
}
