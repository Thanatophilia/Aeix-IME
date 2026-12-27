package org.aeix.ime

import android.content.res.AssetManager
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Read-only AIXPRED2 phrase candidates.
 *
 * The model maps up to [MAX_CONTEXT_LENGTH] trailing Han characters to ranked multi-character
 * candidate strings. Keep one instance per model, and query it from the prediction worker thread.
 */
internal class PhrasePredictionIndex private constructor(private val bytes: ByteBuffer) : PredictionSource {
    private val maxContextLength: Int
    private val maxCandidates: Int
    private val maxTokenChars: Int
    private val scalarCount: Int
    private val tokenCount: Int
    private val totalContextCount: Int
    private val tokensOffset: Int
    private val tokenRecordBytes: Int
    private val contextCounts: IntArray
    private val recordsOffsets: IntArray
    private val recordSizes: IntArray
    private val offsetTables: IntArray
    private val variableRecords: Boolean

    val contextCount: Int get() = totalContextCount
    val mappedBytes: Long get() = bytes.limit().toLong()

    init {
        bytes.order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(8) { bytes.get(it) }
        check(magic.contentEquals(MAGIC)) { "Invalid AIXPRED2 index magic" }
        val version = bytes.get(8).toInt() and 0xff
        check(version == VERSION_FIXED || version == VERSION_COMPACT) { "Unsupported AIXPRED2 version" }
        variableRecords = version == VERSION_COMPACT
        maxContextLength = bytes.get(9).toInt() and 0xff
        maxCandidates = bytes.get(10).toInt() and 0xff
        maxTokenChars = bytes.get(11).toInt() and 0xff
        scalarCount = bytes.getInt(12)
        tokenCount = bytes.getInt(16)
        totalContextCount = bytes.getInt(20)
        check(maxContextLength in 1..MAX_CONTEXT_LENGTH) { "Invalid AIXPRED2 context length" }
        check(maxCandidates in 1..MAX_CANDIDATES) { "Invalid AIXPRED2 candidate limit" }
        check(maxTokenChars in 1..MAX_TOKEN_CHARS) { "Invalid AIXPRED2 token length" }
        check(scalarCount in 1..MAX_SCALARS) { "Invalid AIXPRED2 scalar count" }
        check(tokenCount in 1..MAX_TOKENS) { "Invalid AIXPRED2 token count" }
        check(totalContextCount >= 0) { "Invalid AIXPRED2 context count" }
        val scalarsOffset = HEADER_BYTES
        tokensOffset = scalarsOffset + scalarCount * SCALAR_BYTES
        tokenRecordBytes = 1 + maxTokenChars * ID_BYTES
        var offset = tokensOffset + tokenCount * tokenRecordBytes
        contextCounts = IntArray(maxContextLength + 1)
        recordsOffsets = IntArray(maxContextLength + 1)
        recordSizes = IntArray(maxContextLength + 1)
        offsetTables = IntArray(maxContextLength + 1) { -1 }
        var sum = 0L
        for (length in 1..maxContextLength) {
            check(offset >= 0 && offset + 4 <= bytes.limit()) { "Truncated AIXPRED2 sections" }
            val count = bytes.getInt(offset)
            check(count >= 0) { "Invalid AIXPRED2 section count" }
            contextCounts[length] = count
            if (variableRecords) {
                val tableOffset = offset + 4
                val tableEnd = tableOffset.toLong() + (count.toLong() + 1) * 4
                check(tableEnd <= bytes.limit().toLong()) { "Truncated AIXPRED2 offset table" }
                val dataOffset = tableEnd.toInt()
                val dataSize = bytes.getInt(tableEnd.toInt() - 4)
                check(dataSize >= 0 && dataOffset.toLong() + dataSize <= bytes.limit().toLong()) {
                    "Invalid AIXPRED2 compact section"
                }
                offsetTables[length] = tableOffset
                recordsOffsets[length] = dataOffset
                recordSizes[length] = 0
                offset = dataOffset + dataSize
            } else {
                recordsOffsets[length] = offset + 4
                recordSizes[length] = length * ID_BYTES + 1 + maxCandidates * ID_BYTES
                offset += 4 + count * recordSizes[length]
            }
            sum += count
            check(offset >= 0) { "Invalid AIXPRED2 section size" }
        }
        check(sum == totalContextCount.toLong()) { "Invalid AIXPRED2 total context count" }
        check(offset == bytes.limit()) { "Invalid AIXPRED2 file length" }
    }

