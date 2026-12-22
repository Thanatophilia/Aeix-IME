package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class PredictionRankingTest {
    @Test fun personalCandidatesRankFirstAndBaseCandidatesFillRemainingSlots() {
        val merged = mergePredictionCandidates(
            personal = listOf("觉得", "们"),
            base = listOf("们", "的", "天气", "不错", "然后", "但是")
        )
        assertEquals(listOf("觉得", "们", "的", "天气", "不错", "然后", "但是"), merged)
    }

    @Test fun personalCandidatesAreDeduplicatedAndLimited() {
        assertEquals(
            listOf("很好", "不错", "的"),
            mergePredictionCandidates(listOf("很好", "很好", "不错"), listOf("不错", "的", "是"), limit = 3)
        )
        assertEquals(
            listOf("一", "二", "三", "四", "五", "六"),
            mergePredictionCandidates(listOf("一", "二", "三", "四", "五", "六"), emptyList())
        )
        assertEquals(emptyList<String>(), mergePredictionCandidates(listOf("一"), listOf("二"), limit = 0))
        assertEquals(listOf("的", "是"), mergePredictionCandidates(emptyList(), listOf("的", "", "是")))
    }
}
