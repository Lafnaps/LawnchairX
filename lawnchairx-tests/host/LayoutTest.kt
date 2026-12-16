package app.lawnchair.x

import org.junit.Assert.*
import org.junit.Test

class LayoutTest {
    @Test fun halfStepDoesNotOverlapAtBoundary() {
        val box = HalfGrid(0, 0, 2, 2)
        assertTrue(box.intersects(box.move(1, 0)))
        assertFalse(box.intersects(box.move(2, 0)))
        assertFalse(box.intersects(box.move(0, 2)))
    }

    @Test fun gridChecksAllEdges() {
        val widget = HalfGrid(0, 0, 4, 4)
        assertTrue(widget.fits(2, 2))
        for (dir in listOf(-1, 1)) {
            assertFalse(widget.move(dir, 0).fits(2, 2))
            assertFalse(widget.move(0, dir).fits(2, 2))
        }
        assertFalse(widget.copy(w = 0).fits(2, 2))
    }

    @Test fun preservesSubgridOffsets() {
        assertEquals(4, Transfer.offset(1.0, 2.0))
        assertEquals(5, Transfer.offset(1.5, 2.0))
        assertEquals(7, Transfer.offset(1.0, 2.5))
        assertEquals(8, Transfer.offset(1.5, 2.5))
    }

    @Test fun dockPagesHaveDistinctRanks() {
        for (columns in 3..10) {
            val ranks = (0..4).flatMap { page -> (0 until columns).map { Transfer.dockRank(page, it, columns) } }
            assertEquals((0 until columns * 5).toList(), ranks)
        }
    }

    @Test fun flattenedAndInvalidDock() {
        assertEquals(9, Transfer.dockRank(0, 9, 5))
        assertNull(Transfer.dockRank(0, 25, 5))
        assertNull(Transfer.dockRank(-1, 0, 5))
        assertNull(Transfer.dockRank(1, 6, 5))
    }

    @Test fun doNotGuessActions() {
        assertNull(Transfer.token("screen_off_custom"))
        assertNull(Transfer.token("rotate_ccw"))
        assertEquals("APP_DRAWER", Transfer.token("#Intent;component=com.teslacoilsw.launcher/APP_DRAWER;end"))
        assertEquals("EXPAND_STATUS_SETTINGS_BAR", Transfer.token("EXPAND_STATUS_SETTINGS_BAR"))
    }

    @Test fun pinchBothDirections() {
        assertEquals(Motion.Action.IN, Motion.classify(200f, -65f, 4f, 10f, 32f))
        assertEquals(Motion.Action.OUT, Motion.classify(200f, 65f, -4f, 10f, 32f))
    }

    @Test fun preserveTwoFingerSwipe() {
        assertEquals(Motion.Action.UP, Motion.classify(120f, 12f, 2f, -80f, 32f))
        assertEquals(Motion.Action.DOWN, Motion.classify(120f, 4f, 2f, 60f, 32f))
    }

    @Test fun rejectJitterAndHorizontalSwipe() {
        assertNull(Motion.classify(200f, -12f, 5f, 4f, 32f))
        assertNull(Motion.classify(200f, 3f, 80f, 4f, 32f))
    }
}
