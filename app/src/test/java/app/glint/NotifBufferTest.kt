package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotifBufferTest {
    private fun row(key: String, thread: List<NotifBuffer.Msg> = emptyList(), earlier: Int = 0) =
        NotifBuffer.Row(
            key = key,
            pkg = "com.example",
            glowId = "test-glow",
            title = "Alice",
            text = thread.lastOrNull()?.text ?: "Hello",
            at = 0L,
            pi = null,
            thread = thread,
            earlier = earlier
        )

    @Test
    fun countsMessagesNotConversations() {
        val messages = (1..5).map { NotifBuffer.Msg("Alice", "Message $it", 0L) }
        assertEquals(10, row("chat", messages, earlier = 5).unread)
        assertEquals(1, row("single").unread)
    }

    @Test
    fun sumsUnreadMessagesAcrossRows() {
        val messages = (1..5).map { NotifBuffer.Msg("Alice", "Message $it", 0L) }
        NotifBuffer.clear("test-glow")
        NotifBuffer.push(row("chat", messages, earlier = 5))
        NotifBuffer.push(row("email"))
        assertEquals(11, NotifBuffer.unreadCount("test-glow"))
        NotifBuffer.clear("test-glow")
    }

    @Test
    fun restoresClearedRowsOnce() {
        NotifBuffer.clear("test-glow")
        val old = row("chat")
        NotifBuffer.push(old)
        NotifBuffer.drop(old)
        NotifBuffer.restore(listOf(old, old))
        assertEquals(1, NotifBuffer.count("test-glow"))
        assertEquals("chat", NotifBuffer.rows("test-glow").first().key)
        NotifBuffer.clear("test-glow")
    }

    @Test
    fun findsOtpCodeWithKeyword() {
        val code = row("otp", thread = listOf(
            NotifBuffer.Msg("Bank", "Your balance is 482913", 0L),
            NotifBuffer.Msg("Bank", "Your verification code is 482913", 0L)
        ))
        assertEquals("482913", NotifBuffer.otpCode(code))
        assertEquals("1234", NotifBuffer.otpCode(row("pin").copy(text = "Your pin is 1234")))
        assertEquals("77777", NotifBuffer.otpCode(row("sum").copy(text = "Use code 77777 to verify")))
    }

    @Test
    fun noOtpWithoutKeyword() {
        assertNull(NotifBuffer.otpCode(row("plain").copy(text = "Meeting at 1430 then lunch")))
        assertNull(NotifBuffer.otpCode(row("phone").copy(text = "Balance 482913 on your account")))
        assertNull(NotifBuffer.otpCode(row("empty").copy(text = "")))
    }

    @Test
    fun otpIgnoresLongerNumbersAndTimes() {
        assertEquals(null, NotifBuffer.otpCode(row("otp").copy(text = "Your code 1234567890 changed")))
        assertEquals("5600", NotifBuffer.otpCode(row("otp2").copy(text = "Code 5600 sent at 14:30")))
    }

    // ---------------------------------------------------------------- cross-conversation stacking

    private fun pkgRow(key: String, pkg: String) = row(key).copy(pkg = pkg)

    @Test
    fun smallGroupsStayAsTheyAre() {
        val rows = listOf(pkgRow("a", "app.one"), pkgRow("b", "app.one"), pkgRow("c", "app.two"))
        val slots = NotifBuffer.slots(rows)
        assertEquals(2, slots.size)
        assertEquals(2, slots[0].visible.size)
        assertEquals(0, slots[0].stacked.size)
        assertEquals(1, slots[1].visible.size)
    }

    @Test
    fun manyFromOneAppCollapseToACount() {
        val rows = listOf(
            pkgRow("a", "mail"), pkgRow("b", "mail"), pkgRow("c", "mail"),
            pkgRow("d", "mail"), pkgRow("e", "mail")
        )
        val slots = NotifBuffer.slots(rows, show = 3)
        assertEquals(1, slots.size)
        assertEquals(listOf("a", "b", "c"), slots[0].visible.map { it.key })
        assertEquals(listOf("d", "e"), slots[0].stacked.map { it.key })
    }

    @Test
    fun expandedAppShowsEverythingAgain() {
        val rows = (0 until 5).map { pkgRow("k$it", "mail") }
        val slots = NotifBuffer.slots(rows, show = 3, expanded = setOf("mail"))
        assertEquals(5, slots[0].visible.size)
        assertEquals(0, slots[0].stacked.size)
    }

    @Test
    fun stackingKeepsNewestFirstAcrossApps() {
        val rows = listOf(
            pkgRow("m1", "mail"), pkgRow("w1", "chat"), pkgRow("m2", "mail"),
            pkgRow("m3", "mail"), pkgRow("m4", "mail"), pkgRow("m5", "mail")
        )
        val slots = NotifBuffer.slots(rows, show = 3)
        assertEquals(listOf("mail", "chat"), slots.map { it.visible.first().pkg })
        assertEquals(listOf("m1", "m2", "m3"), slots[0].visible.map { it.key })
        assertEquals(listOf("m4", "m5"), slots[0].stacked.map { it.key })
        assertEquals(listOf("w1"), slots[1].visible.map { it.key })
    }

    @Test
    fun stackedUnreadCountsAddUp() {
        val rows = (0 until 5).map { row("k$it", thread = (0 until 2).map { NotifBuffer.Msg("A", "x", 0L) }).copy(pkg = "mail") }
        val slots = NotifBuffer.slots(rows, show = 3)
        // each row holds 2 unread; 2 stacked rows → 4 new behind the count
        assertEquals(4, slots[0].stacked.sumOf { it.unread })
    }

    private fun chat(text: String, fill: Fill? = null) =
        NotifBuffer.Row(key = "k", pkg = "p", glowId = "g", title = "Amina", text = text, at = 1L, pi = null, fill = fill)
    private fun shown(r: NotifBuffer.Row, typing: Boolean = false, undo: Int = 0, photo: String? = null) =
        NotifBuffer.shown(listOf(r), typing, undo) { photo }

    @Test
    fun anOpenPanelFollowsTheSameChat() {
        assertEquals("nothing new", shown(chat("Hi")), shown(chat("Hi")))
        assertNotEquals("another message in the same notification", shown(chat("Hi")), shown(chat("Are you there?")))
        assertNotEquals("even while a reply is being typed", shown(chat("Hi"), typing = true), shown(chat("Are you there?"), typing = true))
        assertNotEquals("its photo arrived", shown(chat("Hi")), shown(chat("Hi"), photo = "uri"))
        assertNotEquals("the undo ran out", shown(chat("Hi"), undo = 1), shown(chat("Hi")))
    }
}
