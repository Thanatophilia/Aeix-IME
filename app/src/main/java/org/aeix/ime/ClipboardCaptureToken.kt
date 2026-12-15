package org.aeix.ime

import java.nio.ByteBuffer
import java.security.MessageDigest

/** A digest lets deletion/dismissal survive restarts without duplicating clipboard text in preferences. */
internal object ClipboardCaptureToken {
    fun create(texts: List<String>, timestamp: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(ByteBuffer.allocate(8).putLong(timestamp).array())
        texts.forEach { text ->
            val bytes = text.toByteArray(Charsets.UTF_8)
            digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
