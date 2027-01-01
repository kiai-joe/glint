package app.glint

/** Finds a setting by its name, or by a word people might use for it. */
object SettingsSearch {
    /**
     * @param page the settings page it is on; "glow:0" to "glow:2" for a tab of each glow's own page
     * @param words other words to find it by
     */
    data class Entry(val title: String, val page: String, val words: String = "")

    val INDEX = listOf(
        Entry("Open a glow by", "opening", "tap swipe gesture touch"),
        Entry("When a message arrives", "opening", "panel automatic pop"),
        Entry("Clear the glow", "opening", "read after dismiss"),
        Entry("From the notification shade too", "opening", "remove dismiss clear"),
        Entry("Double-tap to clear", "opening", "dismiss gesture"),
        Entry("Settle down after", "show", "calm still stop moving animation battery"),
        Entry("Remind me", "show", "reminder unread again pulse"),
        Entry("Show how many", "show", "count number pieces messages"),
        Entry("Missed calls stand out", "show", "phone red heartbeat"),
        Entry("Ringing phone", "show", "incoming call caller"),
        Entry("Progress", "show", "download delivery timer upload"),
        Entry("Charging", "show", "battery plug percent level"),
        Entry("Low battery", "show", "15 percent warning"),
        Entry("Fully charged", "show", "battery full 100"),
        Entry("Follow the screen's curve", "look", "corner round bend"),
        Entry("Follow the light around you", "look", "brightness sensor sun dark adaptive"),
        Entry("Quiet hours", "quiet", "night sleep bedtime do not disturb"),
        Entry("Different times each day", "quiet", "weekend saturday sunday"),
        Entry("Weekday mornings", "quiet", "until morning snooze time"),
        Entry("Weekend mornings", "quiet", "until morning snooze time saturday sunday"),
        Entry("While you use certain apps", "quiet", "video games youtube hold"),
        Entry("Dim glows at night", "quiet", "brightness dark softer"),
        Entry("Only priority glows wake the screen", "quiet", "important"),
        Entry("Show glows over the lock screen", "lock", "accessibility service"),
        Entry("Glow on the lock screen", "lock", "locked"),
        Entry("Wake for new notifications", "lock", "screen on turn"),
        Entry("Show the clock", "lock", "time"),
        Entry("Background reliability", "battery", "stopped killed optimisation restricted"),
        Entry("Battery saver", "battery", "power steady"),
        Entry("Keep glows on their edge", "battery", "rotate landscape sideways"),
        Entry("Keep a history", "history", "log past messages"),
        Entry("What didn't glow", "history", "missing why dark not working"),
        Entry("Back up to a file", "backup", "export save"),
        Entry("Restore from a file", "backup", "import bring back"),
        Entry("Weekly backup", "backup", "automatic auto folder"),
        Entry("Save diagnostic log", "diagnostics", "problem report bug"),
        Entry("Theme", "access", "dark light mode appearance"),
        Entry("Text size", "access", "font bigger"),
        Entry("Higher contrast", "access", "readable"),
        Entry("Reduce motion", "access", "animation still steady"),
        Entry("Easier to tap glows", "access", "touch area wider"),
        Entry("Announce glows", "access", "talkback screen reader speak"),
        Entry("Strength", "access", "vibration haptic"),
        Entry("Reply templates", "templates", "quick replies canned"),
        Entry("Modes", "modes", "work home sleep profile"),
        Entry("Status & permissions", "status", "allow access notification overlay"),
        Entry("Language", "language", "swahili kiswahili english"),
        Entry("Walkthrough", "tour", "help tutorial how"),
        Entry("Colour", "glow:0", "color any picker icon"),
        Entry("Animation", "glow:0", "speed intensity comet pulse breathe"),
        Entry("People", "glow:0", "person contact colour someone"),
        Entry("Shape", "glow:0", "length thickness bloom position size"),
        Entry("Only at certain times", "glow:1", "schedule hours days work"),
        Entry("Snooze this glow", "glow:1", "later wait"),
        Entry("Priority glow", "glow:1", "important wake"),
        Entry("Starred contacts only", "glow:2", "favourites filter"),
        Entry("Skip codes & verification", "glow:2", "otp filter"),
        Entry("Muted words", "glow:2", "block filter spam promo"),
        Entry("Muted chats", "glow:2", "group whatsapp silence mute")
    )

    /** What matches every word of [query], names before other words, in the order of the pages. */
    fun find(query: String, translate: (String) -> String = { it }): List<Entry> {
        val parts = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        fun score(e: Entry): Int {
            val name = (translate(e.title) + " " + e.title).lowercase()
            val all = name + " " + e.words
            return when {
                parts.all { name.contains(it) } -> 2
                // other words only from their start, so "art" doesn't find "restart"
                parts.all { p -> name.contains(p) || all.split(' ').any { it.startsWith(p) } } -> 1
                else -> 0
            }
        }
        return INDEX.map { it to score(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    }
}
