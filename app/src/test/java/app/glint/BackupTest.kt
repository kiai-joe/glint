package app.glint

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun acceptsEmptyGlows() {
        val parsed = Backup.parse(backup())
        assertNotNull(parsed)
        assertTrue(parsed!!.glows.isEmpty())
    }

    @Test
    fun rejectsFutureBackupFormatVersion() {
        val text = """{"format":"glint-backup","version":2,"glows":[],"settings":{}}"""
        assertNull(Backup.parse(text))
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
        assertNull(Backup.parse(backup(g, settings = """{"theme":"sepia"}""")))
        assertNotNull(Backup.parse(backup(g, settings = """{"theme":"light"}""")))
        assertNull(Backup.parse(backup(g, settings = """{"wake":"yes"}""")))
        assertNull(Backup.parse(backup(g, settings = """{"quiet_apps":[" "]}""")))
        assertNull(Backup.parse(backup(g, settings = """{"quiet_start":1440}""")))
        assertNull(Backup.parse(backup(g, settings = """{"quiet_end":-1}""")))
        assertNull(Backup.parse(backup(g, settings = """{"haptic_level":3}""")))
        assertNull(Backup.parse(backup(g, settings = """{"last_brightness":101}""")))
        assertNull(Backup.parse(backup(g, settings = """{"tab":3}""")))
        assertNotNull(Backup.parse(backup(g, settings = """{"tab":2}""")))
        assertNull(Backup.parse(backup(g, settings = """{"corner_resume_charge":"yes"}""")))
        assertNull(Backup.parse(backup(g, settings = """{"corner_rest_fullscreen":"yes"}""")))
        assertNotNull(Backup.parse(backup(g, settings = """{"corner_rest_fullscreen":true,"corner_resume_after_call":false,"corner_rest_locked":true}""")))
        assertNull(Backup.parse(backup(g, settings = """{"corner_rest_locked":"no"}""")))
    }

    @Test
    fun schemaCoversEveryUserSetting() {
        val expected = Prefs.BACKUP_KEYS + CornerPrefs.BACKUP_KEYS
        assertEquals(expected, Backup.KINDS.keys)
        for (k in expected) assertNotNull("no backup kind for $k", Backup.kindOf(k))
    }

    @Test
    fun snapshotRoundTripsEverySetting() {
        val corners = JSONArray(Corners.IDS.map { Corners.Corner.defaults(it).toJson() }).toString()
        val values = LinkedHashMap<String, Any>()
        for (k in Prefs.BACKUP_KEYS + CornerPrefs.BACKUP_KEYS) {
            values[k] = when (Backup.kindOf(k)) {
                "b" -> true
                "s" -> when (k) {
                    "corners" -> corners
                    "language" -> "sw"
                    "theme" -> Theme.DARK
                    "reply_templates" -> "On my way\nLater"
                    else -> "value"
                }
                "set" -> setOf("com.example.one", "com.example.two")
                else -> when (k) {
                    "wake_bri" -> 42
                    "stay_on" -> 30
                    "quiet_start" -> 1320
                    "quiet_end" -> 420
                    "hint_color" -> 2
                    "hint_alpha" -> 70
                    "tab" -> 2
                    "haptic_level" -> 2
                    else -> 1
                }
            }
        }
        // dynamic corner toggle-back levels and ignored internal keys
        values["last_brightness"] = 55
        values["last_media"] = 0
        values["last_quiet"] = -1
        values["paused_until"] = 123L
        values["onboarded"] = true

        val json = Backup.snapshot(emptyList(), values, "1.1.2", "2026-01-01T00:00:00+0000")
        val parsed = Backup.parse(json)
        assertNotNull(parsed)
        assertTrue(parsed!!.glows.isEmpty())
        assertEquals("1.1.2", parsed.appVersion)
        assertEquals("2026-01-01T00:00:00+0000", parsed.created)
        val expected = values.filterKeys { it in Prefs.BACKUP_KEYS || it in CornerPrefs.BACKUP_KEYS || it.startsWith("last_") }
        assertEquals(expected, parsed.settings)
    }

    @Test
    fun acceptsValidSettings() {
        val parsed = Backup.parse(
            backup(
                glow("com.a", listOf("com.a")),
                settings = """{"wake_bri":10,"language":"sw","quiet_apps":["com.b"],"quiet_hours":true,"quiet_start":1320,"quiet_end":420,"priority_only":true}"""
            )
        )
        assertNotNull(parsed)
        assertEquals(10, parsed!!.settings["wake_bri"])
        assertEquals("sw", parsed.settings["language"])
        assertEquals(setOf("com.b"), parsed.settings["quiet_apps"])
        assertEquals(true, parsed.settings["quiet_hours"])
        assertEquals(1320, parsed.settings["quiet_start"])
        assertEquals(420, parsed.settings["quiet_end"])
        assertEquals(true, parsed.settings["priority_only"])
    }

    @Test
    fun parsesSavedDateAndAppVersion() {
        val text = """{"format":"glint-backup","version":1,"app":"1.4.0","created":"2026-01-02T03:04:05+0300","glows":[],"settings":{}}"""
        val parsed = Backup.parse(text)
        assertNotNull(parsed)
        assertEquals("1.4.0", parsed!!.appVersion)
        assertEquals("2026-01-02T03:04:05+0300", parsed.created)
        assertNotNull(Backup.savedAt(parsed.created))
        assertNull(Backup.savedAt("not a date"))
        assertNull(Backup.savedAt(null))
        // older files without metadata still restore, they just have nothing to show
        val old = Backup.parse(backup())!!
        assertNull(old.created)
        assertNull(old.appVersion)
    }
}
