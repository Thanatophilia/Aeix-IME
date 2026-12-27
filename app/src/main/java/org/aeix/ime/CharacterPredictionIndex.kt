package org.aeix.ime

import android.content.res.AssetManager
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Read-only AIXPRED1 character candidates.
 *
 * Keep one instance per process. The caller should invoke [nextCharacters] on its worker thread.
 * Index files must be uncompressed APK assets with the .aixp extension.
 */
internal class CharacterPredictionIndex private constructor(
    private val bigram: MappedIndex,
    private val trigram: MappedIndex
) : PredictionSource {
    internal val bigramContextCount: Int get() = bigram.contextCount
    internal val trigramContextCount: Int get() = trigram.contextCount
    internal val mappedBytes: Long get() = bigram.fileBytes + trigram.fileBytes

    override fun nextCandidates(committedText: CharSequence, limit: Int): List<String> =
        nextCharacters(committedText, limit)

    /**
     * Return next-character candidates after [committedText].
     *
     * The last two adjacent Han characters are preferred. If that exact context is absent,
     * fall back to the last Han character. A trailing punctuation, Latin character, or space
     * ends the prediction context and returns no candidates.
     */
    fun nextCharacters(committedText: CharSequence, limit: Int = MAX_CANDIDATES): List<String> {
        if (limit <= 0) return emptyList()
        val end = committedText.length
        val last = codePointBefore(committedText, end) ?: return emptyList()
        if (!isHan(last.value)) return emptyList()

        if (last.start > 0) {
            val previous = codePointBefore(committedText, last.start)
            if (previous != null && previous.end == last.start && isHan(previous.value)) {
                val pair = committedText.subSequence(previous.start, end).toString()
                trigram.find(pair, limit).takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return bigram.find(committedText.subSequence(last.start, end).toString(), limit)
    }

    private data class PreviousCodePoint(val value: Int, val start: Int, val end: Int)

    private fun codePointBefore(text: CharSequence, end: Int): PreviousCodePoint? {
        if (end <= 0 || end > text.length) return null
        val last = text[end - 1]
        if (Character.isLowSurrogate(last)) {
            if (end < 2) return null
            val high = text[end - 2]
            if (!Character.isHighSurrogate(high)) return null
            return PreviousCodePoint(Character.toCodePoint(high, last), end - 2, end)
        }
        if (Character.isHighSurrogate(last)) return null
        return PreviousCodePoint(last.code, end - 1, end)
    }

    private fun isHan(codePoint: Int): Boolean =
        codePoint in 0x3400..0x9fff || codePoint in 0x20000..0x2fa1f

    companion object {
        internal const val BIGRAM_ASSET = "merged-bigram-top5.aixp"
        internal const val TRIGRAM_ASSET = "merged-trigram-top5.aixp"
        private val MAGIC = "AIXPRED1".toByteArray(Charsets.US_ASCII)
        private const val VERSION = 1
        private const val HEADER_BYTES = 20
        private const val ID_BYTES = 2
        private const val SCALAR_BYTES = 3
        private const val MAX_CANDIDATES = 5
        private const val MAX_SCALARS = 65535

        fun open(assets: AssetManager): CharacterPredictionIndex =
            CharacterPredictionIndex(
                MappedIndex.open(assets, BIGRAM_ASSET, expectedContextLength = 1),
                MappedIndex.open(assets, TRIGRAM_ASSET, expectedContextLength = 2)
            )

        fun openDirectory(directory: File): CharacterPredictionIndex =
            CharacterPredictionIndex(
                MappedIndex.openFile(File(directory, BIGRAM_ASSET), expectedContextLength = 1),
                MappedIndex.openFile(File(directory, TRIGRAM_ASSET), expectedContextLength = 2)
            )

        /** Names are injectable for instrumentation fixtures; production uses [open]. */
        internal fun openForTest(
            assets: AssetManager,
            bigramName: String,
            trigramName: String
        ): CharacterPredictionIndex =
            CharacterPredictionIndex(
                MappedIndex.open(assets, bigramName, expectedContextLength = 1),
                MappedIndex.open(assets, trigramName, expectedContextLength = 2)
            )
    }

    private class MappedIndex private constructor(private val bytes: ByteBuffer) {
        val contextCount: Int
        val fileBytes: Long get() = bytes.limit().toLong()
        val contextLength: Int
        private val scalarCount: Int
        private val recordSize: Int
        private val recordsOffset: Int
        private val maxCandidates: Int

        init {
            bytes.order(ByteOrder.BIG_ENDIAN)
            val magic = ByteArray(8) { bytes.get(it) }
            check(magic.contentEquals(MAGIC)) { "Invalid AIXPRED1 index magic" }
            check((bytes.get(8).toInt() and 0xff) == VERSION) { "Unsupported AIXPRED1 version" }
            contextLength = bytes.get(9).toInt() and 0xff
            val idWidth = bytes.get(10).toInt() and 0xff
            maxCandidates = bytes.get(11).toInt() and 0xff
            scalarCount = bytes.getInt(12)
            contextCount = bytes.getInt(16)
            check(contextLength in 1..2 && idWidth == ID_BYTES) { "Invalid AIXPRED1 key format" }
            check(maxCandidates in 1..MAX_CANDIDATES) { "Invalid AIXPRED1 candidate limit" }
            check(scalarCount in 1..MAX_SCALARS && contextCount >= 0) { "Invalid AIXPRED1 counts" }
            recordSize = contextLength * ID_BYTES + 1 + maxCandidates * ID_BYTES
            recordsOffset = HEADER_BYTES + scalarCount * SCALAR_BYTES
            val expectedSize = recordsOffset.toLong() + contextCount.toLong() * recordSize
            check(expectedSize == bytes.limit().toLong()) { "Invalid AIXPRED1 file length" }
        }

        fun find(context: String, limit: Int): List<String> {
            val ids = encodeContext(context) ?: return emptyList()
            var low = 0
            var high = contextCount
            while (low < high) {
                val middle = (low + high) ushr 1
                val recordOffset = recordsOffset + middle * recordSize
                val comparison = compareKey(recordOffset, ids)
                when {
                    comparison < 0 -> low = middle + 1
                    comparison > 0 -> high = middle
                    else -> return readCandidates(recordOffset, limit)
                }
            }
            return emptyList()
        }

        private fun encodeContext(context: String): IntArray? {
            val ids = IntArray(contextLength)
            var charOffset = 0
            var count = 0
            while (charOffset < context.length) {
                if (count == contextLength) return null
                val first = context[charOffset]
                val codePoint: Int
                if (Character.isHighSurrogate(first)) {
                    if (charOffset + 1 >= context.length ||
                        !Character.isLowSurrogate(context[charOffset + 1])) return null
                    codePoint = Character.toCodePoint(first, context[charOffset + 1])
                    charOffset += 2
                } else {
                    if (Character.isLowSurrogate(first)) return null
                    codePoint = first.code
                    charOffset++
                }
                ids[count++] = scalarId(codePoint)
                if (ids[count - 1] == 0) return null
            }
            return ids.takeIf { count == contextLength }
        }

        private fun compareKey(recordOffset: Int, ids: IntArray): Int {
            for (index in ids.indices) {
                val recordId = bytes.getShort(recordOffset + index * ID_BYTES).toInt() and 0xffff
                val compare = recordId.compareTo(ids[index])
                if (compare != 0) return compare
            }
            return 0
        }

        private fun readCandidates(recordOffset: Int, limit: Int): List<String> {
            val count = bytes.get(recordOffset + contextLength * ID_BYTES).toInt() and 0xff
            check(count in 1..maxCandidates) { "Invalid AIXPRED1 candidate count" }
            return List(minOf(count, limit)) { index ->
                val idOffset = recordOffset + contextLength * ID_BYTES + 1 + index * ID_BYTES
                scalar(bytes.getShort(idOffset).toInt() and 0xffff)
            }
        }

        private fun scalarId(codePoint: Int): Int {
            var low = 0
            var high = scalarCount
            while (low < high) {
                val middle = (low + high) ushr 1
                val found = scalarValue(middle + 1)
                when {
                    found < codePoint -> low = middle + 1
                    found > codePoint -> high = middle
                    else -> return middle + 1
                }
            }
            return 0
        }

        private fun scalar(id: Int): String = String(Character.toChars(scalarValue(id)))

        private fun scalarValue(id: Int): Int {
            check(id in 1..scalarCount) { "Invalid AIXPRED1 scalar ID" }
            val offset = HEADER_BYTES + (id - 1) * SCALAR_BYTES
            val codePoint = ((bytes.get(offset).toInt() and 0xff) shl 16) or
                ((bytes.get(offset + 1).toInt() and 0xff) shl 8) or
                (bytes.get(offset + 2).toInt() and 0xff)
            check(codePoint <= Character.MAX_CODE_POINT &&
                codePoint !in Character.MIN_SURROGATE.code..Character.MAX_SURROGATE.code) {
                "Invalid AIXPRED1 Unicode scalar"
            }
            return codePoint
        }

        companion object {
            fun open(assets: AssetManager, name: String, expectedContextLength: Int): MappedIndex {
                val asset = assets.openFd("prediction/$name")
                val mapped = asset.use { descriptor ->
                    FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                        channel.map(FileChannel.MapMode.READ_ONLY, descriptor.startOffset, descriptor.length)
                    }
                }
                return MappedIndex(mapped).also {
                    check(it.contextLength == expectedContextLength) { "Wrong AIXPRED1 index kind: $name" }
                }
            }

            fun openFile(file: File, expectedContextLength: Int): MappedIndex {
                check(file.isFile) { "Missing prediction index: ${file.name}" }
                val mapped = FileInputStream(file).channel.use { channel ->
                    channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
                }
                return MappedIndex(mapped).also {
                    check(it.contextLength == expectedContextLength) { "Wrong AIXPRED1 index kind: ${file.name}" }
                }
            }
        }
    }

}
