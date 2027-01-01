package app.glint

import java.util.Calendar

/** Quiet hours and priority rules: when a glow may wake the screen or open its panel. */
object Rules {
    /** "Morning" everywhere in Glint: snoozing a message and quieting the glows. */
    const val MORNING_HOUR = 8

    /**
     * The next morning: today's if it hasn't come yet, otherwise tomorrow's. It starts at [weekday]
     * minutes after midnight, or at [weekend] on Saturdays and Sundays.
     */
    fun nextMorning(now: Long = System.currentTimeMillis(), weekday: Int = MORNING_HOUR * 60, weekend: Int = weekday): Long {
        fun on(add: Int) = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, add)
            val d = get(Calendar.DAY_OF_WEEK)
            val m = if (d == Calendar.SATURDAY || d == Calendar.SUNDAY) weekend else weekday
            set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return on(0).takeIf { it > now } ?: on(1)
    }

    /** The next morning at the times set in Quiet. */
    fun morning(now: Long = System.currentTimeMillis()): Long = nextMorning(now, Prefs.morning, Prefs.morningWeekend)

    const val DEFAULT_START = 22 * 60
    const val DEFAULT_END = 7 * 60

    /** Words that usually accompany a one-time code. */
    val OTP_KEYWORDS = listOf("code", "otp", "verify", "verification", "pin", "passcode", "msimbo")

    /** The keywords as whole words only, so "barcode", "shopping" or "spinning" don't count. */
    private val OTP_WORDS = Regex("\\b(?:codes?|otp|verify|verification|pin|passcode|msimbo)\\b")

    /** A plausible one-time code: 4-8 digits on their own (not part of a longer number). */
    val OTP_REGEX = Regex("""(?<!\d)\d{4,8}(?!\d)""")

    /** True when [text] names a code and carries one ("Your verification code is 123456"). */
    fun looksLikeOtp(text: String): Boolean {
        val lower = text.lowercase()
        if (!OTP_WORDS.containsMatchIn(lower)) return false
        return OTP_REGEX.containsMatchIn(lower)
    }

    fun inQuietHours(start: Int, end: Int, minute: Int): Boolean {
        val s = start.coerceIn(0, 1439)
        val e = end.coerceIn(0, 1439)
        val m = minute.coerceIn(0, 1439)
        if (s == e) return false
        return if (s < e) m in s until e else m >= s || m < e
    }

    fun minuteNow(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    fun quietNow(): Boolean {
        if (!Prefs.quietHours) return false
        val c = Calendar.getInstance()
        val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        QuietWeek.parse(Prefs.quietWeek)?.let { return QuietWeek.quiet(it, QuietWeek.today(), m) }
        return inQuietHours(Prefs.quietStart, Prefs.quietEnd, m)
    }

    /** The quiet parts of today, from midnight to midnight. */
    fun quietToday(): List<Pair<Int, Int>> {
        val week = QuietWeek.parse(Prefs.quietWeek)
            ?: List(7) { QuietWeek.Night(Prefs.quietStart, Prefs.quietEnd) }.takeIf { Prefs.quietStart != Prefs.quietEnd }
            ?: return emptyList()
        return QuietWeek.spans(week, QuietWeek.today())
    }

    fun wakeAllowed(g: Glow): Boolean =
        !quietNow() && (!Prefs.wakeOnlyPriority || g.priority)

    // ---------------------------------------------------------------- per-glow filters

    /**
     * What a glow accepts. [muted] words silence matching messages entirely; [skipOtp] drops
     * one-time-code messages; [starredOnly] allows only messages from starred contacts.
     */
    data class Filter(
        val starredOnly: Boolean = false,
        val skipOtp: Boolean = false,
        val muted: List<String> = emptyList()
    ) {
        val mutedLower: List<String> =
            muted.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val anyRule: Boolean get() = starredOnly || skipOtp || mutedLower.isNotEmpty()
    }

    /**
     * True when a notification may glow. [senders] are the unread message's sender names
     * (falling back to the title when the app doesn't name senders); [texts] are the titles
     * and message texts to check; [starred] holds lowercased contact names and digits-only
     * phone numbers of the user's starred contacts, or null when Glint can't read contacts:
     * then "starred only" steps aside instead of silently blocking everything.
     *
     * Muted words win over everything: a bank's marketing mail is silenced even if the
     * sender is starred.
     */
    fun allowed(
        f: Filter, senders: Set<String>, texts: List<String>, starred: Set<String>?
    ): Boolean = turnedAway(f, senders, texts, starred) == null

    /** Which rule turns a notification away, with the muted word if that was it; null when it may glow. */
    fun turnedAway(
        f: Filter, senders: Set<String>, texts: List<String>, starred: Set<String>?
    ): Pair<Why, String>? {
        if (!f.anyRule) return null
        for (t in texts) {
            val lower = t.lowercase()
            f.mutedLower.firstOrNull(lower::contains)?.let { return Why.WORD to it }
        }
        if (f.skipOtp && texts.any(::looksLikeOtp)) return Why.CODE to ""
        if (f.starredOnly && starred != null && senders.none { s ->
            val digits = s.filter(Char::isDigit)
            s.trim().lowercase() in starred || (digits.length >= 5 && digits in starred)
        }) return Why.NOT_STARRED to ""
        return null
    }

    /**
     * WhatsApp and some other apps title a group notification "Group (2 messages): ~ Sender" or
     * "Group: ~ Sender". Glint shows the sender beside each message already, so keep just the
     * group's name.
     */
    private val COUNT_SUFFIX = Regex("""\s*\(\d+\s+(?:new\s+)?messages?\)\s*(?::.*)?$""", RegexOption.IGNORE_CASE)
    private val SENDER_SUFFIX = Regex("""\s*:\s*~.*$""")

    fun cleanTitle(title: String): String =
        title.replace(COUNT_SUFFIX, "").replace(SENDER_SUFFIX, "").ifBlank { title }

    private val TITLE_SENDER = Regex(""":\s*~\s*(.+)$""")

    /** The sender WhatsApp put after "~" in a group title ("Group: ~ Tony"), or null. */
    fun titleSender(title: String): String? =
        TITLE_SENDER.find(title)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    private val MISSED_CALL = Regex(
        """^(?:\d+\s+|a\s+)?(?:""" +
            """(?:new\s+)?missed\s+(?:(?:voice|video|audio|group|whatsapp)\s+)*calls?(?:\s+(?:from|\().*)?|""" +
            """simu\s+(?:\d+\s+)?(?:ambayo\s+haikujibiwa|ambazo\s+hazikujibiwa|ambayo\s+hukujibu|ambazo\s+hukujibu|uliyokosa|ulizokosa|iliyokosa|zilizokosa).*|""" +
            """appels?\s+(?:(?:vocal|vocaux|vidéo)\s+)?manqués?.*|llamadas?\s+perdidas?.*|chamadas?\s+perdidas?.*|""" +
            """verpasste[r]?\s+(?:\w+)?anrufe?.*)$""", RegexOption.IGNORE_CASE)

    /**
     * True for a missed call: the app says so ([category], or a channel named for it), or the title
     * or text is nothing but "Missed voice call". A chat message that only mentions one never counts,
     * so pass [chat] when the notification carries a conversation.
     */
    fun isMissedCall(category: String?, channel: String?, title: String, text: String, chat: Boolean): Boolean {
        if (category == "missed_call") return true
        if (chat) return false
        val ch = channel?.lowercase().orEmpty()
        if ("missed" in ch && "call" in ch) return true
        return MISSED_CALL.matches(title.trim()) || MISSED_CALL.matches(text.trim())
    }

    /**
     * True while a call is coming in, not once it is answered or when it is going out. Newer phones
     * say so in [callType] (1 is incoming); on older ones a ringing call is the one that asks for the
     * whole screen, or arrives while the phone is in its ringing mode.
     */
    fun isRinging(category: String?, callType: Int, wantsFullScreen: Boolean, ringMode: Boolean): Boolean = when {
        callType == 1 -> true
        callType > 1 || category != "call" -> false
        else -> wantsFullScreen || ringMode
    }

    /** Shortens [s] to at most [max] characters, ending with "…" when cut. */
    fun shorten(s: String, max: Int): String =
        if (s.length <= max) s else s.take(max - 1).trimEnd() + "…"
}
