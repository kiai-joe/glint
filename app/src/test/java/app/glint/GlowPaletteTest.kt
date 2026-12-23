package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlowPaletteTest {

    @Test
    fun exactSwatchesMapToThemselves() {
        for (s in GlowPalette.swatches) assertEquals(s, GlowPalette.closestSwatch(s))
    }

    @Test
    fun whatsappGreenLandsOnMint() {
        // WhatsApp's launcher green (hue ~142°): the mint swatch is its nearest neighbour
        assertEquals(0xFF3DEB9A.toInt(), GlowPalette.closestSwatch(0xFF25D366.toInt()))
    }

    @Test
    fun crimsonStaysCrimson() {
        assertEquals(0xFFFF3B5C.toInt(), GlowPalette.closestSwatch(0xFFE8234A.toInt()))
    }

    @Test
    fun hueWrapsAroundRed() {
        // 355° and 5° are both red: both should land on the crimson or coral end of the palette
        val near = setOf(GlowPalette.swatches[0], GlowPalette.swatches[2])
        assertTrue(GlowPalette.closestSwatch(0xFFFF0505.toInt()) in near)
        assertTrue(GlowPalette.closestSwatch(0xFF990000.toInt()) in near)
    }

    @Test
    fun hsvIsSane() {
        val (h, s, v) = GlowPalette.hsv(0xFFFF0000.toInt())
        assertEquals(0f, h, 0.5f)
        assertEquals(1f, s, 0.001f)
        assertEquals(1f, v, 0.001f)
    }
}
