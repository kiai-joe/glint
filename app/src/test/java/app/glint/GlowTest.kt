package app.glint

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class GlowTest {
    @Test
    fun clampsAndRepairsStoredValues() {
        val g = Glow.fromJson(
            JSONObject(
                """{"id":"","label":"","pkgs":["","com.a"],"edge":9,"position":9.0,"length":-2,"thickness":0,"bloom":99,"animation":"Nope"}"""
            )
        )
        assertEquals("com.a", g.id)
        assertEquals("com.a", g.label)
        assertEquals(listOf("com.a"), g.pkgs)
        assertEquals(3, g.edge)
        assertEquals(1f, g.position, 0f)
        assertEquals(0.05f, g.length, 0f)
        assertEquals(2, g.thickness)
        assertEquals(40, g.bloom)
        assertEquals("Breathe", g.animation)
    }

    @Test
    fun readsLegacySinglePackage() {
        val g = Glow.fromJson(JSONObject("""{"pkg":"com.old","label":"Old","edge":0}"""))
        assertEquals("com.old", g.id)
        assertEquals(listOf("com.old"), g.pkgs)
        assertEquals(0.16f, g.position, 0f)
    }

    @Test
    fun readsPriorityFlag() {
        val g = Glow.fromJson(JSONObject("""{"id":"com.a","label":"A","pkgs":["com.a"],"priority":true}"""))
        assertEquals(true, g.priority)
    }
}
