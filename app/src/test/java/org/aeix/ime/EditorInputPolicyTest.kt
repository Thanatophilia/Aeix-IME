package org.aeix.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test fun manualChineseSelectionOverridesAsciiDefaultAfterRecreation() {
        repeat(3) {
            val policy = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT,
                EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_FORCE_ASCII)
            assertFalse(policy.initialChineseMode(true, true))
            assertTrue(policy.initialChineseMode(false, true, manuallySelectedChinese = true))
        }
    }

    @Test fun explicitEnglishSelectionOverridesGlobalChinesePreference() {
        val policy = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_FORCE_ASCII)
        assertFalse(policy.initialChineseMode(true, false, manuallySelectedChinese = false))
    }

    @Test fun manualLanguageDoesNotEnablePasswordLearningOrPredictions() {
        val policy = EditorInputPolicy.classify(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_FORCE_ASCII)
        assertTrue(policy.initialChineseMode(false, true, manuallySelectedChinese = true))
        assertTrue(policy.isPassword)
        assertFalse(policy.supportsPredictions)
        assertFalse(policy.supportsPersonalPredictions)
        assertFalse(policy.allowsRimeUserDictionary)
    }

    @Test fun recreatedEditorHasStableLanguageKeyWithoutSelectionOrContent() {
        val options = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_FORCE_ASCII
        val policy = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, options)
        val first = policy.languagePreferenceKey("example.chat", 17, "comment", InputType.TYPE_CLASS_TEXT, options)
        val recreated = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, options)
            .languagePreferenceKey("example.chat", 17, "comment", InputType.TYPE_CLASS_TEXT,
                options or EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        assertNotNull(first)
        assertEquals(first, recreated)
        assertTrue(first!!.matches(Regex("[0-9a-f]{64}")))
    }

    @Test fun languageKeysSeparateApplicationsFieldsTypesAndActions() {
        val options = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_FORCE_ASCII
        val text = InputType.TYPE_CLASS_TEXT
        val policy = EditorInputPolicy.classify(text, options)
        val expected = policy.languagePreferenceKey("example.chat", 17, "comment", text, options)
        for (other in listOf(
            policy.languagePreferenceKey("example.browser", 17, "comment", text, options),
            policy.languagePreferenceKey("example.chat", 18, "comment", text, options),
            policy.languagePreferenceKey("example.chat", 17, "message", text, options),
            policy.languagePreferenceKey("example.chat", 17, "comment", text, EditorInfo.IME_ACTION_GO),
            EditorInputPolicy.classify(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, options)
                .languagePreferenceKey("example.chat", 17, "comment", text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, options),
            EditorInputPolicy.classify(InputType.TYPE_CLASS_NUMBER, options)
                .languagePreferenceKey("example.chat", 17, "comment", InputType.TYPE_CLASS_NUMBER, options),
            EditorInputPolicy.classify(text or InputType.TYPE_TEXT_VARIATION_PASSWORD, options)
                .languagePreferenceKey("example.chat", 17, "comment", text or InputType.TYPE_TEXT_VARIATION_PASSWORD, options)
        )) assertNotEquals(expected, other)
    }

    @Test fun ordinaryChatSearchAndTerminalEditorsKeepGlobalLanguageBehavior() {
        val policies = listOf(
            EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND),
            EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
                EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_FORCE_ASCII),
            EditorInputPolicy.classify(InputType.TYPE_NULL, EditorInfo.IME_ACTION_NONE))
        for (policy in policies) {
            assertNull(policy.languagePreferenceKey("example.editor", 0, null, 0, 0))
            assertTrue(policy.initialChineseMode(true, true))
            assertFalse(policy.initialChineseMode(false, true))
        }
    }

    @Test fun missingPackageCannotCreateAnApplicationWideLanguageChoice() {
        val policy = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_FORCE_ASCII)
        assertNull(policy.languagePreferenceKey(null, 0, null, InputType.TYPE_CLASS_TEXT, 0))
        assertNull(policy.languagePreferenceKey(" ", 0, null, InputType.TYPE_CLASS_TEXT, 0))
    }
}