    override fun nextCandidates(committedText: CharSequence, limit: Int): List<String> {
        if (limit <= 0) return emptyList()
        val trailing = trailingHanCodePoints(committedText) ?: return emptyList()
        for (length in minOf(maxContextLength, trailing.size) downTo 1) {
            val ids = encodeTrailing(trailing, length) ?: continue
            val found = find(length, ids, limit)
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    private fun trailingHanCodePoints(text: CharSequence): IntArray? {
        var end = text.length
        val reversed = ArrayList<Int>(maxContextLength)
        while (end > 0 && reversed.size < maxContextLength) {
            val last = text[end - 1]
            val codePoint: Int
            if (Character.isLowSurrogate(last)) {
                if (end < 2 || !Character.isHighSurrogate(text[end - 2])) break
                codePoint = Character.toCodePoint(text[end - 2], last)
                end -= 2
            } else if (Character.isHighSurrogate(last)) {
                break
            } else {
                codePoint = last.code
                end -= 1
            }
            if (!isHan(codePoint)) break
            reversed.add(codePoint)
        }
        if (reversed.isEmpty()) return null
        reversed.reverse()
        return reversed.toIntArray()
    }

    private fun encodeTrailing(trailing: IntArray, length: Int): IntArray? {
        val ids = IntArray(length)
        val start = trailing.size - length
        for (index in 0 until length) {
            val id = scalarId(trailing[start + index])
            if (id == 0) return null
            ids[index] = id
        }
        return ids
    }

    private fun find(length: Int, ids: IntArray, limit: Int): List<String> {
        val count = contextCounts[length]
        val recordSize = recordSizes[length]
        val base = recordsOffsets[length]
        var low = 0
        var high = count
        while (low < high) {
            val middle = (low + high) ushr 1
            val offset = if (variableRecords) base + bytes.getInt(offsetTables[length] + middle * 4)
            else base + middle * recordSize
            val comparison = compareKey(offset, ids)
            when {
                comparison < 0 -> low = middle + 1
                comparison > 0 -> high = middle
                else -> return readCandidates(offset, length, limit)
            }
        }
        return emptyList()
    }

    private fun compareKey(recordOffset: Int, ids: IntArray): Int {
        for (index in ids.indices) {
            val recordId = bytes.getShort(recordOffset + index * ID_BYTES).toInt() and 0xffff
            val compare = recordId.compareTo(ids[index])
            if (compare != 0) return compare
        }
        return 0
    }

    private fun readCandidates(recordOffset: Int, length: Int, limit: Int): List<String> {
        val count = bytes.get(recordOffset + length * ID_BYTES).toInt() and 0xff
        check(count in 1..maxCandidates) { "Invalid AIXPRED2 candidate count" }
        return List(minOf(count, limit)) { index ->
            val tokenId = bytes.getShort(recordOffset + length * ID_BYTES + 1 + index * ID_BYTES).toInt() and 0xffff
            token(tokenId)
        }
    }

    private fun token(tokenId: Int): String {
        check(tokenId in 1..tokenCount) { "Invalid AIXPRED2 token ID" }
        val offset = tokensOffset + (tokenId - 1) * tokenRecordBytes
        val length = bytes.get(offset).toInt() and 0xff
        check(length in 1..maxTokenChars) { "Invalid AIXPRED2 token length" }
        val builder = StringBuilder(length * 2)
        for (index in 0 until length) {
            val scalarId = bytes.getShort(offset + 1 + index * ID_BYTES).toInt() and 0xffff
            builder.append(String(Character.toChars(scalarValue(scalarId))))
        }
        return builder.toString()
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

    private fun scalarValue(id: Int): Int {
        check(id in 1..scalarCount) { "Invalid AIXPRED2 scalar ID" }
        val offset = HEADER_BYTES + (id - 1) * SCALAR_BYTES
        val codePoint = ((bytes.get(offset).toInt() and 0xff) shl 16) or
            ((bytes.get(offset + 1).toInt() and 0xff) shl 8) or
            (bytes.get(offset + 2).toInt() and 0xff)
        check(codePoint <= Character.MAX_CODE_POINT &&
            codePoint !in Character.MIN_SURROGATE.code..Character.MAX_SURROGATE.code) {
            "Invalid AIXPRED2 Unicode scalar"
        }
        return codePoint
    }

    private fun isHan(codePoint: Int): Boolean =
        codePoint in 0x3400..0x9fff || codePoint in 0x20000..0x2fa1f

    companion object {
        internal const val ASSET_NAME = "dialogue-phrase-top5.aixp"
        private val MAGIC = "AIXPRED2".toByteArray(Charsets.US_ASCII)
        private const val VERSION_FIXED = 1
        private const val VERSION_COMPACT = 2
        private const val HEADER_BYTES = 24
        private const val ID_BYTES = 2
        private const val SCALAR_BYTES = 3
        private const val MAX_CONTEXT_LENGTH = 4
        private const val MAX_CANDIDATES = 49
        private const val MAX_TOKEN_CHARS = 4
        private const val MAX_SCALARS = 65535
        private const val MAX_TOKENS = 65535

        fun open(assets: AssetManager): PhrasePredictionIndex {
            val asset = assets.openFd("prediction/$ASSET_NAME")
            val mapped = asset.use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                    channel.map(FileChannel.MapMode.READ_ONLY, descriptor.startOffset, descriptor.length)
                }
            }
            return PhrasePredictionIndex(mapped)
        }

        fun openDirectory(directory: File): PhrasePredictionIndex =
            openFile(File(directory, ASSET_NAME))

        internal fun openFile(file: File): PhrasePredictionIndex {
            check(file.isFile) { "Missing phrase prediction index: ${file.name}" }
            val mapped = FileInputStream(file).channel.use { channel ->
                channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
            }
            return PhrasePredictionIndex(mapped)
        }
    }
}
