package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class PredictionContextTest {
    @Test fun keepsOnlyLastTwoAdjacentHanCharacters() {
        assertEquals("你好", PredictionContext.append("", "你好"))
        assertEquals("你好", PredictionContext.append("我们", "你好"))
        assertEquals("好呀", PredictionContext.append("你好", "呀"))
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
        assertEquals("𠀀我", PredictionContext.append("", "你𠀀我"))
        assertEquals("好𠀀", PredictionContext.append("你", "好𠀀"))
    }

    @Test fun malformedSurrogatesClearContext() {
        assertEquals("", PredictionContext.append("你好", "\ud800"))
        assertEquals("", PredictionContext.append("", "\udc00"))
    }
}
