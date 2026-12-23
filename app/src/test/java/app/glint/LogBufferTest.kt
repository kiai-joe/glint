package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogBufferTest {

    @Test
    fun tagRecordsMessageAndThrowable() {
        LogBuffer.clear()
        LogBuffer.tag("test", "boom", RuntimeException("detail"))
        val snap = LogBuffer.snapshot()
        assertEquals(1, snap.size)
        val tagStart = snap[0].indexOf('[') + 1
        val tagEnd = snap[0].indexOf(']')
        assertEquals("test", snap[0].substring(tagStart, tagEnd))
        assertTrue(snap[0].contains("boom"))
        assertTrue(snap[0].contains("detail"))
    }

    @Test
    fun ringBufferKeepsLastMaxEntries() {
        LogBuffer.clear()
        for (i in 1..250) LogBuffer.tag("test", "error $i")
        val snap = LogBuffer.snapshot()
        assertEquals(200, snap.size)
        assertTrue(snap[0].contains("error 250"))
        // error 49 was the last entry evicted when entry 250 arrived
        assertFalse(snap.any { it.contains("error 49") })
    }

    @Test
    fun clearEmptiesBuffer() {
        LogBuffer.clear()
        LogBuffer.tag("test", "boom")
        assertEquals(1, LogBuffer.snapshot().size)
        LogBuffer.clear()
        assertEquals(0, LogBuffer.snapshot().size)
    }
}
