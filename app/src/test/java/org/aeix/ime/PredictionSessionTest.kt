package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictionSessionTest {
    @Test fun resultsFromPreviousEditorCannotReplaceIdenticalNewContext() {
        val session = PredictionSession()
        session.append("今天")
        val oldRequest = session.request()!!
        session.reset()
        session.append("今天")
        val newRequest = session.request()!!
        assertFalse(session.complete(oldRequest, listOf("旧结果")))
        assertTrue(session.complete(newRequest, listOf("天气")))
        assertEquals(listOf("天气"), session.candidates)
    }

    @Test fun modelOrPreferenceChangeInvalidatesOutstandingRequest() {
        val session = PredictionSession()
        session.append("我")
        val oldRequest = session.request()!!
        session.invalidate()
        val newRequest = session.request()!!
        assertTrue(session.complete(newRequest, listOf("们")))
        assertFalse(session.complete(oldRequest, listOf("的")))
        assertEquals(listOf("们"), session.candidates)
    }

    @Test fun typingAndPunctuationDiscardOldPredictions() {
        val session = PredictionSession()
        session.append("我")
        val request = session.request()!!
        session.append("们")
        assertFalse(session.complete(request, listOf("的")))
        assertTrue(session.candidates.isEmpty())
        session.append("，")
        assertEquals("", session.context)
        assertNull(session.request())
    }

    @Test fun requestsAreDeduplicatedAndEmptyResultsAreCached() {
        val session = PredictionSession()
        session.append("今天")
        val request = session.request()!!
        assertNull(session.request())
        assertTrue(session.complete(request, emptyList()))
        assertNull(session.request())
        assertEquals("今天", session.resultFor)
    }

    @Test fun closeRejectsLateResultsAndFurtherRequests() {
        val session = PredictionSession()
        session.append("今天")
        val request = session.request()!!
        session.close()
        assertFalse(session.complete(request, listOf("天气")))
        assertNull(session.request())
        assertTrue(session.candidates.isEmpty())
    }
}
