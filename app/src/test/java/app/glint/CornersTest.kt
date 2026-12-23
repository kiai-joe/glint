package app.glint

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun backupRefusesBrokenCorners() {
        val glow = """{"id":"com.a","label":"App","pkgs":["com.a"],"edge":1,"position":0.2,"length":0.2,"thickness":5,"bloom":22,"animation":"Breathe"}"""
        fun backup(settings: String) = """{"format":"glint-backup","glows":[$glow],"settings":$settings}"""
        val good = JSONArray(Corners.IDS.map { Corners.Corner.defaults(it).toJson() }).toString()
        assertNotNull(Backup.parse(backup(org.json.JSONObject().put("corners", good).put("corners_on", true).toString())))
        assertNull(Backup.parse(backup("""{"corners":"[{\"id\":0,\"act\":\"teleport\"}]"}""")))
        assertNull(Backup.parse(backup("""{"hint_color":9}""")))
    }
}
