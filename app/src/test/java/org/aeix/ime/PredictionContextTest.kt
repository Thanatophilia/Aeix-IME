package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class PredictionContextTest {
    @Test fun keepsOnlyLastFourAdjacentHanCharacters() {
        assertEquals("你好", PredictionContext.append("", "你好"))
        assertEquals("我们你好", PredictionContext.append("我们", "你好"))
        assertEquals("们你好呀", PredictionContext.append("我们你好", "呀"))
        assertEquals("你好呀吗", PredictionContext.append("们你好呀", "吗"))
    }

    @Test fun punctuationLatinWhitespaceAndSymbolsClearContext() {
        assertEquals("", PredictionContext.append("你好", "，"))
        assertEquals("", PredictionContext.append("你好", " "))
        assertEquals("", PredictionContext.append("你好", "a"))
        assertEquals("好", PredictionContext.append("", "你abc好"))
        assertEquals("好", PredictionContext.append("", "你!好"))
    }

    @Test fun supplementaryHanCodePointsRemainWhole() {
        assertEquals("𠀀", PredictionContext.append("", "𠀀"))
        assertEquals("你𠀀我", PredictionContext.append("", "你𠀀我"))
        assertEquals("你好𠀀", PredictionContext.append("你", "好𠀀"))
        assertEquals("𠀀我好吗", PredictionContext.append("你𠀀我", "好吗"))
    }

    @Test fun malformedSurrogatesClearContext() {
        assertEquals("", PredictionContext.append("你好", "\ud800"))
        assertEquals("", PredictionContext.append("", "\udc00"))
    }
}
