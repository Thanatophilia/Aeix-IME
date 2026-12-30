package org.aeix.ime

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.app.Activity
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.ByteArrayInputStream
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsBackupDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private lateinit var isolated: Context
    private lateinit var folder: File
    private val preferenceNames = mutableSetOf<String>()
    private val prefix = "settings-backup-test-${SystemClock.uptimeMillis()}-"

    @Before fun prepare() {
        folder = File(target.cacheDir, prefix).apply { mkdirs() }
        isolated = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = folder
            override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
                preferenceNames += name
                return target.getSharedPreferences(prefix + name, mode)
            }
        }
    }

    @After fun clean() {
        preferenceNames.forEach { target.getSharedPreferences(prefix + it, Context.MODE_PRIVATE).edit().clear().commit() }
        folder.deleteRecursively()
    }

    private fun snapshot() = SettingsBackupSnapshot(SettingsBackupPolicy.defaults() + ("schema" to "aeix_flypy"),
        KeyboardLayout.defaultPlacements(), emptyMap(),
        mapOf("letters:TEXT:q" to KeyContent("备份😀", "提示", listOf("ā", "😀")),
            "number:TEXT:1" to KeyContent(longPressOptions = emptyList())))

    private fun preferences(name: String) = isolated.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test fun strictCodecRoundTripsBothLayoutsAndKeyContents() {
        val expected = snapshot().copy(landscape = KeyboardLayout.defaultPlacements())
        val encoded = SettingsBackupCodec.encode(expected)
        assertEquals(expected, SettingsBackupCodec.decode(encoded))
        assertEquals(expected, SettingsBackupCodec.read(ByteArrayInputStream(encoded.toByteArray(Charsets.UTF_8))))
    }

    @Test fun invalidFilesAreRejectedBeforePreferencesChange() {
        val encoded = SettingsBackupCodec.encode(snapshot())
        val before = SettingsBackupStore.snapshot(isolated)
        val invalid = listOf("", "[]", encoded + " {}", encoded.dropLast(1),
            encoded.replaceFirst("\"format\":", "\"format\":\"duplicate\",\"format\":"),
            JSONObject(encoded).put("version", 999).toString(),
            JSONObject(encoded).put("format", "aeix-clipboard-history").toString(),
            JSONObject(encoded).put("private", "rejected").toString(),
            JSONObject(encoded).apply { getJSONObject("settings").put("haptics", "true") }.toString(),
            JSONObject(encoded).apply { getJSONObject("settings").remove("schema") }.toString(),
            JSONObject(encoded).apply { getJSONObject("portraitLayout").getJSONArray("letters:TEXT:q").put(0, "0") }.toString())
        invalid.forEach { text ->
            assertTrue("Invalid document must fail", runCatching { SettingsBackupCodec.decode(text) }.isFailure)
            assertEquals(before, SettingsBackupStore.snapshot(isolated))
        }
    }

    @Test fun oversizedInvalidUtf8AndExcessiveNestingAreRejected() {
        assertTrue(runCatching { SettingsBackupCodec.read(ByteArrayInputStream(ByteArray(SettingsBackupPolicy.MAX_BYTES + 1))) }.isFailure)
        assertTrue(runCatching { SettingsBackupCodec.read(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28))) }.isFailure)
        assertTrue(runCatching { SettingsBackupCodec.decode("{\"nested\":" + "[".repeat(10) + "0" + "]".repeat(10) + "}") }.isFailure)
    }

    @Test fun restoreReplacesOnlyAllowlistedValuesAndPreservesPrivacyAndDataFiles() {
        preferences("input-settings").edit().putString("unrelated", "untouched").commit()
        preferences("prediction-settings").edit().putBoolean("personal_prediction_enabled", false)
            .putString("active_model_id", "synthetic-model").commit()
        preferences("clipboard-history-settings").edit().putBoolean("auto_save_copied_text", false)
            .putString("sensitive_clip_mode", "IGNORE").commit()
        preferences("keyboard-pages").edit().putString("recent_symbols", "[\"😀\"]").commit()
        val privateFile = File(folder, "synthetic-private-data.json").apply { writeText("synthetic data unchanged") }
        val expected = snapshot()
        val encoded = SettingsBackupCodec.encode(expected)
        val pending = SettingsBackupCodec.decode(encoded)
        assertNotEquals(pending, SettingsBackupStore.snapshot(isolated))
        SettingsBackupStore.restore(isolated, pending)
        assertEquals(expected, SettingsBackupStore.snapshot(isolated))
        assertEquals("untouched", preferences("input-settings").getString("unrelated", null))
        assertFalse(preferences("prediction-settings").getBoolean("personal_prediction_enabled", true))
        assertEquals("synthetic-model", preferences("prediction-settings").getString("active_model_id", null))
        assertFalse(preferences("clipboard-history-settings").getBoolean("auto_save_copied_text", true))
        assertEquals("IGNORE", preferences("clipboard-history-settings").getString("sensitive_clip_mode", null))
        assertEquals("[\"😀\"]", preferences("keyboard-pages").getString("recent_symbols", null))
        assertEquals("synthetic data unchanged", privateFile.readText())
        assertFalse(File(folder, "settings-restore-recovery.json").exists())
        val reloaded = SettingsBackupCodec.read(ByteArrayInputStream(encoded.toByteArray()))
        assertEquals(expected, reloaded)
        SettingsBackupStore.restore(isolated, reloaded.copy(portrait = emptyMap(), contents = emptyMap()))
        assertTrue(KeyboardLayoutPrefs.load(isolated, false).isEmpty())
        assertTrue(KeyboardLayoutPrefs.loadContents(isolated).isEmpty())
    }

    @Test fun startupRecoveryRestoresOriginalPresenceWithoutTouchingUnknownKeys() {
        val managed = SettingsBackupPolicy.fields.groupBy { it.file }.mapValues { (_, fields) -> fields.map { it.key }.toSet() }
            .toMutableMap().apply {
                put("keyboard-layout", getValue("keyboard-layout") + setOf("custom_layout_portrait", "custom_layout_landscape",
                    "custom_key_contents", "landscape_default_49_migrated"))
            }
        val recovery = JSONObject().apply {
            managed.forEach { (file, keys) -> put(file, JSONObject().apply { keys.forEach { put(it, JSONObject.NULL) } }) }
            getJSONObject("input-settings").put("key_sounds", true)
        }
        File(folder, "settings-restore-recovery.json").writeText(recovery.toString())
        preferences("input-settings").edit().putBoolean("key_sounds", false).putString("unknown", "keep").commit()
        preferences("keyboard-layout").edit().putInt("height_percent_portrait", 45).commit()
        SettingsBackupStore.recover(isolated)
        assertNull(SettingsBackupStore.recoveryError)
        assertTrue(preferences("input-settings").getBoolean("key_sounds", false))
        assertEquals("keep", preferences("input-settings").getString("unknown", null))
        assertFalse(preferences("keyboard-layout").contains("height_percent_portrait"))
        assertFalse(File(folder, "settings-restore-recovery.json").exists())
    }

    @Test fun backupScreenOpensFromSettingsWithoutStoragePermissions() {
        val device = UiDevice.getInstance(instrumentation)
        EmulatorUi.prepare(device)
        device.setOrientationNatural()
        val launcher = instrumentation.startActivitySync(Intent(target, KeyboardPreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
        device.waitForIdle()
        val label = "设置与布局备份"
        instrumentation.runOnMainSync {
            val matches = ArrayList<View>()
            launcher.window.decorView.findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT)
            val entry = matches.filterIsInstance<Button>().single { it.text.toString() == label }
            val viewport = generateSequence(entry.parent) { it.parent }.filterIsInstance<ScrollView>().first()
            val bounds = Rect(0, 0, entry.width, entry.height)
            viewport.offsetDescendantRectToMyCoords(entry, bounds)
            viewport.scrollTo(0, bounds.centerY() - viewport.height / 2)
            val visible = Rect()
            assertTrue("Backup entry must be visible in settings", entry.getLocalVisibleRect(visible))
            assertEquals("Backup entry must be fully visible", Rect(0, 0, entry.width, entry.height), visible)
        }
        instrumentation.waitForIdleSync()
        val button = device.wait(Until.findObject(By.pkg(target.packageName).clazz(Button::class.java)
            .text(label).enabled(true).clickable(true)), 15000)
        assertNotNull("Expected an actionable backup entry in settings", button)
        val center = button!!.visibleCenter
        assertTrue("Failed to send the backup tap at $center", device.click(center.x, center.y))
        assertNotNull("Tapping the backup entry must open the export screen",
            device.wait(Until.findObject(By.text("导出设置与布局")), 15000))
        assertNotNull(device.findObject(By.text("从文件恢复设置与布局")))
        device.pressBack()
        assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
    }

    @Test fun restorePreviewSurvivesRotationAndRequiresExplicitConfirmation() {
        val device = UiDevice.getInstance(instrumentation)
        EmulatorUi.prepare(device)
        val files = SettingsBackupPolicy.fields.map { it.file }.distinct()
        val original = files.associateWith { target.getSharedPreferences(it, Context.MODE_PRIVATE).all.toMap() }
        val before = SettingsBackupStore.snapshot(target)
        val imported = before.copy(settings = before.settings + ("sounds" to !(before.settings.getValue("sounds") as Boolean)),
            portrait = emptyMap(), landscape = emptyMap(), contents = mapOf("letters:TEXT:q" to KeyContent("合成备份")))
        val source = File(target.cacheDir, "settings-backup-ui-test.json").apply {
            writeText(SettingsBackupCodec.encode(imported))
        }
        var activity: Activity? = null
        try {
            device.setOrientationNatural()
            activity = instrumentation.startActivitySync(Intent(target, SettingsBackupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val callback = SettingsBackupActivity::class.java.getDeclaredMethod("onActivityResult",
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java).apply { isAccessible = true }
            fun selectDocument() = instrumentation.runOnMainSync {
                callback.invoke(activity, 832, Activity.RESULT_OK, Intent().setData(Uri.fromFile(source)))
            }
            selectDocument()
            assertNotNull(device.wait(Until.findObject(By.text("确认替换设置与布局？")), 15000))
            assertEquals(before, SettingsBackupStore.snapshot(target))
            device.setOrientationLeft()
            assertNotNull(device.wait(Until.findObject(By.text("确认替换设置与布局？")), 15000))
            assertEquals(before, SettingsBackupStore.snapshot(target))
            checkNotNull(device.wait(Until.findObject(By.text("取消")), 10000)).click()
            assertNotNull(device.wait(Until.findObject(By.text("已取消，设置未更改")), 10000))
            assertEquals(before, SettingsBackupStore.snapshot(target))
            device.pressBack()
            activity = instrumentation.startActivitySync(Intent(target, SettingsBackupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            selectDocument()
            checkNotNull(device.wait(Until.findObject(By.text("恢复")), 15000)).click()
            assertNotNull(device.wait(Until.findObject(By.textContains("恢复完成")), 15000))
            assertEquals(imported, SettingsBackupStore.snapshot(target))
        } finally {
            instrumentation.runOnMainSync { activity?.finish() }
            original.forEach { (file, values) ->
                val editor = target.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear()
                values.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is Long -> editor.putLong(key, value)
                        is Float -> editor.putFloat(key, value)
                        is String -> editor.putString(key, value)
                        is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
                editor.commit()
            }
            source.delete()
            device.setOrientationNatural()
            device.waitForIdle()
        }
    }
}
