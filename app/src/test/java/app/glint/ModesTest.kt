package app.glint

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class ModesTest {
    // ---------------------------------------------------------------- modes

    private val modes = listOf(Mode("w", "Work", setOf("mail", "slack")), Mode("s", "Sleep", setOf("phone")))

    @Test fun modesComeBackAsTheyWereSaved() {
        assertEquals(modes, Modes.parse(Modes.toText(modes)))
        assertEquals(emptyList<Mode>(), Modes.parse(""))
        assertEquals(emptyList<Mode>(), Modes.parse("[]"))
    }

    @Test fun damagedModesAreRefused() {
        assertNull(Modes.parse("nope"))
        assertNull(Modes.parse("""[{"id":"a","name":"","glows":[]}]"""))
        assertNull(Modes.parse("""[{"id":"a","name":"Work"}]"""))
        assertNull(Modes.parse("""[{"id":"a","name":"Work","glows":[1]}]"""))
        assertNull(Modes.parse("""[{"id":"a","name":"A","glows":[]},{"id":"a","name":"B","glows":[]}]"""))
        assertNull(Modes.parse(Modes.toText(List(Modes.MAX + 1) { Mode("$it", "M$it", setOf("x")) })))
    }

    @Test fun theTileStepsThroughEveryModeAndBackToAll() {
        assertEquals("w", Modes.after(modes, null))
        assertEquals("s", Modes.after(modes, "w"))
        assertNull(Modes.after(modes, "s"))
        assertEquals("a mode that is gone starts over", "w", Modes.after(modes, "gone"))
        assertNull(Modes.after(emptyList(), null))
    }

    // ---------------------------------------------------------------- quiet hours by day

    /** 22:00–07:00 on every night but Friday (23:30–09:00) and Saturday (none); Sunday is a nap, 13:00–15:00. */
    private val week: List<QuietWeek.Night?> = List(7) { d ->
        when (d) { 4 -> QuietWeek.Night(1410, 540); 5 -> null; 6 -> QuietWeek.Night(780, 900); else -> QuietWeek.Night(1320, 420) }
    }

    @Test fun aNightBelongsToTheDayItStarts() {
        assertTrue("Thursday 23:00", QuietWeek.quiet(week, 3, 1380))
        assertTrue("Friday 06:59, still Thursday's night", QuietWeek.quiet(week, 4, 419))
        assertFalse("Friday 07:00", QuietWeek.quiet(week, 4, 420))
        assertFalse("Friday 23:00", QuietWeek.quiet(week, 4, 1380))
        assertTrue("Saturday 08:30, still Friday's night", QuietWeek.quiet(week, 5, 510))
        assertFalse("Saturday 23:00", QuietWeek.quiet(week, 5, 1380))
        assertFalse("Sunday 03:00, Saturday has none", QuietWeek.quiet(week, 6, 180))
        assertTrue("Sunday nap", QuietWeek.quiet(week, 6, 800))
        assertFalse("Monday 03:00, Sunday's ended the same day", QuietWeek.quiet(week, 0, 180))
    }

    @Test fun sameTimesEveryDayMatchTheSingleSetting() {
        for ((s, e) in listOf(1320 to 420, 60 to 300, 1320 to 0)) {
            val same = List<QuietWeek.Night?>(7) { QuietWeek.Night(s, e) }
            for (m in 0..1439 step 7) assertEquals("$s-$e at $m", Rules.inQuietHours(s, e, m), QuietWeek.quiet(same, 2, m))
        }
    }

    @Test fun theWeekComesBackAsSaved() {
        assertEquals(week, QuietWeek.parse(QuietWeek.toText(week)))
        for (bad in listOf("", "off", "1-2,1-2,1-2", "1320-420,".repeat(7), List(7) { "5-5" }.joinToString(","),
            List(7) { "0-1440" }.joinToString(","), List(7) { "x-1" }.joinToString(",")))
            assertNull(bad, QuietWeek.parse(bad))
    }

    // ---------------------------------------------------------------- mornings

    @Test fun weekendsCanStartLater() {
        fun at(day: Int, h: Int, m: Int = 0) = Calendar.getInstance().apply {
            clear(); set(2027, Calendar.JANUARY, day, h, m)
        }.timeInMillis
        // 1 January 2027 is a Friday
        assertEquals(at(1, 6, 30), Rules.nextMorning(at(1, 2), 390, 600))
        assertEquals("Friday night ends on Saturday's morning", at(2, 10), Rules.nextMorning(at(1, 22), 390, 600))
        assertEquals("Sunday night ends on Monday's", at(4, 6, 30), Rules.nextMorning(at(3, 22), 390, 600))
    }

    // ---------------------------------------------------------------- order

    @Test fun movingKeepsEverythingElseInOrder() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "a", "b", "d"), moved(l, 2, 0))
        assertEquals(listOf("b", "c", "d", "a"), moved(l, 0, 3))
        assertEquals(l, moved(l, 1, 1))
        assertEquals(l, moved(l, -1, 0))
        assertEquals(l, moved(l, 0, 4))
    }

    // ---------------------------------------------------------------- weekly backup

    @Test fun aBackupIsDueAWeekAfterTheLast() {
        val day = 86_400_000L; val now = 100 * day
        assertTrue("never saved", AutoBackup.due(0, 0, now))
        assertFalse(AutoBackup.due(now - 6 * day, now - 6 * day, now))
        assertTrue(AutoBackup.due(now - 7 * day, now - 7 * day, now))
        assertFalse("failed an hour ago", AutoBackup.due(now - 8 * day, now - day / 24, now))
        assertTrue("failed yesterday", AutoBackup.due(now - 8 * day, now - day, now))
        assertTrue("the clock was set back", AutoBackup.due(now + day, now + day, now))
    }

    @Test fun onlyTheNewestFourAreKept() {
        assertEquals(emptyList<String>(), AutoBackup.surplus(listOf("1", "2", "3", "4")))
        assertEquals(listOf("1", "2"), AutoBackup.surplus(listOf("1", "2", "3", "4", "5", "6")))
    }

    // ---------------------------------------------------------------- settings search

    private fun titles(q: String) = SettingsSearch.find(q).map { it.title }

    @Test fun settingsAreFoundByNameAndByOtherWords() {
        assertEquals("Quiet hours", titles("quiet").first())
        assertTrue("Quiet hours" in titles("bedtime"))
        assertTrue("Theme" in titles("dark mode"))
        assertTrue("Skip codes & verification" in titles("OTP"))
        assertEquals(emptyList<String>(), titles("  "))
        assertEquals(emptyList<String>(), titles("zebra"))
        assertFalse("Theme" in titles("eme dark zzz"))
    }

    @Test fun namesComeBeforeOtherWords() {
        val hits = titles("battery")
        assertTrue(hits.indexOf("Battery saver") < hits.indexOf("Charging"))
    }

    @Test fun searchWorksInTheLanguageOnScreen() {
        val sw = mapOf("Theme" to "Mandhari")
        assertEquals("Theme", SettingsSearch.find("mandhari") { sw[it] ?: it }.first().title)
        assertEquals("the English name still works", "Theme", SettingsSearch.find("theme") { sw[it] ?: it }.first().title)
    }
}
