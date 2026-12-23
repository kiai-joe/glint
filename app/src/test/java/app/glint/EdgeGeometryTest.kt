package app.glint

import org.junit.Assert.assertEquals
import org.junit.Test

class EdgeGeometryTest {

    @Test
    fun noFollowRotationStaysSameEdge() {
        assertEquals(0 to false, screenEdgeForRotation(0, 0, false))
        assertEquals(1 to false, screenEdgeForRotation(1, 1, false))
        assertEquals(2 to false, screenEdgeForRotation(2, 2, false))
        assertEquals(3 to false, screenEdgeForRotation(3, 3, false))
    }

    @Test
    fun rotation90Degrees() {
        // 90° clockwise: left→bottom, right→top, right→bottom, bottom→right
        assertEquals(3 to false, screenEdgeForRotation(0, 1, true))   // left → bottom
        assertEquals(0 to true, screenEdgeForRotation(2, 1, true))    // right → top (reversed)
        assertEquals(2 to false, screenEdgeForRotation(1, 1, true))   // right → bottom
        assertEquals(1 to true, screenEdgeForRotation(3, 1, true))    // bottom → right (reversed)
    }

    @Test
    fun rotation180Degrees() {
        // 180°: left→right, right→left, top→bottom, bottom→top (all reversed)
        assertEquals(1 to true, screenEdgeForRotation(0, 2, true))   // left → right (reversed)
        assertEquals(0 to true, screenEdgeForRotation(1, 2, true))   // right → left (reversed)
        assertEquals(3 to true, screenEdgeForRotation(2, 2, true))   // top → bottom (reversed)
        assertEquals(2 to true, screenEdgeForRotation(3, 2, true))   // bottom → top (reversed)
    }

    @Test
    fun rotation270Degrees() {
        // 270° clockwise: left→top, right→right, bottom→left, bottom→left
        assertEquals(2 to true, screenEdgeForRotation(0, 3, true))   // left → top (reversed)
        assertEquals(1 to false, screenEdgeForRotation(2, 3, true))  // right → right
        assertEquals(3 to true, screenEdgeForRotation(1, 3, true))   // bottom → left (reversed)
        assertEquals(0 to false, screenEdgeForRotation(3, 3, true))  // bottom → left
    }

    @Test
    fun rotation0DegreesIdentity() {
        assertEquals(0 to false, screenEdgeForRotation(0, 0, true))
        assertEquals(1 to false, screenEdgeForRotation(1, 0, true))
        assertEquals(2 to false, screenEdgeForRotation(2, 0, true))
        assertEquals(3 to false, screenEdgeForRotation(3, 0, true))
    }

    @Test
    fun allEdgesAllRotations() {
        // Verify all 4 edges × 4 rotations produce valid (0..3, Boolean) results
        for (edge in 0..3) {
            for (rotation in 0..3) {
                val (screenEdge, reversed) = screenEdgeForRotation(edge, rotation, true)
                assert(screenEdge in 0..3) { "edge $edge rotation $rotation gave screenEdge $screenEdge" }
                assert(reversed in listOf(true, false)) { "reversed must be boolean" }
            }
        }
    }
}
