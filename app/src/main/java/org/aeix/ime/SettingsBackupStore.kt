package org.aeix.ime

import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONObject

internal object SettingsBackupStore {
    private const val MIGRATION_KEY = "landscape_default_49_migrated"
    private val layoutKeys = setOf(KeyboardLayoutPrefs.PORTRAIT_KEY, KeyboardLayoutPrefs.LANDSCAPE_KEY,
        KeyboardLayoutPrefs.CONTENT_KEY)
    private val managedKeys = SettingsBackupPolicy.fields.groupBy { it.file }.mapValues { (_, fields) ->
        fields.map { it.key }.toSet()
    }.toMutableMap().apply {
        put(KeyboardLayoutPrefs.FILE, getValue(KeyboardLayoutPrefs.FILE) + layoutKeys + MIGRATION_KEY)
    }
    @Volatile var recoveryError: String? = null
        private set

    @Synchronized fun recover(context: Context) {
        try {
            SettingsRestoreTransaction(PreferencesBackend(context.applicationContext)).recover()
            recoveryError = null
        } catch (failure: Exception) {
            recoveryError = "设置回滚尚未完成，请释放存储空间后重新打开 Aeix"
        }
    }

    @Synchronized fun snapshot(context: Context): SettingsBackupSnapshot {
        check(recoveryError == null) { recoveryError.orEmpty() }
        val settings = SettingsBackupPolicy.fields.associate { field ->
            val value = when (field.name) {
                "portraitHeight" -> KeyboardHeightPrefs.getPortrait(context)
                "landscapeHeight" -> KeyboardHeightPrefs.getLandscape(context)
                else -> context.getSharedPreferences(field.file, Context.MODE_PRIVATE).all[field.key] ?: field.default
            }
            field.name to value
        }
        return SettingsBackupSnapshot(settings, KeyboardLayoutPrefs.load(context, false),
            KeyboardLayoutPrefs.load(context, true), KeyboardLayoutPrefs.loadContents(context))
            .also(SettingsBackupPolicy::validate)
    }

    @Synchronized fun restore(context: Context, snapshot: SettingsBackupSnapshot) {
        check(recoveryError == null) { recoveryError.orEmpty() }
        SettingsBackupPolicy.validate(snapshot)
        val state = managedKeys.mapValues { (_, keys) -> keys.associateWith<String, Any?> { null }.toMutableMap() }
        SettingsBackupPolicy.fields.forEach { field -> state.getValue(field.file)[field.key] = snapshot.settings.getValue(field.name) }
        state.getValue(KeyboardLayoutPrefs.FILE).apply {
            put(KeyboardLayoutPrefs.PORTRAIT_KEY, SettingsBackupCodec.encodeLayout(snapshot.portrait).toString())
            put(KeyboardLayoutPrefs.LANDSCAPE_KEY, SettingsBackupCodec.encodeLayout(snapshot.landscape).toString())
            put(KeyboardLayoutPrefs.CONTENT_KEY, SettingsBackupCodec.encodeContents(snapshot.contents).toString())
            put(MIGRATION_KEY, true)
        }
        val backend = PreferencesBackend(context.applicationContext)
        try {
            SettingsRestoreTransaction(backend).restore(state)
        } catch (failure: Exception) {
            if (backend.hasRecovery) recoveryError = "设置回滚尚未完成，请释放存储空间后重新打开 Aeix"
            throw failure
        }
    }

    private class PreferencesBackend(private val context: Context) : SettingsRestoreBackend {
        private val recovery = AtomicFile(File(context.filesDir, "settings-restore-recovery.json"))
        val hasRecovery get() = recovery.baseFile.exists() || File(recovery.baseFile.path + ".bak").exists()

        override fun current(): SettingsPreferenceState = managedKeys.mapValues { (file, keys) ->
            val values = context.getSharedPreferences(file, Context.MODE_PRIVATE).all
            keys.associateWith { values[it] }
        }

        override fun write(state: SettingsPreferenceState) {
            validateState(state)
            state.forEach { (file, values) ->
                val editor = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
                values.forEach { (key, value) ->
                    when (value) {
                        null -> editor.remove(key)
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is String -> editor.putString(key, value)
                        else -> error("不支持的设置类型")
                    }
                }
                check(editor.commit()) { "设置写入失败" }
            }
        }

        override fun saveRecovery(state: SettingsPreferenceState) {
            validateState(state)
            val json = JSONObject().apply {
                state.forEach { (file, values) ->
                    put(file, JSONObject().apply { values.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) } })
                }
            }
            val stream = recovery.startWrite()
            try {
                stream.write(json.toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
                recovery.finishWrite(stream)
            } catch (failure: Exception) {
                recovery.failWrite(stream)
                throw failure
            }
            check(loadRecovery() == state) { "无法核验回滚记录" }
        }

        override fun loadRecovery(): SettingsPreferenceState? {
            val stream = try { recovery.openRead() } catch (missing: java.io.FileNotFoundException) {
                if (hasRecovery) throw missing else return null
            }
            val text = stream.use { input ->
                val bytes = input.readBytes()
                require(bytes.size <= SettingsBackupPolicy.MAX_BYTES * 2) { "回滚记录过大" }
                bytes.toString(Charsets.UTF_8)
            }
            val root = SettingsBackupCodec.parseObject(text)
            return root.keys().asSequence().associateWith { file ->
                val values = root.getJSONObject(file)
                values.keys().asSequence().associateWith { key -> values.get(key).takeUnless { it === JSONObject.NULL } }
            }.also(::validateState)
        }

        override fun clearRecovery() {
            recovery.delete()
            check(!recovery.baseFile.exists() && !File(recovery.baseFile.path + ".bak").exists()) { "回滚记录未清除" }
        }

        private fun validateState(state: SettingsPreferenceState) {
            require(state.keys == managedKeys.keys)
            state.forEach { (file, values) ->
                require(values.keys == managedKeys.getValue(file))
                values.forEach { (key, value) ->
                    if (value != null) {
                        val field = SettingsBackupPolicy.fields.firstOrNull { it.file == file && it.key == key }
                        require(when {
                            field != null -> field.accepts(value)
                            key == MIGRATION_KEY -> value is Boolean
                            key in layoutKeys -> value is String && value.toByteArray(Charsets.UTF_8).size <= SettingsBackupPolicy.MAX_BYTES
                            else -> false
                        })
                    }
                }
            }
        }
    }
}
