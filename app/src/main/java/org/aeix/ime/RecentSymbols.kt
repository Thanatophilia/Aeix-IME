package org.aeix.ime

/** Newest first, with a single page of distinct recent picker outputs. */
internal object RecentSymbols {
    const val LIMIT = 28

    fun normalize(symbols: List<String>): List<String> = symbols
        .filter { it.codePointCount(0, it.length) == 1 }
        .distinct()
        .take(LIMIT)

    fun afterUsing(symbols: List<String>, text: String): List<String> =
        if (text.codePointCount(0, text.length) != 1) normalize(symbols)
        else normalize(listOf(text) + symbols)
}
