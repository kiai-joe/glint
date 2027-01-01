package app.glint

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CornersTest {
    private fun all(vararg json: String) = "[" + json.joinToString(",") + "]"

    @Test
    fun defaultsSurviveARoundTrip() {
        val text = JSONArray(Corners.IDS.map { Corners.Corner.defaults(it).toJson() }).toString()
        val back = Corners.parse(text)
        assertNotNull(back)
        assertEquals(4, back!!.size)
        assertEquals(Corners.Act.BRIGHTNESS, back[0].act)
        assertEquals("ruler", back[0].tap)
        assertEquals(Corners.Corner.defaults(Corners.BL).tools, back[2].tools)
    }

    @Test
    fun keepsContactsAndApps() {
        val c = Corners.Corner.defaults(Corners.BR).copy(
            act = Corners.Act.SPEED, apps = listOf("com.a", "com.b"),
            contacts = listOf(Corners.Contact("Amina", "+254700000000")), hold = "tool:code"
        )
        val back = Corners.parse(JSONArray(listOf(c.toJson())).toString())!!.single()
        assertEquals(c, back)
    }

    @Test
    fun refusesOutOfRangeValues() {
        assertNull(Corners.parse(all("""{"id":0,"act":"brightness","width":200}""")))
        assertNull(Corners.parse(all("""{"id":0,"act":"brightness","offset":0.9}""")))
        assertNull(Corners.parse(all("""{"id":7,"act":"brightness"}""")))
        assertNull(Corners.parse(all("""{"id":0,"act":"teleport"}""")))
    }

    @Test
    fun refusesUnknownToolsAndGestures() {
        assertNull(Corners.parse(all("""{"id":1,"act":"tools","tools":["flashlight","jetpack"]}""")))
        assertNull(Corners.parse(all("""{"id":1,"act":"media","tap":"tool:jetpack"}""")))
        assertNull(Corners.parse(all("""{"id":1,"act":"media","hold":"explode"}""")))
    }

    @Test
    fun refusesTheSameCornerTwice() {
        assertNull(Corners.parse(all("""{"id":1,"act":"media"}""", """{"id":1,"act":"ring"}""")))
    }

    @Test
    fun keepsRicherGestures() {
        val c = Corners.Corner.defaults(Corners.TR).copy(
            doubleTap = "act:apps", swipeUp = "tool:flashlight", swipeDown = "act:timer"
        )
        val back = Corners.parse(JSONArray(listOf(c.toJson())).toString())!!.single()
        assertEquals(c, back)
    }

    @Test
    fun refusesUnknownRicherGestures() {
        assertNull(Corners.parse(all("""{"id":1,"act":"media","doubleTap":"explode"}""")))
        assertNull(Corners.parse(all("""{"id":1,"act":"media","swipeUp":"act:teleport"}""")))
        assertNull(Corners.parse(all("""{"id":1,"act":"media","swipeDown":"tool:jetpack"}""")))
        assertNotNull(Corners.parse(all("""{"id":1,"act":"media","swipeUp":"act:apps"}""")))
    }

    @Test
    fun presetsSetUpTheWholePhone() {
        val current = Corners.IDS.map { Corners.Corner.defaults(it) }

        val right = Corners.preset(Corners.Preset.RIGHT, current)
        assertFalse(right[Corners.TL].enabled)
        assertTrue(right[Corners.TR].enabled)
        assertFalse(right[Corners.BL].enabled)
        assertTrue(right[Corners.BR].enabled)
        assertTrue(right[Corners.BR].inset >= 20)

        val left = Corners.preset(Corners.Preset.LEFT, current)
        assertTrue(left[Corners.TL].enabled)
        assertFalse(left[Corners.TR].enabled)
        assertTrue(left[Corners.BL].enabled)
        assertFalse(left[Corners.BR].enabled)

        val safe = Corners.preset(Corners.Preset.BACK_SAFE, current)
        assertTrue(safe.all { it.enabled })
        assertTrue(safe.all { it.inset >= 24 })

        val music = Corners.preset(Corners.Preset.MUSIC, current)
        assertEquals(Corners.Act.TOOLS, music[Corners.BR].act)
        assertTrue(music[Corners.BR].tools.containsAll(listOf("play", "next", "prev", "sound")))
        assertEquals("tool:play", music[Corners.BR].hold)

        val minimal = Corners.preset(Corners.Preset.MINIMAL, current)
        assertTrue(minimal[Corners.TL].enabled)
        assertFalse(minimal[Corners.TR].enabled)
        assertFalse(minimal[Corners.BL].enabled)
        assertFalse(minimal[Corners.BR].enabled)
        assertEquals(0.08f, minimal[Corners.TL].length, 0.0001f)
    }

    @Test
    fun presetsKeepPickedAppsAndContacts() {
        val contact = Corners.Contact("Amina", "+254700000000")
        val current = Corners.IDS.map { Corners.Corner.defaults(it) }.toMutableList()
        current[Corners.TL] = current[Corners.TL].copy(act = Corners.Act.SPEED, contacts = listOf(contact))
        current[Corners.TR] = current[Corners.TR].copy(act = Corners.Act.APPS, apps = listOf("com.a"))
        current[Corners.BR] = current[Corners.BR].copy(act = Corners.Act.APPS, apps = listOf("com.b"))

        val right = Corners.preset(Corners.Preset.RIGHT, current)
        assertEquals(listOf(contact), right[Corners.TL].contacts)
        assertEquals(listOf("com.a"), right[Corners.TR].apps)
        assertEquals(listOf("com.b"), right[Corners.BR].apps)
        assertEquals(Corners.Act.APPS, right[Corners.BR].act)
        assertTrue(right[Corners.BR].enabled)

        val safe = Corners.preset(Corners.Preset.BACK_SAFE, current)
        assertEquals(listOf(contact), safe[Corners.TL].contacts)
        assertEquals(listOf("com.a"), safe[Corners.TR].apps)
        assertEquals(listOf("com.b"), safe[Corners.BR].apps)
        assertEquals(Corners.Act.SPEED, safe[Corners.TL].act)
    }

    @Test
    fun gestureChoicesCoverOtherActionsAndTools() {
        val c = Corners.Corner.defaults(Corners.TR)
        val choices = Corners.gestureChoices(c)
        assertTrue(choices.containsAll(listOf("none", "ruler", "toggle", "act:apps", "act:timer", "tool:flashlight")))
        assertFalse(choices.contains("act:media"))
        assertEquals("Shows the picker. Drag to choose, lift to open.", Corners.gestureSub("act:apps", c))
        assertEquals("Open App launcher", Corners.gestureTitle("act:apps"))
    }

    @Test
    fun nextInsetClimbsInStepsToTheCap() {
        assertEquals(16, Corners.nextInset(0))
        assertEquals(24, Corners.nextInset(16))
        assertEquals(60, Corners.nextInset(56))
        assertEquals(60, Corners.nextInset(60))
    }

    @Test
    fun spotsOverlappingCorners() {
        val top = Corners.Corner.defaults(Corners.TL).copy(offset = 0.10f, length = 0.10f, inset = 0)
        val bottom = Corners.Corner.defaults(Corners.BL).copy(offset = 0.84f, length = 0.10f, inset = 0, enabled = true)
        assertEquals(listOf(top to bottom), Corners.overlapPairs(listOf(top, bottom)))
        // pulled away from the edge they no longer share a touch area
        val moved = bottom.copy(inset = 20)
        assertTrue(Corners.overlapPairs(listOf(top, moved)).isEmpty())
        // opposite sides never overlap
        val other = top.copy(id = Corners.TR, offset = 0.10f, length = 0.10f)
        assertTrue(Corners.overlapPairs(listOf(top, other)).isEmpty())
    }

    @Test
    fun backupRefusesBrokenCorners() {
        val glow = """{"id":"com.a","label":"App","pkgs":["com.a"],"edge":1,"position":0.2,"length":0.2,"thickness":5,"bloom":22,"animation":"Breathe"}"""
        fun backup(settings: String) = """{"format":"glint-backup","glows":[$glow],"settings":$settings}"""
        val good = JSONArray(Corners.IDS.map { Corners.Corner.defaults(it).toJson() }).toString()
        assertNotNull(Backup.parse(backup(org.json.JSONObject().put("corners", good).put("corners_on", true).toString())))
        assertNull(Backup.parse(backup("""{"corners":"[{\"id\":0,\"act\":\"teleport\"}]"}""")))
        assertNull(Backup.parse(backup("""{"hint_color":9}""")))
    }

    @Test
    fun bulkLayoutToolsKeepPickedData() {
        val base = Corners.IDS.map { Corners.Corner.defaults(it) }
        val custom = base.map { c -> if (c.id == Corners.TL) c.copy(act = Corners.Act.PROFILE, apps = listOf("com.a")) else c }
        val mirrored = Corners.mirror(custom)
        assertEquals(custom[Corners.TL], mirrored[Corners.TR].copy(id = Corners.TL))
        assertEquals(custom[Corners.TR], mirrored[Corners.TL].copy(id = Corners.TR))
        val copied = Corners.copyTo(custom, Corners.TL, setOf(Corners.BR))
        assertEquals(Corners.Act.PROFILE, copied[Corners.BR].act)
        assertEquals(listOf("com.a"), copied[Corners.BR].apps)
        assertEquals(custom[Corners.TL].act, Corners.mirror(Corners.mirror(custom))[Corners.TL].act)
    }

    @Test
    fun rulerStopsValidateStrictly() {
        assertTrue(Corners.validStops("30,60,120", Corners.TIMEOUT_OPTIONS))
        assertFalse(Corners.validStops("30,30", Corners.TIMEOUT_OPTIONS))
        assertFalse(Corners.validStops("30,", Corners.TIMEOUT_OPTIONS))
        assertFalse(Corners.validStops("7", Corners.TIMEOUT_OPTIONS))
        assertEquals(listOf(30, 60), Corners.stops("60,30", Corners.TIMEOUT_OPTIONS, Corners.DEFAULT_TIMEOUT_STOPS))
        assertEquals(Corners.DEFAULT_TIMEOUT_STOPS, Corners.stops("junk", Corners.TIMEOUT_OPTIONS, Corners.DEFAULT_TIMEOUT_STOPS))
        assertEquals("30,60", Corners.stopsText(listOf(30, 60)))
    }

    @Test
    fun profilesAndPairsRoundTripAndRejectBadInput() {
        val profile = Corners.AppProfile("com.camera", mapOf(Corners.TR to Corners.Act.TOOLS))
        val back = Corners.parseProfiles(Corners.profilesJson(listOf(profile)))!!.single()
        assertEquals(profile, back)
        assertNull(Corners.parseProfiles("""[{"pkg":"com.camera","acts":{"1":"nope"}}]"""))
        assertNull(Corners.parseProfiles("""[{"pkg":"com.camera","acts":{"9":"media"}}]"""))
        assertNull(Corners.parseProfiles("""[{"pkg":"com.camera","acts":{}}]"""))
        assertNull(Corners.parseProfiles("""[{"pkg":"com.a","acts":{"0":"media"}},{"pkg":"com.a","acts":{"1":"media"}}]"""))
        val pair = Corners.AppPair("com.a", "com.b")
        assertEquals(listOf(pair), Corners.parsePairs(Corners.pairsJson(listOf(pair))))
        assertNull(Corners.parsePairs("""[{"first":"com.a","second":"com.a"}]"""))
        assertNull(Corners.parsePairs("""[{"first":"com.a","second":"com.b"},{"first":"com.b","second":"com.a"}]"""))
    }

    @Test
    fun newToolsAndQuickProfileSurviveRoundTrip() {
        val c = Corners.Corner.defaults(Corners.TR).copy(
            act = Corners.Act.PROFILE,
            tools = listOf("mute", "volume_preset", "mobile_data", "screen_off", "power_menu", "screenshot", "shade", "open_glint", "camera"),
            doubleTap = "tool:screenshot"
        )
        val back = Corners.parse(JSONArray(listOf(c.toJson())).toString())!!.single()
        assertEquals(c.tools, back.tools)
        assertEquals(c.act, back.act)
        assertEquals(c.doubleTap, back.doubleTap)
        assertNotNull(Corners.Tool.of("screen_off"))
        assertNotNull(Corners.Tool.of("camera"))
    }

    @Test
    fun recentAppsGoByWhenEachWasLastUsed() {
        val day = listOf("mail", "maps", "chat", "launcher", "mail")
        assertEquals(listOf("mail", "chat", "maps"), Corners.lastUsed(day, 5) { it != "launcher" })
        assertEquals(listOf("mail", "chat"), Corners.lastUsed(day, 2) { it != "launcher" })
    }
}
