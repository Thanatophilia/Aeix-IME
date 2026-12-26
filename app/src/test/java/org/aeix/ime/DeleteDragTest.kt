package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class DeleteDragTest {
    @Test fun tapsAndJitterDoNotStartSelection() {
        val drag = DeleteDrag(14f)
        assertNull(drag.move(-13f, 1f))
        assertNull(drag.move(3f, 0f))
        assertFalse(drag.consumed)
    }

    @Test fun leftDragTracksTotalCharactersAndReturningCancelsDeletion() {
        val drag = DeleteDrag(14f)
        assertEquals(3, drag.move(-45f, 1f))
        assertEquals(1, drag.move(-15f, 0f))
        assertEquals(0, drag.move(0f, 0f))
        assertTrue(drag.consumed)
        assertEquals(0, drag.count)
    }

    @Test fun verticalOrRightDepartureCannotBecomeALaterDelete() {
        for (offset in listOf(0f to 30f, 15f to 0f)) {
            val drag = DeleteDrag(14f)
            assertEquals(0, drag.move(offset.first, offset.second))
            assertNull(drag.move(-60f, 0f))
            assertTrue(drag.consumed)
            assertEquals(0, drag.count)
        }
    }
}
