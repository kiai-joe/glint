package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissesTest {
    private fun miss(key: String, at: Long, why: Why, glow: String = "g-$key") = Misses.Entry(key, at, "pkg", glow, "Tony", why)

    @Test
    fun eachRuleSaysWhyItTurnedSomethingAway() {
        val f = Rules.Filter(starredOnly = true, skipOtp = true, muted = listOf("Promo", "sale"))
        fun why(text: String, starred: Set<String>? = setOf("amina")) = Rules.turnedAway(f, setOf("Tony"), listOf(text), starred)
        assertEquals(Why.WORD to "promo", why("Big PROMO today"))
        assertEquals(Why.CODE to "", why("Your verification code is 123456"))
        assertEquals(Why.NOT_STARRED to "", why("hello"))
        assertNull(why("hello", starred = setOf("tony")))
        // without access to contacts the starred rule steps aside
        assertNull(why("hello", starred = null))
        assertNull(Rules.turnedAway(Rules.Filter(), setOf("Tony"), listOf("promo"), null))
        assertFalse(Rules.allowed(f, setOf("Tony"), listOf("hello"), setOf("amina")))
    }

    @Test
    fun missesAreNewestFirstOncePerNotificationAndLimited() {
        for (e in Misses.all()) Misses.forget(e.glowId)
        Misses.add(miss("a", 1, Why.WORD)); Misses.add(miss("b", 5, Why.CODE)); Misses.add(miss("a", 9, Why.OFF))
        assertEquals(listOf("a" to Why.OFF, "b" to Why.CODE), Misses.all().map { it.key to it.why })
        for (i in 10L..90L) Misses.add(miss("k$i", i, Why.WORD))
        assertEquals(Misses.MAX, Misses.all().size)
        assertEquals("k90", Misses.all().first().key)
        for (e in Misses.all()) Misses.forget(e.glowId)
        assertTrue(Misses.all().isEmpty())
    }

    @Test
    fun aGlowThatLightsClearsOnlyWhatWasWaiting() {
        Misses.add(miss("later", 1, Why.HOURS, "w")); Misses.add(miss("never", 2, Why.WORD, "w")); Misses.add(miss("other", 3, Why.SNOOZED, "x"))
        Misses.lit("w")
        assertEquals(listOf("other", "never"), Misses.all().map { it.key })
        Misses.glowed("never")
        assertEquals(listOf("other"), Misses.all().map { it.key })
        Misses.forget("x")
        assertTrue(Why.PAUSED.waits && Why.QUIET_APP.waits && !Why.OFF.waits && !Why.MUTED_CHAT.waits)
    }

    @Test
    fun appsWithoutAGlowAreCountedForTheDay() {
        val day = 1_798_600_000_000L
        Misses.sent("com.a", day); Misses.sent("com.b", day); Misses.sent("com.b", day)
        assertEquals(listOf("com.b" to 2, "com.a" to 1), Misses.without(day))
        assertTrue(Misses.without(day + 2 * 86_400_000L).isEmpty())
        Misses.sent("com.c", day + 2 * 86_400_000L)
        assertEquals(listOf("com.c" to 1), Misses.without(day + 2 * 86_400_000L))
    }

    @Test
    fun mutesCoverOneChatInOneGlowUntilTheyEnd() {
        val all = listOf(ChatMutes.Mute("com.chat", "Design team", 100))
        assertEquals("Design team", ChatMutes.find(all, "com.chat", "design  TEAM", 50)?.name)
        assertNull(ChatMutes.find(all, "com.chat", "Tony", 50))
        assertNull(ChatMutes.find(all, "com.other", "Design team", 50))
        assertNull(ChatMutes.find(all, "com.chat", "Design team", 100))
    }

    @Test
    fun newGlowsSpreadOutInsteadOfPilingUp() {
        val taken = ArrayList<Pair<Int, Float>>()
        repeat(8) { taken.add(freeSpot(taken)) }
        assertEquals(8, taken.toSet().size)
        // the first four go down the right side, as they always have
        assertEquals(listOf(1 to 0.16f, 1 to 0.42f, 1 to 0.68f, 1 to 0.92f), taken.take(4))
        assertTrue(taken.drop(4).all { it.first == 0 })
        // a glow someone moved there counts, wherever exactly it is
        assertEquals(1 to 0.42f, freeSpot(listOf(1 to 0.2f)))
    }

    private val from = Glow("a", "A", mutableListOf("a"), edge = 0, position = 0.3f, length = 0.4f, thickness = 9, bloom = 30,
        color = 1, animation = "Comet", tuning = mutableMapOf("Comet" to Tune(140, 90)))
    private fun other() = Glow("b", "B", mutableListOf("b"), edge = 1, position = 0.7f, length = 0.2f, thickness = 4, bloom = 10,
        color = 2, animation = "Breathe", tuning = mutableMapOf("Breathe" to Tune(80, 80)))

    @Test
    fun onlyThePickedPartsOfALookAreCopied() {
        val a = other().also { LookPart.copy(from, it, setOf(LookPart.ANIMATION)) }
        assertEquals("Comet", a.animation); assertEquals(Tune(140, 90), a.tune("Comet"))
        assertEquals(4, a.thickness); assertEquals(1, a.edge); assertEquals(2, a.color)
        val b = other().also { LookPart.copy(from, it, setOf(LookPart.SIZE, LookPart.COLOUR)) }
        assertEquals(listOf(0.4f, 9, 30, 1), listOf(b.length, b.thickness, b.bloom, b.color))
        assertEquals("Breathe", b.animation)
        // the place along the edge is never copied, or every glow would land on the same spot
        val c = other().also { LookPart.copy(from, it, LookPart.values().toSet()) }
        assertEquals(0, c.edge); assertEquals(0.7f, c.position, 0f)
    }

    @Test
    fun undoPutsTheOldLookBack() {
        val g = other()
        val was = LookPart.snapshot(g)
        LookPart.copy(from, g, LookPart.values().toSet())
        LookPart.restore(g, was)
        assertEquals(other(), g)
    }
}
