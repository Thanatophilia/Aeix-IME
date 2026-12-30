package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class SettingsRestoreTransactionTest {
    private val original: SettingsPreferenceState = mapOf("settings" to mapOf("value" to false, "absent" to null))
    private val replacement: SettingsPreferenceState = mapOf("settings" to mapOf("value" to true, "absent" to 34))

    private class Backend(var state: SettingsPreferenceState) : SettingsRestoreBackend {
        var recovery: SettingsPreferenceState? = null
        var failSave = false
        var failWrites = 0
        var interrupt = false
        var clears = 0
        override fun current() = state
        override fun saveRecovery(state: SettingsPreferenceState) {
            if (failSave) error("disk full")
            recovery = state
        }
        override fun loadRecovery() = recovery
        override fun clearRecovery() { recovery = null; clears++ }
        override fun write(state: SettingsPreferenceState) {
            this.state = state
            if (interrupt) { interrupt = false; throw InterruptedRestore() }
            if (failWrites > 0) { failWrites--; error("partial write") }
        }
    }

    private class InterruptedRestore : Error()

    @Test fun successfulRestorePersistsAndRemovesJournal() {
        val backend = Backend(original)
        SettingsRestoreTransaction(backend).restore(replacement)
        assertEquals(replacement, backend.state)
        assertNull(backend.recovery)
        assertEquals(1, backend.clears)
    }

    @Test fun journalFailureNeverWritesSettings() {
        val backend = Backend(original).apply { failSave = true }
        assertThrows(IllegalStateException::class.java) { SettingsRestoreTransaction(backend).restore(replacement) }
        assertEquals(original, backend.state)
    }

    @Test fun partialFailureRollsBackIncludingAbsentKeys() {
        val backend = Backend(original).apply { failWrites = 1 }
        assertThrows(IllegalStateException::class.java) { SettingsRestoreTransaction(backend).restore(replacement) }
        assertEquals(original, backend.state)
        assertNull(backend.recovery)
    }

    @Test fun failedRollbackRetainsRecoveryUntilNextLaunch() {
        val backend = Backend(original).apply { failWrites = 2 }
        assertThrows(IllegalStateException::class.java) { SettingsRestoreTransaction(backend).restore(replacement) }
        assertEquals(original, backend.recovery)
        SettingsRestoreTransaction(backend).recover()
        assertEquals(original, backend.state)
        assertNull(backend.recovery)
    }

    @Test fun processInterruptionLeavesJournalAndNextLaunchRecovers() {
        val backend = Backend(original).apply { interrupt = true }
        assertThrows(InterruptedRestore::class.java) { SettingsRestoreTransaction(backend).restore(replacement) }
        assertEquals(replacement, backend.state)
        assertEquals(original, backend.recovery)
        SettingsRestoreTransaction(backend).recover()
        assertEquals(original, backend.state)
        assertNull(backend.recovery)
    }

    @Test fun pendingRecoveryIsAppliedBeforeAnotherRestore() {
        val backend = Backend(replacement).apply { recovery = original; failSave = true }
        assertThrows(IllegalStateException::class.java) { SettingsRestoreTransaction(backend).restore(replacement) }
        assertEquals(original, backend.state)
        assertNull(backend.recovery)
    }
}
