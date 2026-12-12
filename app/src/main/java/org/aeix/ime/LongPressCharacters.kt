package org.aeix.ime

import java.util.Locale

/** Default alternates follow the current language; saved per-key menus take precedence. */
internal object LongPressCharacters {
    const val MAX_OPTIONS = 10
    const val MAX_OPTION_LENGTH = 16

    private val pinyin = mapOf(
        "a" to "āáǎà", "e" to "ēéěè", "i" to "īíǐì", "o" to "ōóǒò",
        "u" to "ūúǔùü", "v" to "üǖǘǚǜ"
    )
    private val english = mapOf(
        "a" to "àáâãäåæ", "e" to "èéêë", "i" to "ìíîï", "o" to "òóôõöø",
        "u" to "ùúûü", "y" to "ÿ", "c" to "ç", "n" to "ñ", "s" to "ß"
    )

    fun defaults(label: String, hint: String?, chinese: Boolean): List<String> {
        val symbol = hint?.takeIf(String::isNotEmpty)
        val letter = label.singleOrNull()?.lowercaseChar()?.takeIf { it in 'a'..'z' }
        if (letter == null && symbol == null) return emptyList()
        val primary = label.takeIf { it.isNotEmpty() && it.length <= MAX_OPTION_LENGTH }
        val extras = if (letter == null) "" else
            (if (chinese) pinyin else english)[letter.toString()].orEmpty()
        val capital = primary?.uppercase(Locale.ROOT)?.takeIf { it.length <= MAX_OPTION_LENGTH }
        return (listOfNotNull(symbol, primary, capital) + extras.map(Char::toString))
            .distinct()
    }
}
