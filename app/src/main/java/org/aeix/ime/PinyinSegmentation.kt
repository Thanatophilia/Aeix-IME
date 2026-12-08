package org.aeix.ime

/** One valid way to divide the active raw pinyin into syllables. */
internal data class PinyinSegmentation(
    val rawInput: String,
    val syllables: List<String>,
    val selected: Boolean
) {
    val label: String get() = syllables.joinToString(" · ")
    // A trailing delimiter forces Rime to keep the final syllable as chosen,
    // even when its automatic syllabifier would split an ambiguous prefix.
    val rimeInput: String get() = syllables.joinToString("'") + "'"
}

/** Enumerates only complete syllable paths from the same dictionary shipped with librime. */
internal object PinyinSegmentationChoices {
    /** Remove one visible pinyin character, consuming a trailing hidden boundary with it. */
    fun removeLastTypedLetter(rawInput: String): String {
        val lastLetter = rawInput.indexOfLast { it in 'a'..'z' || it in 'A'..'Z' }
        if (lastLetter < 0) return ""
        return rawInput.removeRange(lastLetter, lastLetter + 1).trimEnd('\'')
    }

    fun build(rawInput: String, preedit: String, validSyllables: Set<String>, limit: Int = 4): List<PinyinSegmentation> {
        val input = rawInput.lowercase().filter { it in 'a'..'z' || it == 'v' }
        if (input.isEmpty() || validSyllables.isEmpty() || limit <= 0) return emptyList()
        val paths = linkedSetOf<List<String>>()
        val path = mutableListOf<String>()
        fun visit(start: Int) {
            if (paths.size >= 32) return
            if (start == input.length) {
                paths += path.toList()
                return
            }
            for (end in input.length downTo start + 1) {
                val syllable = input.substring(start, end)
                if (syllable in validSyllables) {
                    path += syllable
                    visit(end)
                    path.removeAt(path.lastIndex)
                }
            }
        }
        visit(0)

        fun completePath(value: String): List<String>? = value.lowercase().replace('ü', 'v')
            .split(Regex("[\\s']+"))
            .filter(String::isNotEmpty)
            .takeIf { it.joinToString("") == input && it.all(validSyllables::contains) }
        val explicitlyDelimited = rawInput.takeIf { '\'' in it }?.let(::completePath)
        val selected = explicitlyDelimited ?: completePath(preedit)
        if (selected != null) paths.add(selected)
        if (paths.isEmpty()) return emptyList()
        val fewestSyllables = paths.minOf(List<String>::size)
        val relevant = paths.filter { it.size <= fewestSyllables + 1 }
        val ordered = buildList {
            selected?.let { add(it) }
            relevant.filterNot { it == selected }
                .sortedWith(compareBy<List<String>> { it.size }
                    .thenBy { parts -> parts.first().length }
                    .thenBy { parts -> parts.joinToString("'") })
                .forEach(::add)
        }
        return ordered.distinct().take(limit).map { parts ->
            PinyinSegmentation(input, parts, parts == selected)
        }
    }
}
