package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlowGestureTest {
    // thresholds in pixels: tap slop 18, swipe start 28, swipe open 56, double tap 320 ms
    private fun gesture() = GlowGesture(18f, 28f, 56f, 320L)

    @Test
    fun singleTapOpensInstantlyWhenDoubleTapIsOff() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.TAP_OPEN_INSTANT, g.up(1000L, doubleTap = false, tapToOpen = true))
        assertEquals(GlowGesture.Mode.IDLE, g.mode)
    }

    @Test
    fun singleTapWaitsWhenDoubleTapIsOn() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.TAP_OPEN_DELAYED, g.up(1000L, doubleTap = true, tapToOpen = true))
    }

    @Test
    fun tapIsIgnoredWhenTapToOpenIsOff() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.NONE, g.up(1000L, doubleTap = false, tapToOpen = false))
    }

    @Test
    fun doubleTapClearsWithinTheWindow() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.TAP_OPEN_DELAYED, g.up(1000L, doubleTap = true, tapToOpen = true))
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.DOUBLE_TAP_CLEAR, g.up(1200L, doubleTap = true, tapToOpen = true))
        // the next tap starts a fresh single-tap window
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.TAP_OPEN_DELAYED, g.up(1300L, doubleTap = true, tapToOpen = true))
    }

    @Test
    fun lateSecondTapIsASingleTap() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.TAP_OPEN_DELAYED, g.up(1000L, doubleTap = true, tapToOpen = true))
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.TAP_OPEN_DELAYED, g.up(1320L, doubleTap = true, tapToOpen = true))
    }

    @Test
    fun doubleTapClearsEvenWhenTapToOpenIsOff() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.NONE, g.up(1000L, doubleTap = true, tapToOpen = false))
        g.down(0f, 500f, 0, 0f)
        assertEquals(GlowGesture.Up.DOUBLE_TAP_CLEAR, g.up(1100L, doubleTap = true, tapToOpen = false))
    }

    @Test
    fun sloppyTapWithinTheSlopStillOpens() {
        val g = gesture()
        g.down(20f, 500f, 0, 0f)
        assertFalse(g.move(30f, 507f))
        assertEquals(GlowGesture.Mode.TAP, g.mode)
        assertEquals(GlowGesture.Up.TAP_OPEN_INSTANT, g.up(1000L, doubleTap = false, tapToOpen = true))
    }

    @Test
    fun movementBeyondTheSlopCancelsTheTap() {
        val g = gesture()
        g.down(20f, 500f, 0, 0f)
        g.move(40f, 510f) // mostly along the edge, not inward enough to be a swipe
        assertEquals(GlowGesture.Mode.OTHER, g.mode)
        assertEquals(GlowGesture.Up.NONE, g.up(1000L, doubleTap = false, tapToOpen = true))
    }

    @Test
    fun inwardSwipeOpensOnceAndThenIgnoresTheLift() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        assertFalse(g.move(35f, 502f))
        assertEquals(GlowGesture.Mode.SWIPE, g.mode)
        assertTrue(g.move(57f, 503f))
        assertEquals(GlowGesture.Mode.OPENED, g.mode)
        assertFalse(g.move(80f, 504f))
        assertEquals(GlowGesture.Up.NONE, g.up(1000L, doubleTap = true, tapToOpen = true))
    }

    @Test
    fun diagonalMovementDoesNotCountAsAnInwardSwipe() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        assertFalse(g.move(30f, 560f)) // inward 30, along 60: not dominant
        assertEquals(GlowGesture.Mode.OTHER, g.mode)
    }

    @Test
    fun holdThenDragReportsAlongAndEndsWithDragEnd() {
        val g = gesture()
        g.down(20f, 500f, 0, 100f)
        assertTrue(g.hold())
        assertEquals(GlowGesture.Mode.HOLD, g.mode)
        assertFalse(g.move(24f, 540f))
        assertEquals(40f, g.along, 0.001f)
        assertEquals(GlowGesture.Up.DRAG_END, g.up(1000L, doubleTap = true, tapToOpen = true))
        assertEquals(GlowGesture.Mode.IDLE, g.mode)
    }

    @Test
    fun holdOnlyStartsFromAStillTap() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        g.move(0f, 540f)
        assertFalse(g.hold())
        assertEquals(GlowGesture.Mode.OTHER, g.mode)
    }

    @Test
    fun cancelAbortsWithoutASideEffect() {
        val g = gesture()
        g.down(0f, 500f, 0, 0f)
        g.cancel()
        assertEquals(GlowGesture.Mode.IDLE, g.mode)
        assertFalse(g.hold())
    }

    @Test
    fun topAndBottomEdgesUseVerticalCoordinates() {
        val top = gesture()
        top.down(500f, 0f, 2, 10f)
        assertFalse(top.move(502f, 35f))
        assertEquals(GlowGesture.Mode.SWIPE, top.mode)
        assertTrue(top.move(503f, 57f))

        val bottom = gesture()
        bottom.down(500f, 1000f, 3, 10f)
        assertFalse(bottom.move(501f, 970f)) // inward for the bottom edge is negative dy
        assertEquals(GlowGesture.Mode.SWIPE, bottom.mode)
        assertTrue(bottom.move(502f, 943f))
    }

    @Test
    fun rightEdgeInwardIsNegativeX() {
        val g = gesture()
        g.down(1000f, 500f, 1, 0f)
        assertFalse(g.move(970f, 501f))
        assertEquals(GlowGesture.Mode.SWIPE, g.mode)
        assertTrue(g.move(943f, 502f))
        assertEquals(GlowGesture.Mode.OPENED, g.mode)
    }

    @Test
    fun holdingStillAsksForTheMenuAndDraggingDoesNot() {
        val g = GlowGesture(10f, 20f, 40f, 300L)
        g.down(5f, 500f, 0, 400f)
        g.hold()
        g.move(8f, 504f) // a resting finger is never perfectly still
        assertEquals(GlowGesture.Up.HOLD_MENU, g.up(1000L, doubleTap = true, tapToOpen = true))
        g.down(5f, 500f, 0, 400f)
        g.hold()
        g.move(5f, 560f)
        g.move(5f, 502f) // dragged away and back again is still a drag
        assertEquals(GlowGesture.Up.DRAG_END, g.up(2000L, doubleTap = true, tapToOpen = true))
    }
}
