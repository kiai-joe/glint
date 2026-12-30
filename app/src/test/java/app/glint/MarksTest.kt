package app.glint

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarksTest {
    private val green = GlowPalette.swatches[6]
    private val rose = GlowPalette.swatches[1]
    private val amber = GlowPalette.swatches[3]

    private fun glow(vararg people: Person) = Glow(
        id = "com.chat", label = "Chat", pkgs = mutableListOf("com.chat"), color = green,
        animation = "Ripple", people = people.toMutableList()
    )

    private fun row(title: String, at: Long, thread: List<NotifBuffer.Msg> = emptyList(), earlier: Int = 0,
                    sender: String? = null, call: Boolean = false) =
        NotifBuffer.Row(key = "$title$at", pkg = "com.chat", glowId = "com.chat", title = title, text = "hi", at = at,
            pi = null, thread = thread, earlier = earlier, sender = sender, missedCall = call)

    private fun msg(sender: String?, at: Long) = NotifBuffer.Msg(sender, "hi", at)

    private fun colours(g: Glow, rows: List<NotifBuffer.Row>, count: Boolean = true, calls: Boolean = true) =
        Marks.build(g, rows, count, calls).map { it.color }

    @Test
    fun nothingWaitingStillShowsTheGlow() =
        assertEquals(listOf(Marks.own(glow())), Marks.build(glow(), emptyList(), true, true))

    @Test
    fun onePieceForEachMessageOldestFirst() {
        val g = glow(Person("Amina", rose))
        val rows = listOf(row("Brian", 30), row("Amina", 10, listOf(msg("Amina", 10), msg("Amina", 20))))
        assertEquals(listOf(rose, rose, green), colours(g, rows))
    }

    @Test
    fun neverMoreThanFive() {
        val rows = listOf(row("Brian", 100, List(3) { msg("Brian", 98L + it) }, earlier = 40))
        assertEquals(List(5) { green }, colours(glow(), rows))
    }

    @Test
    fun callsAndPeopleAreKeptWhenThereIsNoRoom() {
        val g = glow(Person("Mum", amber))
        // the call and Mum came first, then eight messages from someone else
        val rows = listOf(row("Brian", 100, List(8) { msg("Brian", 90L + it) }), row("Mum", 5), row("Missed call", 1, call = true))
        assertEquals(listOf(Marks.CALL_COLOR, amber, green, green, green), colours(g, rows))
    }

    @Test
    fun countOffShowsOnePiecePerLook() {
        val g = glow(Person("Amina", rose))
        val rows = listOf(row("Brian", 50), row("Zed", 40), row("Amina", 30, listOf(msg("Amina", 28), msg("Amina", 30))))
        assertEquals(listOf(rose, green), colours(g, rows, count = false))
        assertEquals(listOf(green), colours(glow(), rows, count = false))
    }

    @Test
    fun theSenderWinsOverTheGroupsName() {
        val g = glow(Person("Family", amber), Person("Mum", rose))
        val rows = listOf(row("Family", 30, listOf(msg("Dad", 10), msg("Mum", 30))))
        assertEquals(listOf(amber, rose), colours(g, rows))
    }

    @Test
    fun plainLinesWithoutTimesKeepTheirPlace() {
        val g = glow(Person("Amina", rose))
        val rows = listOf(row("Amina", 50, listOf(msg(null, 0), msg(null, 0))), row("Brian", 20))
        assertEquals(listOf(green, rose, rose), colours(g, rows))
    }

    @Test
    fun missedCallsLookLikeMessagesWhenSwitchedOff() =
        assertEquals(listOf(green), colours(glow(), listOf(row("Missed call", 1, call = true)), calls = false))

    @Test
    fun aPersonMovesLikeTheGlowUnlessGivenTheirOwn() {
        assertEquals("Ripple", Marks.of(glow(), Person("A", rose)).animation)
        assertEquals("Comet", Marks.of(glow(), Person("A", rose, "Comet")).animation)
    }

    @Test
    fun shortGlowsShowFewerPieces() {
        assertEquals(5, Marks.room(200f, 5, 14f, 3f))
        assertEquals(2, Marks.room(40f, 5, 14f, 3f))
        assertEquals(1, Marks.room(6f, 5, 14f, 3f))
        val plain = Mark(green, "Ripple")
        assertEquals(listOf(Marks.missedCall, plain), Marks.fit(listOf(plain, Marks.missedCall, plain, plain), 2))
    }

    @Test
    fun namesMatchHoweverTheyAreWritten() {
        assertTrue(People.same("Amina Wanjiru", "  amina  wanjiru "))
        assertTrue(People.same("Tony", "~ Tony"))
        assertTrue(People.same("Tony", "~\u202FTony".replace('\u202F', '\u00A0')))
        assertTrue(People.same("Mum", "\u202AMum\u202C"))
        assertTrue(People.same("0712 345 678", "+254 712 345 678"))
        assertFalse(People.same("Amina", "Amina Wanjiru"))
        assertFalse(People.same("0712 345 678", "+254 712 345 679"))
        assertFalse(People.same("", ""))
        assertNull(People.find(emptyList(), "Amina"))
    }

    @Test
    fun missedCallsAreRecognised() {
        fun missed(title: String, text: String, category: String? = null, channel: String? = null, chat: Boolean = false) =
            Rules.isMissedCall(category, channel, title, text, chat)
        assertTrue(missed("Amina", "x", category = "missed_call"))
        assertTrue(missed("Missed call", "Amina"))
        assertTrue(missed("Amina", "Missed voice call"))
        assertTrue(missed("Amina", "3 missed video calls"))
        assertTrue(missed("Amina", "Missed call from Amina"))
        assertTrue(missed("Appel manqué", "Amina"))
        assertTrue(missed("Llamada perdida", "Amina"))
        assertTrue(missed("Verpasster Anruf", "Amina"))
        assertTrue(missed("Amina", "2 new", channel = "phone_missed_call"))
        // someone writing about a call is not a call
        assertFalse(missed("Amina", "I missed your call, sorry"))
        assertFalse(missed("Amina", "Missed call", chat = true))
        assertFalse(missed("Amina", "Missed calls", channel = "phone_missed_call", chat = true))
        assertFalse(missed("Missed deadlines", "Call the office"))
    }

    @Test
    fun peopleSurviveSavingAndBrokenEntriesAreDropped() {
        val g = glow(Person("Amina", rose), Person("Mum", amber, "Heartbeat"))
        assertEquals(g.people, Glow.fromJson(JSONObject(g.toJson().toString())).people)
        val odd = Glow.fromJson(JSONObject("""{"id":"a","pkgs":["a"],"people":[{"name":" "},{"name":"Zed","color":65280,"anim":"Nope"},{"name":"zed "},7]}"""))
        assertEquals(listOf(Person("Zed", 0xFF00FF00.toInt(), "")), odd.people)
        // glows saved before people existed
        assertTrue(Glow.fromJson(JSONObject("""{"id":"a","pkgs":["a"]}""")).people.isEmpty())
    }

    @Test
    fun aGlowSettlesAndANewMessageMovesItAgain() {
        val c = Calm()
        c.fresh("a", 0)
        assertEquals(0f, c.level("a", 59_000, 60_000), 0f)
        assertEquals(0.5f, c.level("a", 60_750, 60_000), 0.01f)
        assertEquals(1f, c.level("a", 62_000, 60_000), 0f)
        assertEquals(0f, c.level("a", 9_000_000, 0), 0f)
        c.settle("a")
        assertTrue(c.settled("a", 60_000))
        c.fresh("a", 70_000)
        assertFalse(c.settled("a", 60_000))
        assertEquals(0f, c.level("a", 71_000, 60_000), 0f)
    }

    @Test
    fun timeWithTheScreenOffDoesNotCount() {
        val c = Calm()
        c.fresh("dark", 0); c.fresh("seen", 0); c.settle("seen")
        c.screenOn(600_000)
        assertEquals(0f, c.level("dark", 601_000, 60_000), 0f)
        assertEquals(1f, c.level("seen", 601_000, 60_000), 0f)
        c.restart(700_000)
        assertEquals(0f, c.level("seen", 701_000, 60_000), 0f)
    }

    @Test
    fun recentNamesAreNewestFirstWithoutRepeatsOrCalls() {
        val pkg = "com.names"
        fun push(title: String, sender: String? = null, call: Boolean = false) = NotifBuffer.push(
            row(title, 1, sender = sender, call = call).copy(key = "names-$title", pkg = pkg, glowId = pkg))
        push("Brian"); push("Family", sender = "Mum"); push("Missed call", call = true); push("brian ")
        assertEquals(listOf("brian", "Mum", "Family"), NotifBuffer.recentNames(listOf(pkg)))
        val v = NotifBuffer.version
        NotifBuffer.clear(pkg)
        assertTrue(NotifBuffer.version != v)
        assertNotNull(NotifBuffer.recentNames(listOf("nobody")))
    }
}
