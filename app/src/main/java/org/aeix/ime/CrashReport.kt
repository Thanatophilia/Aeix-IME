package org.aeix.ime

import java.util.Collections
import java.util.IdentityHashMap

internal object CrashReport {
    fun trace(error: Throwable): String = buildString {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = error
        var causes = 0
        while (current != null && causes < 8 && visited.add(current)) {
            if (causes > 0) append("Caused by: ")
            append(current.javaClass.name.take(256)).append('\n')
            for (frame in current.stackTrace.take(32)) {
                append("    at ").append(frame.toString().take(512)).append('\n')
            }
            current = current.cause
            causes++
        }
    }
}
