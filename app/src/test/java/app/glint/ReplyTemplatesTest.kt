package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyTemplatesTest {
    @Test
    fun cleansLinesAndDropsBlanks() {
        assertEquals(listOf("On my way", "Later", "👍"), ReplyTemplates.clean(listOf(" On my way ", "", "  ", "Later", "👍")))
        assertEquals("Speak soon", ReplyTemplates.cleanLine("Speak\nsoon"))
        assertEquals("a b", ReplyTemplates.cleanLine("a\tb"))
    }

    @Test
    fun capsAtFiveReplies() {
        val many = listOf("1", "2", "3", "4", "5", "6")
        assertEquals(5, ReplyTemplates.clean(many).size)
        assertFalse(ReplyTemplates.canAdd(many.take(5)))
        assertEquals(many.take(5), ReplyTemplates.add(many.take(5)))
        assertTrue(ReplyTemplates.canAdd(many.take(4)))
    }

    @Test
    fun movesItemsUpAndDown() {
        val items = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), ReplyTemplates.move(items, 1, 0))
        assertEquals(listOf("a", "c", "b"), ReplyTemplates.move(items, 1, 2))
        assertEquals(items, ReplyTemplates.move(items, 0, 0))
        assertEquals(items, ReplyTemplates.move(items, -1, 2))
        assertEquals(items, ReplyTemplates.move(items, 1, 3))
    }

    @Test
    fun removesButKeepsOneRow() {
        assertEquals(listOf("b", "c"), ReplyTemplates.remove(listOf("a", "b", "c"), 0))
        assertEquals(listOf("a"), ReplyTemplates.remove(listOf("a"), 0))
        assertEquals(listOf("a", "c"), ReplyTemplates.remove(listOf("a", "b", "c"), 1))
        assertEquals(listOf("a", "b"), ReplyTemplates.remove(listOf("a", "b"), 5))
    }
}
