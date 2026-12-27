package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlowLayoutTest {

    private fun spec(id: String, edge: Int = 1, pos: Float = 0.5f, len: Float = 0.2f, reversed: Boolean = false) =
        GlowSegSpec(id, edge, reversed, pos, len)

    @Test
    fun singleGlowLandsOnItsEdge() {
        val out = layoutSegments(listOf(spec("a", edge = 1, pos = 0.5f, len = 0.2f)), 1000f, 1000f, 6f, 12f)
        assertEquals(Seg(1, 400f, 200f), out["a"])
        // top edge uses width as its primary axis
        val top = layoutSegments(listOf(spec("t", edge = 2, pos = 0.1f, len = 0.2f)), 1000f, 2000f, 6f, 12f)
        assertEquals(Seg(2, 80f, 200f), top["t"])
    }

    @Test
    fun reversedPositionMirrorsAlongTheEdge() {
        val out = layoutSegments(listOf(spec("a", pos = 0.2f, len = 0.2f, reversed = true)), 1000f, 1000f, 6f, 12f)
        assertEquals(Seg(1, 640f, 200f), out["a"])
    }

    @Test
    fun overlappingGlowsSplitTheirSharedRange() {
        val out = layoutSegments(
            listOf(spec("a", pos = 0.2f, len = 0.3f), spec("b", pos = 0.2f, len = 0.3f)),
            1000f, 1000f, gap = 6f, minLen = 12f
        )
        val a = out.getValue("a")
        val b = out.getValue("b")
        assertEquals(147f, a.len, 0.001f)
        assertEquals(147f, b.len, 0.001f)
        assertEquals(a.start + a.len + 6f, b.start, 0.001f)
        assertEquals(140f, a.start, 0.001f)
        assertEquals(440f, b.start + b.len, 0.001f)
    }

    @Test
    fun tinyOverlapNeverProducesZeroLength() {
        val out = layoutSegments(
            listOf(spec("a", pos = 0.2f, len = 0.1f), spec("b", pos = 0.25f, len = 0.1f)),
            1000f, 1000f, gap = 10f, minLen = 40f
        )
        val a = out.getValue("a")
        val b = out.getValue("b")
        assertTrue(a.len >= 40f)
        assertTrue(b.len >= 40f)
        assertTrue(a.start >= 0f)
        assertTrue(b.start + b.len <= 1000.001f)
    }

    @Test
    fun differentEdgesAreIndependentAndClampedOnScreen() {
        val out = layoutSegments(
            listOf(
                spec("l", edge = 0, pos = 1f, len = 0.2f),
                spec("r", edge = 1, pos = 1f, len = 0.2f)
            ),
            1000f, 1000f, 6f, 12f
        )
        assertEquals(800f, out.getValue("l").start, 0.001f)
        assertEquals(1000f, out.getValue("l").start + out.getValue("l").len, 0.001f)
        assertEquals(800f, out.getValue("r").start, 0.001f)
    }

    @Test
    fun panelSitsBesideItsGlowAndStaysOnScreen() {
        val leftTop = panelPlacement(0, anchor = 10f, panelW = 300, panelH = 400, w = 1000f, h = 2000f,
            margin = 10, top = 36, bottom = 20)
        assertEquals(PanelPlacement(10, 36), leftTop)

        val rightCentred = panelPlacement(1, anchor = 1000f, panelW = 300, panelH = 400, w = 1000f, h = 2000f,
            margin = 10, top = 36, bottom = 20)
        assertEquals(PanelPlacement(690, 800), rightCentred)

        val rightBottom = panelPlacement(1, anchor = 1990f, panelW = 300, panelH = 400, w = 1000f, h = 2000f,
            margin = 10, top = 36, bottom = 20)
        assertEquals(1580, rightBottom.y)

        val topCentred = panelPlacement(2, anchor = 500f, panelW = 300, panelH = 400, w = 1000f, h = 2000f,
            margin = 10, top = 36, bottom = 20)
        assertEquals(PanelPlacement(350, 36), topCentred)

        val bottom = panelPlacement(3, anchor = 10f, panelW = 300, panelH = 400, w = 1000f, h = 2000f,
            margin = 10, top = 36, bottom = 20)
        assertEquals(PanelPlacement(10, 1580), bottom)
    }

    @Test
    fun panelLeavesTopMarginOnShortScreens() {
        val p = panelPlacement(0, anchor = 100f, panelW = 300, panelH = 900, w = 1000f, h = 500f,
            margin = 10, top = 36, bottom = 20)
        assertEquals(36, p.y)
        val bottom = panelPlacement(3, anchor = 100f, panelW = 300, panelH = 900, w = 1000f, h = 500f,
            margin = 10, top = 36, bottom = 20)
        assertEquals(36, bottom.y)
    }

    @Test
    fun touchAreaFollowsTheBloomWithSensibleBounds() {
        assertEquals(37.6f, glowTouchWidthDp(5f, 22f, wide = false), 0.05f)
        assertEquals(52.0f, glowTouchWidthDp(5f, 22f, wide = true), 0.05f)
        assertEquals(28f, glowTouchWidthDp(2f, 0f, wide = false), 0.001f)
        assertEquals(44f, glowTouchWidthDp(2f, 0f, wide = true), 0.001f)
        assertEquals(40f, glowTouchWidthDp(16f, 40f, wide = false), 0.001f)
        assertEquals(56f, glowTouchWidthDp(16f, 40f, wide = true), 0.001f)
    }
}
