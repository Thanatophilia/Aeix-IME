package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceDragTest {
    private val drag = SpaceDrag(14f)

    @Test fun smallMovementsPreserveTheTap() {
        assertEquals(0, drag.move(-13f, 2f))
        assertEquals(0, drag.move(13f, 0f))
        assertFalse(drag.consumed)
    }

    @Test fun sparseMovesKeepWholeStepsAndIgnoreJitter() {
        assertEquals(3, drag.move(50f, 1f))
        assertTrue(drag.consumed)
        assertEquals(0, drag.move(41f, 0f))
        assertEquals(1, drag.move(56f, 0f))
        assertEquals(0, drag.move(56f, 0f))
    }

    @Test fun draggingBackToTheOriginNeverRetypesSpace() {
        assertEquals(-2, drag.move(-28f, 3f))
        assertEquals(1, drag.move(-14f, 0f))
        assertEquals(1, drag.move(0f, 0f))
        assertTrue(drag.consumed)
    }

    @Test fun verticalDepartureCancelsEvenIfTheFingerReturns() {
        assertEquals(0, drag.move(14f, -16f))
        assertTrue(drag.consumed)
        assertEquals(0, drag.move(48f, 0f))
    }

    @Test fun leavingAnActiveDragStopsFurtherMovement() {
        assertEquals(1, drag.move(15f, 0f))
        assertEquals(0, drag.move(38f, 32f))
        assertEquals(0, drag.move(-15f, 0f))
        assertTrue(drag.consumed)
    }
}
