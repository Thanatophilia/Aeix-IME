package org.aeix.ime

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

internal data class Shortcut(val code: String, val text: String) {
    init {
        require(code.length in 1..32 && code.all { it in 'a'..'z' }) { "编码须为 1–32 位小写字母" }
        require(text.length in 1..256 && text.isNotBlank() && text.none { it.isISOControl() }) {
            "短语须为 1–256 个字符，不含控制符"
        }
        text.encodeToByteArray(throwOnInvalidSequence = true)
    }
}

internal class ShortcutStore(directory: File) {
    private val file = File(directory, "shortcuts-v1.bin")

    private var revision = -1L
    private var index = emptyMap<String, String>()

    fun lookup(code: String): String? = synchronized(lock) {
        if (revision != generation) {
            index = entries().associate { it.code to it.text }
            revision = generation
        }
        index[code]
    }

    fun entries(): List<Shortcut> = synchronized(lock) {
        if (file.exists()) file.inputStream().buffered().use { decode(it) } else emptyList()
    }

    fun edit(previous: Shortcut?, replacement: Shortcut?) = synchronized(lock) {
        require(previous != null || replacement != null)
        val current = entries().toMutableList()
        if (previous != null) check(current.remove(previous)) { "短语已变更，请刷新" }
        if (replacement != null) current.add(replacement)
        save(current.sortedBy { it.code })
    }

    fun export(): ByteArray = encode(entries())

    fun restore(input: InputStream) {
        val restored = decode(input.buffered())
        synchronized(lock) { save(restored) }
    }

    private fun save(items: List<Shortcut>) {
        val bytes = encode(items)
        val temporary = File.createTempFile("shortcuts-", ".tmp", file.parentFile)
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            check(temporary.renameTo(file)) { "无法替换短语库" }
            generation++
        } finally {
            temporary.delete()
        }
    }

    private fun encode(items: List<Shortcut>): ByteArray {
        require(items.size <= MAX_COUNT) { "短语数量超限" }
        require(items.distinctBy { it.code }.size == items.size) { "编码已存在" }
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { output ->
            output.writeUTF(FORMAT)
            output.writeInt(items.size)
            for (item in items) {
                output.writeUTF(item.code)
                output.writeUTF(item.text)
            }
        }
        val payload = buffer.toByteArray()
        return payload + MessageDigest.getInstance("SHA-256").digest(payload)
    }

    private fun decode(input: InputStream): List<Shortcut> {
        val digest = MessageDigest.getInstance("SHA-256")
        val data = DataInputStream(DigestInputStream(input, digest))
        require(data.readUTF() == FORMAT)
        val count = data.readInt()
        require(count in 0..MAX_COUNT)
        val items = List(count) { Shortcut(data.readUTF(), data.readUTF()) }
        val actual = digest.digest()
        val expected = ByteArray(32)
        data.readFully(expected)
        require(data.read() == -1 && actual.contentEquals(expected)) { "短语备份校验失败" }
        return items
    }

    private companion object {
        val lock = Any()
        var generation = 0L
        const val FORMAT = "Aeix-Shortcuts-1"
        const val MAX_COUNT = 2000
    }
}
