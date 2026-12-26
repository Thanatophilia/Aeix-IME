package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RimeAssetsTest {
    @Test fun upgradesRefreshAllSchemasWithoutReplacingTheDictionaryOrUserData() {
        val root = Files.createTempDirectory("aeix-rime-upgrade").toFile()
        try {
            val shared = File(root, "shared").apply { mkdirs() }
            val user = File(root, "user/userdict").apply { parentFile.mkdirs(); writeText("learned") }
            File(shared, ".installed").writeText("aeix-rime-assets-2")
            File(shared, "pinyin_simp.dict.yaml").writeText("existing dictionary")
            File(shared, "aeix_pinyin.schema.yaml").writeText("old full pinyin")
            val assets = mapOf("pinyin_simp.dict.yaml" to "bundled dictionary", "default.yaml" to "index",
                "aeix_pinyin.schema.yaml" to "new full pinyin", "aeix_flypy.schema.yaml" to "double pinyin")
            val opened = mutableListOf<String>()
            fun install() = RimeAssets.install(shared, assets.keys.toList()) { name ->
                opened.add(name)
                assets.getValue(name).byteInputStream()
            }
            install()
            assertEquals("new full pinyin", File(shared, "aeix_pinyin.schema.yaml").readText())
            assertEquals("double pinyin", File(shared, "aeix_flypy.schema.yaml").readText())
            assertEquals("existing dictionary", File(shared, "pinyin_simp.dict.yaml").readText())
            assertEquals("learned", user.readText())
            assertFalse(opened.contains("pinyin_simp.dict.yaml"))
            opened.clear()
            install()
            assertFalse(opened.contains("pinyin_simp.dict.yaml"))
        } finally { root.deleteRecursively() }
    }

    @Test fun missingDictionaryRepairsAnInterruptedInstallation() {
        val shared = Files.createTempDirectory("aeix-rime-install").toFile()
        try {
            File(shared, ".installed").writeText("aeix-rime-assets-2")
            val assets = mapOf("pinyin_simp.dict.yaml" to "dictionary", "aeix_pinyin.schema.yaml" to "schema")
            RimeAssets.install(shared, assets.keys.toList()) { assets.getValue(it).byteInputStream() }
            assertEquals("dictionary", File(shared, "pinyin_simp.dict.yaml").readText())
            assertEquals("schema", File(shared, "aeix_pinyin.schema.yaml").readText())
        } finally { shared.deleteRecursively() }
    }
}
