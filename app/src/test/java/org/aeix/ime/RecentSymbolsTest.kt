package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentSymbolsTest {
    @Test fun recentlyUsedSymbolsMoveToFrontAndStayUnique() {
        assertEquals(listOf("?", "，", "😀"),
            RecentSymbols.afterUsing(listOf("，", "😀", "?", "，"), "?"))
    }

    @Test fun historyKeepsOnlySingleCodePointsAndAtMostOnePage() {
        val manySymbols = (0..RecentSymbols.LIMIT).map { String(Character.toChars(0x1F600 + it)) }
        val normalized = RecentSymbols.normalize(manySymbols + listOf("👨‍👩‍👧", "ab", ""))
        assertEquals(RecentSymbols.LIMIT, normalized.size)
        assertEquals(manySymbols.take(RecentSymbols.LIMIT), normalized)
        assertEquals(normalized, RecentSymbols.afterUsing(normalized, "👨‍👩‍👧"))
    }
}
