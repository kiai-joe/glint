package app.glint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTest {
    private fun glow(id: String, pkgs: List<String>, extra: String = ""): String =
        """{"id":"$id","label":"App","pkgs":[${pkgs.joinToString(",") { "\"$it\"" }}],"edge":1,"position":0.2,"length":0.2,"thickness":5,"bloom":22,"animation":"Breathe"$extra}"""

    private fun backup(vararg glows: String, settings: String = "{}"): String =
        """{"format":"glint-backup","glows":[${glows.joinToString(",")}],"settings":$settings}"""

    @Test
    fun acceptsAppAndGroupGlows() {
        val parsed = Backup.parse(
            backup(
                glow("com.a", listOf("com.a")),
                glow("group:1234", listOf("com.b", "com.c"), ""","group":true""")
            )
        )
        assertNotNull(parsed)
        assertEquals(2, parsed!!.glows.size)
    }

    @Test
    fun rejectsEmptyGlows() {
        assertNull(Backup.parse(backup()))
    }

    @Test
    fun rejectsDuplicateIdsAndPackages() {
        assertNull(
            Backup.parse(
                backup(
                    glow("com.a", listOf("com.a")),
                    glow("com.a", listOf("com.b"))
                )
            )
        )
        assertNull(
            Backup.parse(
                backup(
                    glow("com.a", listOf("com.a")),
                    glow("group:1234", listOf("com.a"), ""","group":true""")
                )
            )
        )
    }

    @Test
    fun rejectsInconsistentIds() {
        assertNull(Backup.parse(backup(glow("com.b", listOf("com.a")))))
        assertNull(Backup.parse(backup(glow("group:", listOf("com.a"), ""","group":true"""))))
    }

    @Test
    fun rejectsOutOfRangeGlowValues() {
        assertNull(Backup.parse(backup(glow("com.a", listOf("com.a"), ""","position":1.1"""))))
        assertNull(Backup.parse(backup(glow("com.a", listOf("com.a"), ""","length":0.01"""))))
        assertNull(Backup.parse(backup(glow("com.a", listOf("com.a"), ""","thickness":17"""))))
        assertNull(Backup.parse(backup(glow("com.a", listOf("com.a"), ""","bloom":41"""))))
        assertNull(Backup.parse(backup(glow("com.a", listOf("com.a"), ""","edge":4"""))))
    }

    @Test
    fun rejectsBadSettings() {
        val g = glow("com.a", listOf("com.a"))
        assertNull(Backup.parse(backup(g, settings = """{"wake_bri":0}""")))
        assertNull(Backup.parse(backup(g, settings = """{"language":"fr"}""")))
        assertNull(Backup.parse(backup(g, settings = """{"wake":"yes"}""")))
        assertNull(Backup.parse(backup(g, settings = """{"quiet_apps":[" "]}""")))
    }

    @Test
    fun acceptsValidSettings() {
        val parsed = Backup.parse(
            backup(
                glow("com.a", listOf("com.a")),
                settings = """{"wake_bri":10,"language":"sw","quiet_apps":["com.b"]}"""
            )
        )
        assertNotNull(parsed)
        assertEquals(10, parsed!!.settings["wake_bri"])
        assertEquals("sw", parsed.settings["language"])
        assertEquals(setOf("com.b"), parsed.settings["quiet_apps"])
    }
}
