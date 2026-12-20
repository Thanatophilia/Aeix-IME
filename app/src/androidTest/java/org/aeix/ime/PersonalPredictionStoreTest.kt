package org.aeix.ime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalPredictionStoreTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun setUp() {
        PersonalPredictionStore.clear(target)
        PredictionPrefs.setPersonalEnabled(target, true)
    }

    @After fun tearDown() {
        PersonalPredictionStore.clear(target)
        PredictionPrefs.setPersonalEnabled(target, false)
    }

    @Test fun recordsRanksByFrequencyPersistsAndClears() {
        PersonalPredictionStore.record(target, "", "今天")
        PersonalPredictionStore.record(target, "今天", "天气")
        PersonalPredictionStore.record(target, "今天", "天气")
        PersonalPredictionStore.record(target, "今天", "很好")
        PersonalPredictionStore.record(target, "今天天气", "不错")
        assertEquals(listOf("天气", "很好"), PersonalPredictionStore.candidates(target, "今天", 5))
        assertEquals(listOf("不错"), PersonalPredictionStore.candidates(target, "今天天气", 5))
        assertEquals(listOf("不错"), PersonalPredictionStore.candidates(target, "我们今天天气", 5))

        val stats = PersonalPredictionStore.stats(target)
        assertTrue(stats.contexts >= 3)
        assertTrue(stats.tokens >= 3)
        assertTrue(stats.entries >= 4)

        PersonalPredictionStore.flush(target)
        PersonalPredictionStore.reloadForTest(target)
        assertEquals(listOf("天气", "很好"), PersonalPredictionStore.candidates(target, "今天", 5))
        assertEquals(listOf("不错"), PersonalPredictionStore.candidates(target, "今天天气", 5))

        PersonalPredictionStore.clear(target)
        assertTrue(PersonalPredictionStore.candidates(target, "今天", 5).isEmpty())
        assertEquals(0, PersonalPredictionStore.stats(target).entries)
    }

    @Test fun ignoresNonHanAndLongRunsAndResetsContextAtPunctuation() {
        PersonalPredictionStore.record(target, "今天", "，")
        PersonalPredictionStore.record(target, "今天", "abcdef")
        PersonalPredictionStore.record(target, "今天", "今天天气很好啊")
        assertTrue(PersonalPredictionStore.candidates(target, "今天", 5).isEmpty())

        PersonalPredictionStore.record(target, "今天", "去")
        assertEquals(listOf("去"), PersonalPredictionStore.candidates(target, "今天", 5))

        PersonalPredictionStore.record(target, "今天", "去，好")
        assertEquals(listOf("去"), PersonalPredictionStore.candidates(target, "今天", 5))
        assertTrue(PersonalPredictionStore.candidates(target, "去，", 5).isEmpty())
    }

    @Test fun personalEnabledPreferencePersists() {
        assertTrue(PredictionPrefs.isPersonalEnabled(target))
        PredictionPrefs.setPersonalEnabled(target, false)
        assertFalse(PredictionPrefs.isPersonalEnabled(target))
        PredictionPrefs.setPersonalEnabled(target, true)
        assertTrue(PredictionPrefs.isPersonalEnabled(target))
    }
}
