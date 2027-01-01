package app.glint

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class LookTest {
    private val b = Bend(100f, 1080f, 2400f)
    private fun at(edge: Int, s: Float) = FloatArray(4).also { b.place(edge, s, it) }

    @Test
    fun straightInTheMiddleOfAnEdge() {
        assertEquals(listOf(0f, 1000f, 1f, 0f), at(0, 1000f).toList())
        assertEquals(listOf(1080f, 1000f, -1f, 0f), at(1, 1000f).toList())
        assertEquals(listOf(500f, 0f, 0f, 1f), at(2, 500f).toList())
        assertEquals(listOf(500f, 2400f, 0f, -1f), at(3, 500f).toList())
        assertFalse(b.touches(0, 100f, 2200f))
        assertTrue(b.touches(0, 50f, 200f))
        assertTrue(b.touches(0, 2200f, 150f))
    }

    @Test
    fun cornersFollowTheRoundedOutline() {
        // the centre of each edge's corner circles: (100, 100), (100, 2300), …
        for (edge in 0..3) {
            val l = b.primary(edge)
            for (s in listOf(0f, 20f, 60f, 99f, l - 99f, l - 60f, l - 1f, l)) {
                val p = at(edge, s)
                val cx = if (p[0] < 540f) 100f else 980f
                val cy = if (p[1] < 1200f) 100f else 2300f
                assertEquals("edge $edge at $s", 100f, hypot(p[0] - cx, p[1] - cy), 0.05f)
                // inward means towards that centre
                assertEquals(1f, hypot(p[2], p[3]), 0.001f)
                assertEquals(cx, p[0] + p[2] * 100f, 0.05f)
                assertEquals(cy, p[1] + p[3] * 100f, 0.05f)
            }
        }
        // the end of the left edge is the start of the top one
        assertEquals(100f, at(0, 0f)[0], 0.01f); assertEquals(0f, at(0, 0f)[1], 0.01f)
        assertEquals(0f, at(2, 0f)[0], 0.01f); assertEquals(100f, at(2, 0f)[1], 0.01f)
    }

    @Test
    fun lightNeverFoldsOverItselfInACorner() {
        var last = b.reach(0, 0f, 300f)
        assertTrue(last < 100f)
        for (i in 1..1200) {
            val now = b.reach(0, i.toFloat(), 300f)
            assertTrue("jump at $i", abs(now - last) <= 1.01f)
            last = now
        }
        assertEquals(300f, last, 0f)
        assertEquals(40f, b.reach(0, 0f, 40f), 0f)
    }

    @Test
    fun samplesAreInOrderAndDenseInCorners() {
        val out = FloatArray(Bend.MAX_SAMPLES)
        val n = b.samples(0, 0f, 2400f, out)
        assertTrue(n in Bend.EVEN..Bend.MAX_SAMPLES)
        assertEquals(0f, out[0], 0f); assertEquals(1f, out[n - 1], 0f)
        for (i in 1 until n) assertTrue(out[i] > out[i - 1])
        assertTrue((0 until n).count { out[it] * 2400f <= 100f } >= Bend.IN_CORNER)
        // a glow that never meets a corner needs no extra
        assertEquals(Bend.EVEN, b.samples(0, 500f, 300f, out))
    }

    @Test
    fun theMeshStaysOnScreenAndUsesEveryPoint() {
        val pos = FloatArray(Bend.MAX_SAMPLES)
        for (edge in 0..3) {
            val l = b.primary(edge)
            val n = b.samples(edge, 0f, l, pos)
            val levels = floatArrayOf(0f, 0.12f, 0.35f, 0.65f, 1f)
            val verts = FloatArray(n * 5 * 2); val cols = IntArray(n * 5); val index = ShortArray((n - 1) * 4 * 6)
            val k = b.mesh(edge, 0f, l, 180f, n, pos, IntArray(n) { 0xFF3DEB9A.toInt() }, levels, floatArrayOf(1f, .6f, .2f, .1f, 0f), verts, cols, index)
            assertEquals(index.size, k)
            assertEquals((0 until n * 5).toSet(), index.map { it.toInt() }.toSet())
            for (i in 0 until n * 5) {
                assertTrue(verts[i * 2] in -0.1f..1080.1f); assertTrue(verts[i * 2 + 1] in -0.1f..2400.1f)
            }
            assertEquals(0xFF3DEB9A.toInt(), cols[0]); assertEquals(0x003DEB9A, cols[4])
        }
    }

    @Test
    fun barsFillFromTheirStart() {
        assertTrue(Anims.filled(0.2f, 0.5f) > 0.99f)
        assertEquals(0.2f, Anims.filled(0.8f, 0.5f), 0.001f)
        assertEquals(0.2f, Anims.filled(0.1f, 0f), 0.001f)
        assertTrue(Anims.filled(0.97f, 1f) > 0.99f)
        // the battery level grows both ways from the middle: at 60% the middle 60% is lit
        fun lit(f: Float) = Anims.filled(Anims.fromMiddle(f), 0.6f, 0.2f) > 0.6f
        assertTrue(lit(0.5f)); assertTrue(lit(0.22f)); assertTrue(lit(0.78f))
        assertFalse(lit(0.18f)); assertFalse(lit(0.82f))
    }

    @Test
    fun roomLightMovesTheStrength() {
        assertEquals(0.5f, Ambient.levelFor(0f), 0f)
        assertEquals(1f, Ambient.levelFor(300f), 0.001f)
        assertEquals(1.5f, Ambient.levelFor(50_000f), 0f)
        var last = 0f
        for (lux in listOf(0f, 1f, 5f, 20f, 80f, 200f, 1000f, 3000f, 9000f, 30000f)) {
            val now = Ambient.levelFor(lux); assertTrue(now >= last); last = now
        }
    }

    @Test
    fun animationTimeKeepsSmallStepsAfterDays() {
        val tenDays = 864_000_000L
        assertTrue(Anims.clock(tenDays + 30) - Anims.clock(tenDays) in 0.029f..0.031f)
    }

    @Test
    fun colourCodesAreRead() {
        assertEquals(0xFFFF8800.toInt(), ColourPicker.parse("#FF8800"))
        assertEquals(0xFFFF8800.toInt(), ColourPicker.parse(" f80 "))
        assertNull(ColourPicker.parse("#FF88"))
        assertNull(ColourPicker.parse("orange"))
        assertEquals("#FF8800", ColourPicker.hex(0xFFFF8800.toInt()))
    }

    @Test
    fun aPickedColourIsNeverSwappedForASwatch() {
        // this one is on the list of first-palette colours that used to be moved to a new swatch
        val old = 0xFF5B8DEF.toInt()
        val g = Glow("a", "A", mutableListOf("a"), color = old)
        assertEquals(old, Glow.fromJson(JSONObject(g.toJson().toString())).color)
        assertEquals(GlowPalette.upgrade(old), Glow.fromJson(JSONObject("""{"id":"a","pkgs":["a"],"color":$old}""")).color)
    }

    @Test
    fun tuningAndHoursSurviveSaving() {
        val g = Glow("a", "A", mutableListOf("a"), tuning = mutableMapOf("Comet" to Tune(150, 60), "Wave" to Tune.NORMAL),
            schedule = Schedule(true, 0b1100000, 1320, 360))
        val back = Glow.fromJson(JSONObject(g.toJson().toString()))
        assertEquals(mapOf("Comet" to Tune(150, 60)), back.tuning)
        assertEquals(g.schedule, back.schedule)
        assertEquals(Schedule(), Glow.fromJson(JSONObject("""{"id":"a","pkgs":["a"]}""")).schedule)
    }
}
