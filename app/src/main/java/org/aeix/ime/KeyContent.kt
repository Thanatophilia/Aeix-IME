package org.aeix.ime

import java.util.Locale

/** A key's stable layout ID stays unchanged when its displayed/output text changes. */
internal data class KeyContent(
    val text: String? = null,
    val hint: String? = null,
    val longPressOptions: List<String>? = null
)

/** Main labels and symbol hints are separate namespaces on the currently visible page. */
internal data class KeyConflicts(val text: Set<String> = emptySet(), val hint: Set<String> = emptySet()) {
    companion object {
        fun find(keys: List<KeySpec>): KeyConflicts {
            val textKeys = keys.filter { it.action == KeyAction.TEXT }
            fun duplicates(value: (KeySpec) -> String?): Set<String> = textKeys
                .mapNotNull { key -> value(key)?.takeIf(String::isNotEmpty)?.let { it to key.id } }
                .groupBy({ it.first }, { it.second })
                .values.filter { it.size > 1 }.flatten().toSet()
            return KeyConflicts(
                duplicates { it.label.lowercase(Locale.ROOT) },
                duplicates { it.symbolHint }
            )
        }
    }
}
