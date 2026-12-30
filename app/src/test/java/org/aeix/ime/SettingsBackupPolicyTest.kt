package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class SettingsBackupPolicyTest {
    private fun snapshot(settings: Map<String, Any> = SettingsBackupPolicy.defaults(),
        portrait: Map<String, KeyPlacement> = emptyMap(), contents: Map<String, KeyContent> = emptyMap()) =
        SettingsBackupSnapshot(settings, portrait, emptyMap(), contents)

    @Test fun defaultAndEditorLayoutsAreAccepted() {
        SettingsBackupPolicy.validate(snapshot())
        SettingsBackupPolicy.validate(snapshot(portrait = KeyboardLayout.defaultPlacements()))
    }

    @Test fun scopeDoesNotIncludeHistoriesPrivacyFlagsOrModelSelection() {
        assertEquals(16, SettingsBackupPolicy.fields.size)
        assertFalse(SettingsBackupPolicy.fields.any { it.file in setOf("clipboard-history-settings", "keyboard-pages") })
        assertFalse(SettingsBackupPolicy.fields.any { it.key in setOf("active_model_id", "personal_prediction_enabled") })
    }

    @Test fun missingUnknownAndWrongTypeFieldsAreRejected() {
        for (settings in listOf(SettingsBackupPolicy.defaults() - "theme",
            SettingsBackupPolicy.defaults() + ("private" to "not-allowed"),
            SettingsBackupPolicy.defaults() + ("haptics" to "true"),
            SettingsBackupPolicy.defaults() + ("portraitHeight" to 34.0))) {
            assertThrows(IllegalArgumentException::class.java) { SettingsBackupPolicy.validate(snapshot(settings)) }
        }
    }

    @Test fun invalidRangesAndSchemasAreRejected() {
        for ((name, value) in listOf("theme" to 3, "schema" to "external", "portraitHeight" to 51,
            "landscapeHeight" to 71, "portraitSpacing" to -1, "landscapeSpacing" to 65,
            "longPressSensitivity" to 26)) {
            assertThrows(IllegalArgumentException::class.java) {
                SettingsBackupPolicy.validate(snapshot(SettingsBackupPolicy.defaults() + (name to value)))
            }
        }
    }

    @Test fun unknownNonFiniteAndOverlappingPlacementsAreRejected() {
        val defaults = KeyboardLayout.defaultPlacements()
        for (placements in listOf(mapOf("unknown" to KeyPlacement(0f, 0f, .1f, .25f)),
            mapOf("letters:TEXT:q" to KeyPlacement(Float.NaN, 0f, .1f, .25f)),
            mapOf("letters:TEXT:q" to KeyPlacement(0f, 0f, Float.POSITIVE_INFINITY, .25f)),
            mapOf("letters:TEXT:q" to KeyPlacement(.95f, 0f, .1f, .25f)),
            mapOf("letters:TEXT:q" to defaults.getValue("letters:TEXT:w")))) {
            assertThrows(IllegalArgumentException::class.java) { SettingsBackupPolicy.validate(snapshot(portrait = placements)) }
        }
    }

    @Test fun customTextHintsEmptyAlternatesAndUnicodeAreAccepted() {
        SettingsBackupPolicy.validate(snapshot(contents = mapOf("letters:TEXT:q" to KeyContent("备份😀", "提示", listOf("ā", "😀")),
            "number:TEXT:1" to KeyContent(longPressOptions = emptyList()))))
    }

    @Test fun invalidCustomContentCannotBeSilentlyDropped() {
        for (content in listOf(KeyContent(text = " "), KeyContent(text = "字".repeat(33)),
            KeyContent(hint = "字".repeat(33)), KeyContent(longPressOptions = listOf(" ")),
            KeyContent(longPressOptions = List(11) { "字" }), KeyContent(longPressOptions = listOf("字".repeat(17))))) {
            assertThrows(IllegalArgumentException::class.java) {
                SettingsBackupPolicy.validate(snapshot(contents = mapOf("letters:TEXT:q" to content)))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackupPolicy.validate(snapshot(contents = mapOf("letters:DELETE:⌫" to KeyContent("不可覆盖"))))
        }
    }
}
