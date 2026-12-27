package org.aeix.ime

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal data class LearnedWord(val pinyin: String, val text: String, val stats: String) {
    val key = pinyin + " \t" + text
    val commits: Int
    val lastUse: Long

    init {
        require(pinyin.length in 1..512 && pinyin.split(' ').all { part ->
            part.length in 1..8 && part.all { it in 'a'..'z' }
        })
        require(text.length in 1..256 && text.isNotBlank() && text.none { it.isISOControl() })
        text.encodeToByteArray(throwOnInvalidSequence = true)
        val fields = requireNotNull(STATS.matchEntire(stats)).groupValues
        commits = fields[1].toInt()
        require(fields[2].toDouble() in 0.0..10000.0)
        lastUse = fields[3].toLong()
    }

    private companion object {
        val STATS = Regex("c=(-?[0-9]{1,9}) d=([0-9]{1,5}(?:[.][0-9]{1,12})?(?:e[+-][0-9]{1,3})?) t=([0-9]{1,15})")
    }
}

internal class UserLexicon private constructor(val tick: Long, private val words: Map<String, LearnedWord>) {
    val visible = words.values.filter { it.commits >= 0 }.sortedByDescending { it.lastUse }

    init {
        require(tick in 0..999_999_999_999_999L && words.size <= MAX_WORDS)
        require(words.values.all { it.lastUse <= tick })
    }

    fun edit(previous: LearnedWord?, pinyin: String, text: String): UserLexicon {
        val updated = words.toMutableMap()
        if (previous != null) check(updated.remove(previous.key) == previous)
        val next = tick + 1
        val word = LearnedWord(pinyin, text, previous?.stats ?: "c=1 d=1 t=" + next)
        require((updated[word.key]?.commits ?: -1) < 0)
        updated[word.key] = word
        return UserLexicon(if (previous == null) next else tick, updated)
    }

    fun delete(previous: LearnedWord): UserLexicon {
        check(words[previous.key] == previous)
        return UserLexicon(tick, words - previous.key)
    }

    fun changesFrom(original: UserLexicon): ByteArray {
        val changes = StringBuilder()
        for (key in original.words.keys) {
            if (key !in words) changes.append(key).append("\t\n")
        }
        var size = tick.toString().length + 1
        for ((key, word) in words) {
            size += key.encodeToByteArray().size + word.stats.length + 2
            require(size <= MAX_BYTES)
            if (original.words[key] != word) changes.append(key).append('\t').append(word.stats).append('\n')
        }
        return changes.toString().encodeToByteArray()
    }

    fun export(output: OutputStream) {
        val payload = (tick.toString() + "\n").encodeToByteArray() + changesFrom(empty())
        val data = DataOutputStream(output)
        data.writeUTF(FORMAT)
        data.writeInt(payload.size)
        data.write(payload)
        data.write(MessageDigest.getInstance("SHA-256").digest(payload))
        data.flush()
    }

    companion object {
        private const val MAX_BYTES = 8 * 1024 * 1024
        private const val MAX_WORDS = 50000
        private const val FORMAT = "Aeix-pinyin_simp-1"

        fun empty() = UserLexicon(0, emptyMap())

        fun restore(input: InputStream): UserLexicon {
            val data = DataInputStream(input.buffered())
            require(data.readUTF() == FORMAT)
            val size = data.readInt()
            require(size in 2..MAX_BYTES)
            val payload = ByteArray(size).also(data::readFully)
            val digest = ByteArray(32).also(data::readFully)
            require(data.read() == -1 && MessageDigest.isEqual(digest, MessageDigest.getInstance("SHA-256").digest(payload)))
            return parse(payload)
        }

        fun parse(payload: ByteArray): UserLexicon {
            require(payload.size in 2..MAX_BYTES && payload.last() == '\n'.code.toByte())
            val rows = payload.decodeToString(endIndex = payload.size - 1, throwOnInvalidSequence = true)
                .splitToSequence('\n').iterator()
            val tick = rows.next().toLong()
            val words = linkedMapOf<String, LearnedWord>()
            for (line in rows) {
                require(line.length in 1..1024 && words.size < MAX_WORDS)
                val fields = line.split('\t', limit = 4)
                require(fields.size == 3 && fields[0].endsWith(' '))
                val word = LearnedWord(fields[0].dropLast(1), fields[1], fields[2])
                require(words.put(word.key, word) == null)
            }
            return UserLexicon(tick, words)
        }
    }
}
