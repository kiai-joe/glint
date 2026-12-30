package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class LaterTest {
    private val work = Schedule(on = true) // Monday to Friday, 8 to 5

    private fun time(day: Int, hour: Int, minute: Int = 0): Long = Calendar.getInstance().apply {
        // 28 December 2026 is a Monday
        clear(); set(2026, Calendar.DECEMBER, 28 + day, hour, minute, 0)
    }.timeInMillis

    @Test
    fun workHours() {
        assertFalse(work.allows(0, 7 * 60 + 59))
        assertTrue(work.allows(0, 8 * 60))
        assertTrue(work.allows(4, 16 * 60 + 59))
        assertFalse(work.allows(4, 17 * 60))
        assertFalse(work.allows(5, 12 * 60))
        assertTrue(work.copy(on = false).allows(5, 12 * 60))
        assertTrue(work.allows(time(0, 9)))
        assertFalse(work.allows(time(6, 9)))
    }

    @Test
    fun hoursPastMidnightBelongToTheDayTheyBegan() {
        val friday = Schedule(true, 1 shl 4, 22 * 60, 6 * 60)
        assertTrue(friday.allows(4, 23 * 60))
        assertTrue(friday.allows(5, 5 * 60))
        assertFalse(friday.allows(5, 23 * 60))
        assertFalse(friday.allows(4, 5 * 60))
        // Sunday night runs into Monday
        assertTrue(Schedule(true, 1 shl 6, 22 * 60, 6 * 60).allows(0, 60))
        // the same start and end is the whole day
        assertTrue(Schedule(true, 1, 480, 480).allows(0, 0))
        assertFalse(Schedule(true, 1, 480, 480).allows(1, 480))
    }

    @Test
    fun knowsWhenItNextChanges() {
        assertEquals(time(0, 17), work.nextChange(time(0, 9)))
        assertEquals(time(1, 8), work.nextChange(time(0, 18)))
        assertEquals(time(7, 8), work.nextChange(time(4, 17)))
        assertEquals(0L, work.copy(on = false).nextChange(time(0, 9)))
        // every day, all day: nothing ever changes
        assertEquals(0L, Schedule(true, Schedule.ALL, 0, 0).nextChange(time(0, 9)))
        assertEquals(time(2, 0), Schedule(true, 0b11, 480, 480).nextChange(time(0, 9)))
    }

    @Test
    fun progressIsReadFromNotifications() {
        val now = 1_000_000L
        assertEquals(0.4f, Fill.read(40, 100, false, 0, now, null)!!.fraction, 0.001f)
        assertEquals(1f, Fill.read(150, 100, false, 0, now, null)!!.fraction, 0f)
        assertNull(Fill.read(0, 0, false, 0, now, null))
        // "Checking for messages" is not progress, unless the download was already showing some
        assertNull(Fill.read(0, 0, true, 0, now, null))
        val busy = Fill.read(0, 0, true, 0, now, Fill(0.9f))
        assertNotNull(busy); assertFalse(busy!!.known)
    }

    @Test
    fun timersFillAsTheyRun() {
        val now = 1_000_000L
        val t = Fill.read(0, 0, false, now + 60_000, now, null)!!
        assertEquals(0, t.percent(now)); assertEquals(50, t.percent(now + 30_000)); assertEquals(100, t.percent(now + 90_000))
        // the app posting the same timer again doesn't start it over; adding a minute does
        assertEquals(t, Fill.read(0, 0, false, now + 60_400, now + 20_000, t))
        assertEquals(now + 20_000, Fill.read(0, 0, false, now + 120_000, now + 20_000, t)!!.from)
        assertNull(Fill.read(0, 0, false, now - 5_000, now, null))
    }

    @Test
    fun progressTakesOnePieceAndIsNotAMessage() {
        val g = Glow("com.a", "A", mutableListOf("com.a"), color = 1)
        fun row(key: String, at: Long, fill: Fill?) = NotifBuffer.Row(key, "com.a", "com.a", "T", "x", at, null, fill = fill)
        val bar = row("bar", 5, Fill(0.5f))
        assertEquals(0, bar.unread); assertEquals(1, row("m", 1, null).unread)
        val marks = Marks.build(g, listOf(bar, row("m", 1, null)), count = true, calls = true)
        assertEquals(listOf(null, 0.5f), marks.map { it.fill?.fraction })
        assertFalse(marks[1].moves); assertTrue(marks[0].moves)
        // a crowd of messages doesn't push it out
        val many = (10L..20L).map { row("m$it", it, null) }
        assertTrue(Marks.build(g, many + bar, count = true, calls = true).any { it.fill != null })
    }

    @Test
    fun clearedProgressStaysAwayUntilItIsOver() {
        val r = NotifBuffer.Row("later-bar", "com.b", "com.b", "T", "x", 1, null, fill = Fill(0.1f))
        NotifBuffer.push(r)
        assertFalse(NotifBuffer.wavedAway(r.key))
        NotifBuffer.drop(r)
        assertTrue(NotifBuffer.wavedAway(r.key))
        NotifBuffer.restore(listOf(r))
        assertFalse(NotifBuffer.wavedAway(r.key))
        NotifBuffer.clear("com.b")
        assertTrue(NotifBuffer.wavedAway(r.key))
        NotifBuffer.dropKey(r.key)
        assertFalse(NotifBuffer.wavedAway(r.key))
    }

    @Test
    fun onlyIncomingCallsRing() {
        assertTrue(Rules.isRinging("call", 1, wantsFullScreen = false, ringMode = false))
        assertFalse(Rules.isRinging("call", 2, wantsFullScreen = true, ringMode = true))
        assertTrue(Rules.isRinging("call", 0, wantsFullScreen = true, ringMode = false))
        assertTrue(Rules.isRinging("call", 0, wantsFullScreen = false, ringMode = true))
        // in progress, or going out
        assertFalse(Rules.isRinging("call", 0, wantsFullScreen = false, ringMode = false))
        assertFalse(Rules.isRinging("alarm", 0, wantsFullScreen = true, ringMode = false))
    }
}
