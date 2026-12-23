package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    @Test
    fun quietHoursAcrossMidnight() {
        val start = 22 * 60
        val end = 7 * 60
        assertTrue(Rules.inQuietHours(start, end, 22 * 60))
        assertTrue(Rules.inQuietHours(start, end, 23 * 60 + 59))
        assertTrue(Rules.inQuietHours(start, end, 0))
        assertTrue(Rules.inQuietHours(start, end, 6 * 60 + 59))
        assertFalse(Rules.inQuietHours(start, end, 7 * 60))
        assertFalse(Rules.inQuietHours(start, end, 12 * 60))
        assertFalse(Rules.inQuietHours(start, end, 21 * 60 + 59))
    }

    @Test
    fun quietHoursWithinOneDay() {
        val start = 13 * 60
        val end = 15 * 60
        assertTrue(Rules.inQuietHours(start, end, 13 * 60))
        assertTrue(Rules.inQuietHours(start, end, 14 * 60 + 59))
        assertFalse(Rules.inQuietHours(start, end, 12 * 60 + 59))
        assertFalse(Rules.inQuietHours(start, end, 15 * 60))
    }

    @Test
    fun equalStartAndEndMeansNoQuietWindow() {
        assertFalse(Rules.inQuietHours(600, 600, 600))
    }

    @Test
    fun clampsOutOfRangeValues() {
        assertTrue(Rules.inQuietHours(-10, 10, 0))
        assertFalse(Rules.inQuietHours(2000, 3000, 100))
    }

    // ---------------------------------------------------------------- per-glow filters

    private fun f(starredOnly: Boolean = false, skipOtp: Boolean = false, muted: List<String> = emptyList()) =
        Rules.Filter(starredOnly, skipOtp, muted)

    private val starred = setOf("mama", "254712345678")

    @Test
    fun noRulesMeansEverythingGlows() {
        assertTrue(Rules.allowed(f(), setOf("Anyone"), listOf("Hello there"), starred))
    }

    @Test
    fun mutedWordsSilenceMatchingMessages() {
        val r = f(muted = listOf("offer", "Win BIG"))
        assertFalse(Rules.allowed(r, setOf("Shop"), listOf("Special OFFER just for you"), starred))
        assertFalse(Rules.allowed(r, setOf("Shop"), listOf("win big today"), starred))
        assertTrue(Rules.allowed(r, setOf("Shop"), listOf("Your parcel has shipped"), starred))
    }

    @Test
    fun otpFilterDropsCodeMessagesOnly() {
        val r = f(skipOtp = true)
        assertFalse(Rules.allowed(r, setOf("Bank"), listOf("Your verification code is 482913"), starred))
        assertTrue(Rules.allowed(r, setOf("Bank"), listOf("Balance is 482913 dollars"), starred))
    }

    @Test
    fun starredOnlyMatchesNamesAndNumbers() {
        val r = f(starredOnly = true)
        assertTrue(Rules.allowed(r, setOf("Mama"), listOf("Karibu"), starred))
        assertTrue(Rules.allowed(r, setOf("+254 712 345 678"), listOf("Hey"), starred))
        assertFalse(Rules.allowed(r, setOf("Stranger"), listOf("Hey"), starred))
        // a group where one unread message is from a starred contact still lights
        assertTrue(Rules.allowed(r, setOf("Stranger", "Mama"), listOf("Hey", "Hi"), starred))
        // nothing identifiable: stay silent
        assertFalse(Rules.allowed(r, emptySet(), listOf("Service update"), starred))
    }

    @Test
    fun mutedWinsOverStarred() {
        val r = f(starredOnly = true, muted = listOf("offer"))
        assertFalse(Rules.allowed(r, setOf("Mama"), listOf("Offer ends today"), starred))
        assertTrue(Rules.allowed(r, setOf("Mama"), listOf("See you soon"), starred))
    }

    @Test
    fun looksLikeOtpNeedsBothKeywordAndDigits() {
        assertTrue(Rules.looksLikeOtp("Your verification code is 482913"))
        assertTrue(Rules.looksLikeOtp("Msimbo wako ni 5600"))
        assertFalse(Rules.looksLikeOtp("Meeting at 1430"))
        assertFalse(Rules.looksLikeOtp("Verify your email (no digits yet)"))
    }

    @Test
    fun otpKeywordsMustBeWholeWords() {
        assertFalse(Rules.looksLikeOtp("Your shopping order 12345 has shipped"))
        assertFalse(Rules.looksLikeOtp("Spinning class moved to 1830"))
        assertFalse(Rules.looksLikeOtp("Scan the barcode at till 4471"))
        assertTrue(Rules.looksLikeOtp("Your PIN is 4471"))
        assertTrue(Rules.looksLikeOtp("Use codes 123456 to sign in"))
    }

    @Test
    fun starredOnlyStepsAsideWithoutContactAccess() {
        val r = f(starredOnly = true)
        // contacts unreadable (null) is not the same as "no starred contacts"
        assertTrue(Rules.allowed(r, setOf("Stranger"), listOf("Hey"), null))
        assertFalse(Rules.allowed(r, setOf("Stranger"), listOf("Hey"), emptySet()))
        // muted words still apply while the starred check is paused
        assertFalse(Rules.allowed(f(starredOnly = true, muted = listOf("offer")), setOf("Shop"), listOf("Big offer"), null))
    }

    @Test
    fun groupTitlesLoseTheMessageCount() {
        assertEquals("Volunteers Wordcamp Nairobi 2026",
            Rules.cleanTitle("Volunteers Wordcamp Nairobi 2026 (2 messages): ~ Digitali Tech Services"))
        assertEquals("Family", Rules.cleanTitle("Family (14 new messages)"))
        assertEquals("Mbari ya Mwai wa Kibui", Rules.cleanTitle("Mbari ya Mwai wa Kibui: ~ Tony Gitahi"))
        // a colon without WhatsApp's "~" marker is part of the name
        assertEquals("Re: invoice", Rules.cleanTitle("Re: invoice"))
        assertEquals("Mbuzi", Rules.cleanTitle("Mbuzi"))
        // other brackets stay
        assertEquals("Team (Nairobi)", Rules.cleanTitle("Team (Nairobi)"))
    }

    @Test
    fun shortenKeepsShortTextAndMarksCuts() {
        assertEquals("Mbuzi", Rules.shorten("Mbuzi", 26))
        assertEquals("Volunteers Wordcamp Nair…", Rules.shorten("Volunteers Wordcamp Nairobi 2026", 25))
    }

    @Test
    fun senderInTheTitleIsKept() {
        assertEquals("Tony Gitahi", Rules.titleSender("Mbari ya Mwai wa Kibui: ~ Tony Gitahi"))
        assertEquals("Digitali Tech Services",
            Rules.titleSender("Volunteers Wordcamp Nairobi 2026 (2 messages): ~ Digitali Tech Services"))
        assertEquals(null, Rules.titleSender("Mbuzi"))
        assertEquals(null, Rules.titleSender("Re: invoice"))
    }

    @Test
    fun morningIsTodayAfterMidnightAndTomorrowAfterEight() {
        fun at(h: Int, m: Int): Long = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 13, h, m, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(at(8, 0), Rules.nextMorning(at(2, 0)))
        assertEquals(at(8, 0) + 86_400_000L, Rules.nextMorning(at(8, 0)))
        assertEquals(at(8, 0) + 86_400_000L, Rules.nextMorning(at(21, 30)))
    }

    @Test
    fun allowedWithEmptyTextsAndMutedRules() {
        // no texts to check against muted words → nothing silenced
        assertTrue(Rules.allowed(f(muted = listOf("offer")), setOf("Shop"), listOf(), starred))
        // skipOtp with no texts → nothing skipped
        assertTrue(Rules.allowed(f(skipOtp = true), setOf("Bank"), listOf(), starred))
        // starredOnly with no matching sender → blocked
        assertFalse(Rules.allowed(f(starredOnly = true, skipOtp = true), setOf("Anyone"), listOf(), starred))
        // starredOnly with matching sender → allowed
        assertTrue(Rules.allowed(f(starredOnly = true, skipOtp = true), setOf("mama"), listOf(), starred))
    }

    @Test
    fun looksLikeOtpMixedCase() {
        assertTrue(Rules.looksLikeOtp("Your CoDe is 482913"))
        assertTrue(Rules.looksLikeOtp("MSIMBO wako ni 5600"))
        assertTrue(Rules.looksLikeOtp("USE codes 123456 to sign in"))
        assertFalse(Rules.looksLikeOtp("Meeting at 1430"))
    }

    @Test
    fun allowedWithNullStarredAndNoRules() {
        // no rules at all → everything glows even with null starred
        assertTrue(Rules.allowed(f(), setOf("Anyone"), listOf("Hello"), null))
    }
}
