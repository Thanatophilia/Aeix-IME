package org.aeix.ime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class PredictionModelDeviceTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val testIds = listOf("test-model-pack", "test-bad-pack", "test-extra-pack", "test-unsafe-pack")
    private var previousModelId = PredictionPrefs.BUILTIN_MODEL_ID

    @Before fun setUp() {
        assumeTrue("Requires built-in prediction assets", PredictionPrefs.hasBuiltinIndex(target))
        val stored = PredictionPrefs.getActiveModelId(target)
        previousModelId = if (stored in testIds) PredictionPrefs.BUILTIN_MODEL_ID else stored
        testIds.forEach { PredictionModelStore.deleteModel(target, it) }
        PredictionPrefs.setActiveModelId(target, previousModelId)
    }

    @After fun tearDown() {
        testIds.forEach { PredictionModelStore.deleteModel(target, it) }
        if (PredictionPrefs.hasBuiltinIndex(target)) {
            PredictionPrefs.setActiveModelId(target, previousModelId)
        }
    }

    private fun assetBytes(name: String): ByteArray =
        target.assets.open("prediction/$name").use { it.readBytes() }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val value = byte.toInt() and 0xff
                append("0123456789abcdef"[value ushr 4])
                append("0123456789abcdef"[value and 0x0f])
            }
        }
    }

    private fun buildPack(
        id: String,
        name: String = "Test pack",
        version: String = "1.0.0",
        extraEntries: List<Pair<String, ByteArray>> = emptyList(),
        overrideHash: String? = null
    ): File {
        val files = listOf(
            CharacterPredictionIndex.BIGRAM_ASSET to assetBytes(CharacterPredictionIndex.BIGRAM_ASSET),
            CharacterPredictionIndex.TRIGRAM_ASSET to assetBytes(CharacterPredictionIndex.TRIGRAM_ASSET)
        )
        val manifest = JSONObject().apply {
            put("format", 1)
            put("id", id)
            put("name", name)
            put("version", version)
            put("description", "Device test model pack")
            put("license", "Test license")
            put("files", JSONArray().apply {
                files.forEach { (fileName, bytes) ->
                    put(JSONObject().apply {
                        put("name", fileName)
                        put("sha256", if (overrideHash != null && fileName == CharacterPredictionIndex.BIGRAM_ASSET) overrideHash else sha256(bytes))
                        put("sizeBytes", bytes.size)
                    })
                }
            })
        }
        val archive = File(target.cacheDir, "$id.aixmodel")
        ZipOutputStream(FileOutputStream(archive)).use { zip ->
            fun write(entryName: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(bytes)
                zip.closeEntry()
            }
            write("manifest.json", manifest.toString().toByteArray(Charsets.UTF_8))
            files.forEach { (fileName, bytes) -> write(fileName, bytes) }
            extraEntries.forEach { (entryName, bytes) -> write(entryName, bytes) }
        }
        return archive
    }

    @Test fun importsActivatesQueriesAndDeletesModelPack() {
        PredictionPrefs.setActiveModelId(target, PredictionPrefs.BUILTIN_MODEL_ID)
        val archive = buildPack("test-model-pack", name = "测试模型包")
        val installed = FileInputStream(archive).use { PredictionModelStore.installPack(target, it) }
        assertEquals("test-model-pack", installed.id)
        assertFalse(installed.builtin)
        val directory = requireNotNull(installed.directory)
        assertTrue(File(directory, CharacterPredictionIndex.BIGRAM_ASSET).isFile)
        assertTrue(File(directory, "manifest.json").isFile)
        PredictionPrefs.setActiveModelId(target, installed.id)
        assertEquals(installed.id, PredictionModelStore.activeModel(target)?.id)
        assertTrue(PredictionModelStore.openIndex(target).nextCharacters("我").contains("们"))
        assertTrue(PredictionModelStore.deleteModel(target, installed.id))
        assertEquals(PredictionPrefs.BUILTIN_MODEL_ID, PredictionPrefs.getActiveModelId(target))
        assertTrue(PredictionModelStore.activeModel(target)?.builtin == true)
        assertTrue(PredictionModelStore.openIndex(target).nextCharacters("我").contains("们"))
        assertFalse(directory.exists())
    }

    @Test fun rejectsPackWithWrongFileHash() {
        val archive = buildPack("test-bad-pack", overrideHash = "0".repeat(64))
        val failure = runCatching {
            FileInputStream(archive).use { PredictionModelStore.installPack(target, it) }
        }
        assertTrue(failure.isFailure)
        assertNull(PredictionModelStore.resolveModel(target, "test-bad-pack"))
        assertFalse(File(PredictionModelStore.packsDirectory(target), "test-bad-pack").exists())
    }

    @Test fun rejectsUndeclaredAndUnsafeEntries() {
        val extra = buildPack("test-extra-pack", extraEntries = listOf("extra.txt" to "extra".toByteArray()))
        assertTrue(runCatching {
            FileInputStream(extra).use { PredictionModelStore.installPack(target, it) }
        }.isFailure)
        assertNull(PredictionModelStore.resolveModel(target, "test-extra-pack"))

        val unsafe = buildPack("test-unsafe-pack", extraEntries = listOf("../evil.txt" to "evil".toByteArray()))
        assertTrue(runCatching {
            FileInputStream(unsafe).use { PredictionModelStore.installPack(target, it) }
        }.isFailure)
        assertNull(PredictionModelStore.resolveModel(target, "test-unsafe-pack"))
    }

    @Test fun parsesRemoteManifestAndRejectsInvalidEntries() {
        val valid = """{"format":1,"models":[{"id":"demo-model","name":"Demo","version":"1.0.0","description":"d","license":"MIT","sizeBytes":123,"sha256":"${"a".repeat(64)}","url":"https://example.com/demo.aixmodel"}]}"""
        val models = PredictionModelStore.parseRemoteManifest(valid)
        assertEquals(1, models.size)
        assertEquals("demo-model", models[0].id)
        assertEquals(123L, models[0].sizeBytes)
        val invalid = """{"format":1,"models":[{"id":"demo-model","name":"Demo","version":"1.0.0","sizeBytes":123,"sha256":"bad","url":"http://example.com/demo.aixmodel"}]}"""
        assertTrue(runCatching { PredictionModelStore.parseRemoteManifest(invalid) }.isFailure)
    }
}
