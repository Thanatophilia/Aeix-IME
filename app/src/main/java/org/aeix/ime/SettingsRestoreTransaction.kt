package org.aeix.ime

internal typealias SettingsPreferenceState = Map<String, Map<String, Any?>>

internal interface SettingsRestoreBackend {
    fun current(): SettingsPreferenceState
    fun write(state: SettingsPreferenceState)
    fun saveRecovery(state: SettingsPreferenceState)
    fun loadRecovery(): SettingsPreferenceState?
    fun clearRecovery()
}

internal class SettingsRestoreTransaction(private val backend: SettingsRestoreBackend) {
    fun recover() {
        val previous = backend.loadRecovery() ?: return
        backend.write(previous)
        backend.clearRecovery()
    }

    fun restore(state: SettingsPreferenceState) {
        recover()
        val previous = backend.current()
        backend.saveRecovery(previous)
        try {
            backend.write(state)
            backend.clearRecovery()
        } catch (failure: Exception) {
            try {
                backend.write(previous)
                backend.clearRecovery()
            } catch (rollback: Exception) {
                failure.addSuppressed(rollback)
                throw IllegalStateException("恢复未完成；已保留回滚记录，请释放存储空间后重新打开 Aeix", failure)
            }
            throw IllegalStateException("恢复失败，已还原原有设置", failure)
        }
    }
}
