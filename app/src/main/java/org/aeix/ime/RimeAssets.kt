package org.aeix.ime

import java.io.File
import java.io.InputStream

internal object RimeAssets {
    fun install(shared: File, names: List<String>, open: (String) -> InputStream) {
        shared.mkdirs()
        val marker = File(shared, ".installed")
        if (!marker.exists() || !File(shared, "pinyin_simp.dict.yaml").exists()) {
            for (name in names) open(name).use { input -> File(shared, name).outputStream().use { output -> input.copyTo(output) } }
        } else {
            for (name in names.filter { it.endsWith(".schema.yaml") || it == "default.yaml" }) {
                val contents = open(name).use { it.readBytes() }
                val destination = File(shared, name)
                if (!destination.exists() || !destination.readBytes().contentEquals(contents)) destination.writeBytes(contents)
            }
        }
        marker.writeText("aeix-rime-assets-3")
    }
}
