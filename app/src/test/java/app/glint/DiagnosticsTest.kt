package app.glint

import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {

    @Test
    fun reportIncludesHeaderAndEvents() {
        val r = Diagnostics.report("Glint diagnostics\nVersion: 1.4.0", listOf("12:00 [Listener] connected", "11:59 [Corners] shown"))
        assertTrue(r.startsWith("Glint diagnostics\nVersion: 1.4.0\n\n"))
        assertTrue(r.contains("Recent Glint events (newest first):"))
        assertTrue(r.indexOf("connected") < r.indexOf("shown"))
    }

    @Test
    fun reportSaysWhenThereWereNoEvents() {
        val r = Diagnostics.report("Glint diagnostics", emptyList())
        assertTrue(r.contains("No events recorded."))
    }

    @Test
    fun fileNameIsDatedTextFile() {
        val name = Diagnostics.fileName()
        assertTrue(name.matches(Regex("glint-diagnostics-\\d{4}-\\d{2}-\\d{2}\\.txt")))
    }
}
