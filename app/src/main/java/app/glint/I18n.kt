package app.glint

import java.util.Locale

/**
 * Glint speaks English and Kiswahili. Text is written in English in the code and looked up here;
 * anything without a Swahili entry simply stays in English.
 * Language follows the phone unless the user picks one in Glint.
 */
object L {
    const val SYSTEM = "system"
    const val EN = "en"
    const val SW = "sw"

    val sw: Boolean
        get() = when (Prefs.language) {
            SW -> true
            EN -> false
            else -> Locale.getDefault().language == "sw"
        }

    fun locale(): Locale = when {
        sw -> Locale.forLanguageTag("sw-KE")
        Prefs.language == EN -> Locale.ENGLISH
        else -> Locale.getDefault()
    }
}

/** Translates a piece of English UI text. */
fun tr(s: String): String = if (L.sw) SW[s] ?: s else s

/** Translates a format string, then fills it in (e.g. trf("Apps · %d", 3)). */
fun trf(fmt: String, vararg args: Any?): String = String.format(L.locale(), tr(fmt), *args)

private val SW: Map<String, String> = mapOf(
    // ---- brand & home
    "A glint\nat the edge." to "Mng'ao\nukingoni.",
    "glint" to "Mng'ao",
    "Give each app its own sliver of the screen edge. When it has something for you, that sliver lights up. Swipe it in to read." to
        "Ipe kila programu kipande chake cha ukingo wa skrini. Ikiwa na jambo kwako, kipande hicho kinawaka. Kitelezeshe ndani usome.",
    "Ready" to "Tayari",
    "Set up" to "Weka",
    "Connecting…" to "Inaunganisha…",
    "Apps" to "Programu",
    "Apps · %d" to "Programu · %d",
    "Add" to "Ongeza",
    "Nothing here yet. Add an app, then give it a colour and a spot on the edge." to
        "Bado hakuna kitu. Ongeza programu, kisha uipe rangi na nafasi kwenye ukingo.",
    "Add an app" to "Ongeza programu",
    "New group" to "Kikundi kipya",
    "Social, Work… several apps, one glow." to "Kijamii, Kazi… programu kadhaa, mwanga mmoja.",
    "%1\$s · %2\$s · %3\$d%%" to "%1\$s · %2\$s · %3\$d%%",
    "%1\$d apps · %2\$s · %3\$s" to "Programu %1\$d · %2\$s · %3\$s",

    // ---- notifications card
    "Notifications" to "Arifa",
    "Tap to open" to "Gusa kufungua",
    "A tap on the glow opens it." to "Ukigusa mwanga, unafunguka.",
    "Taps on the glow are ignored, so typing near the edge never opens it by accident." to
        "Kugusa mwanga hakufanyi kitu, ili kuandika karibu na ukingo kusiufungue kwa bahati mbaya.",
    "Swipe to open" to "Telezesha kufungua",
    "Swipe the glow inward to open it." to "Telezesha mwanga kuelekea ndani ili kuufungua.",
    "Swiping the glow does nothing. Use tap to open instead." to "Kutelezesha mwanga hakufanyi kitu. Tumia kugusa badala yake.",
    "Open on arrival" to "Fungua ikifika",
    "A new notification opens its panel straight away." to "Arifa mpya inafungua paneli yake papo hapo.",
    "A new notification only glows. Open it when you're ready to read." to "Arifa mpya inawaka tu. Ifungue ukiwa tayari kusoma.",
    "Clear after reading" to "Futa baada ya kusoma",
    "Once you've opened a panel, what you saw is cleared." to "Ukishafungua paneli, ulichokiona kinafutwa.",
    "Messages stay until you clear them, or read them in their own app." to
        "Ujumbe unabaki hadi uufute, au uusome kwenye programu yake.",
    "Clear from the notification shade too" to "Futa pia kwenye paneli ya arifa",
    "Messages you reply to, open or clear in Glint also leave the notification shade." to
        "Ujumbe unaojibu, unaofungua au unaofuta kwenye Glint unaondoka pia kwenye paneli ya arifa.",
    "The notification shade keeps its own copy until you clear it there." to
        "Paneli ya arifa inabaki na nakala yake hadi uifute huko.",
    "Quiet while using" to "Kimya ukitumia",
    "Watching or playing? Pick apps where glows wait until you leave." to
        "Unatazama au unacheza? Chagua programu ambazo mwanga utasubiri hadi uondoke.",
    "Needs usage access to work. Tap to allow it." to "Inahitaji ruhusa ya matumizi. Gusa kuiruhusu.",
    "%d app" to "Programu %d",
    "%d apps" to "Programu %d",
    "%d glow is waiting until you leave." to "Mwanga %d unasubiri hadi uondoke.",
    "%d glows are waiting until you leave." to "Mianga %d inasubiri hadi uondoke.",
    "Glow in the way? Press and hold it, then slide it along the edge. It stays where you leave it. Pull an open panel further in and it becomes a bubble you can park anywhere; drop the bubble back on its edge to dock it again." to
        "Mwanga unakuzuia? Ubonyeze na ushikilie, kisha uutelezeshe kando ya ukingo. Unabaki pale unapouacha. Vuta paneli iliyo wazi zaidi ndani nayo inakuwa kiputo unachoweza kuweka popote; rudisha kiputo kwenye ukingo wake ili kukiegesha tena.",

    // ---- lock screen card
    "Lock screen & screen off" to "Skrini ya kufunga na skrini ikizimwa",
    "Glint shows its own dark screen with the time and your glows. Tap a glow to read it, tap anywhere else to close." to
        "Glint inaonyesha skrini yake nyeusi yenye saa na mianga yako. Gusa mwanga uusome, gusa mahali pengine kufunga.",
    "Glow on the lock screen" to "Mwanga kwenye skrini ya kufunga",
    "Whenever the screen is on and locked while a glow is lit." to "Kila skrini ikiwa imewashwa na imefungwa huku mwanga ukiwaka.",
    "Wake for new notifications" to "Washa skrini kwa arifa mpya",
    "If the screen is off, it lights up dimly for a moment. Stays dark in a pocket." to
        "Skrini ikiwa imezimwa, inawaka kwa ufifi kwa muda mfupi. Inabaki giza ikiwa mfukoni.",
    "Brightness" to "Mwangaza",
    "Stay on for" to "Ibaki imewashwa kwa",
    "Show the clock" to "Onyesha saa",

    // ---- battery & screen
    "Battery & screen" to "Betri na skrini",
    "Background reliability" to "Uthabiti wa chinichini",
    "Battery optimisation is off. Android is not holding Glint back." to
        "Uboreshaji wa betri umezimwa. Android haizuii Glint.",
    "Battery optimisation may pause glows in the background." to
        "Uboreshaji wa betri unaweza kusimamisha mianga chinichini.",
    "Android has restricted Glint in the background. Open App info and allow unrestricted battery use." to
        "Android imezuia Glint kufanya kazi chinichini. Fungua maelezo ya programu na ruhusu matumizi ya betri bila kizuizi.",
    "Open" to "Fungua",
    "Battery saver" to "Kiokoa betri",
    "Below 15% battery, or in power-saving mode, glows stop animating and show a steady line." to
        "Betri ikiwa chini ya 15%, au ukiwa kwenye hali ya kuokoa nishati, mianga inaacha kucheza na kuonyesha mstari tulivu.",
    "Glows always animate, whatever the battery level." to "Mianga inacheza kila wakati, bila kujali kiwango cha betri.",
    "Keep glows on their edge" to "Mianga ibaki kwenye ukingo wake",
    "Turn the phone sideways and each glow stays on the same physical edge of the phone." to
        "Ukigeuza simu upande, kila mwanga unabaki kwenye ukingo uleule wa simu.",
    "Glows stick to the same side of the screen, whichever way the phone is turned." to
        "Mianga inabaki upande uleule wa skrini, hata simu ikigeuzwa vipi.",

    // ---- backup
    "Backup" to "Nakala rudufu",
    "Back up to a file" to "Hifadhi nakala kwenye faili",
    "Saves your glows, groups and settings to a file you choose. Nothing is uploaded." to
        "Inahifadhi mianga, vikundi na mipangilio yako kwenye faili unayochagua. Hakuna kinachopakiwa mtandaoni.",
    "Restore from a file" to "Rejesha kutoka kwenye faili",
    "Brings back a backup, on this phone or a new one. Replaces your current setup." to
        "Inarejesha nakala, kwenye simu hii au mpya. Inachukua nafasi ya mipangilio yako ya sasa.",
    "Restore a backup?" to "Urejeshe nakala?",
    "Your current glows, groups and settings will be replaced by the ones in the file." to
        "Mianga, vikundi na mipangilio yako ya sasa itabadilishwa na iliyo kwenye faili.",
    "Choose file" to "Chagua faili",
    "Cancel" to "Ghairi",
    "Backup saved" to "Nakala imehifadhiwa",
    "Couldn't save the backup" to "Imeshindwa kuhifadhi nakala",
    "That file isn't a Glint backup" to "Faili hiyo si nakala ya Glint",
    "Restored %d glows" to "Mianga %d imerejeshwa",
    "Restored %1\$d glows. %2\$d of their apps aren't on this phone yet." to
        "Mianga %1\$d imerejeshwa. Programu %2\$d kati ya hizo bado hazipo kwenye simu hii.",

    // ---- about / language
    "Free, all of it" to "Bure, yote",
    "Every feature is open. No trial, no ads, no accounts, and no internet permission. Notifications never leave your phone." to
        "Kila kipengele kiko wazi. Hakuna majaribio, matangazo, akaunti wala ruhusa ya intaneti. Arifa haziondoki kwenye simu yako.",
    "Permissions" to "Ruhusa",
    "Notification access, drawing over apps, battery, lock screen." to "Ufikiaji wa arifa, kuchora juu ya programu, betri, skrini ya kufunga.",
    "Language" to "Lugha",
    "System" to "Lugha ya simu",
    "English" to "English",
    "Kiswahili" to "Kiswahili",
    "Glint %s" to "Glint %s",

    // ---- glow names and edges
    "Breathe" to "Pumzi", "Aurora" to "Aurora", "Comet" to "Kimondo", "Pulse" to "Mapigo",
    "Ember" to "Kaa la moto", "Neon" to "Neon", "Wave" to "Wimbi", "Heartbeat" to "Moyo",
    "Scanner" to "Skana", "Prism" to "Upinde", "Sparkle" to "Kumeta", "Candle" to "Mshumaa",
    "Tide" to "Maji kujaa", "Ripple" to "Mawimbi",
    "A slow, steady swell, like something sleeping." to "Kujaa polepole na kwa utulivu, kama kitu kilicholala.",
    "Neighbouring hues drift and blend into each other." to "Rangi jirani zinaelea na kuchanganyika.",
    "A bright head sweeps along the strip with a soft tail." to "Kichwa angavu kinapita kando ya kipande kikiwa na mkia laini.",
    "Short beats that ripple out from the middle." to "Mapigo mafupi yanayoenea kutoka katikati.",
    "Warm sparks that flicker and never quite settle." to "Cheche za joto zinazomeremeta bila kutulia kabisa.",
    "A crisp, bright tube that hums and, now and then, stutters." to "Mrija angavu unaovuma na, mara kwa mara, kusita.",
    "Soft bands of light rolling down the edge." to "Mikanda laini ya mwanga ikiteremka kando ya ukingo.",
    "A double beat, lub-dub, then a pause." to "Mapigo mawili, dub-dub, kisha kituo.",
    "A bright point glides back and forth along the edge." to "Nukta angavu inateleza mbele na nyuma kando ya ukingo.",
    "The whole spectrum slides slowly along the strip." to "Rangi zote za upinde zinateleza polepole kando ya kipande.",
    "Tiny points of light twinkle in and out." to "Vinukta vidogo vya mwanga vinameta na kuzima.",
    "A warm, organic flicker that never repeats." to "Mwako wa joto wa asili usiojirudia.",
    "Light fills the strip and drains away, like water." to "Mwanga unajaza kipande na kupungua, kama maji.",
    "Rings of light keep spreading out from the centre." to "Duara za mwanga zinaendelea kuenea kutoka katikati.",
    "Left" to "Kushoto", "Right" to "Kulia", "Top" to "Juu", "Bottom" to "Chini",
    "left edge" to "ukingo wa kushoto", "right edge" to "ukingo wa kulia",
    "top edge" to "ukingo wa juu", "bottom edge" to "ukingo wa chini",
    "Crimson" to "Damu", "Rose" to "Waridi", "Coral" to "Matumbawe", "Amber" to "Kaharabu",
    "Lemon" to "Limau", "Lime" to "Ndimu", "Mint" to "Nanaa", "Teal" to "Kijani-bahari",
    "Sky" to "Anga", "Blue" to "Buluu", "Violet" to "Urujuani", "Pearl" to "Lulu",

    // ---- edit screen
    "Remove" to "Ondoa",
    "Drag the glow on the phone, or tap another edge." to "Buruta mwanga kwenye simu, au gusa ukingo mwingine.",
    "Apps in this group" to "Programu za kikundi hiki",
    "Edit" to "Hariri",
    "Edge" to "Ukingo",
    "Colour" to "Rangi",
    "Animation" to "Mchezo wa mwanga",
    "Shape" to "Umbo",
    "Position" to "Nafasi",
    "Length" to "Urefu",
    "Thickness" to "Unene",
    "Bloom" to "Mng'ao",
    "Only on the edge" to "Ukingoni pekee",
    "These apps" to "Programu hizi",
    "%s may still pop a banner at the top. That's Android's decision, not Glint's. To keep just the glow, open the notification settings and switch off pop-ups (on Samsung: \"Show as pop-up\"), or set it to Silent. Glint still receives silent notifications." to
        "%s bado inaweza kuonyesha bango juu. Huo ni uamuzi wa Android, si wa Glint. Ili ubaki na mwanga tu, fungua mipangilio ya arifa na uzime madirisha ibukizi (kwenye Samsung: \"Show as pop-up\"), au uiweke Kimya. Glint bado inapokea arifa za kimya.",
    "Open notification settings" to "Fungua mipangilio ya arifa",
    "Its categories show up here once it has sent something." to "Aina zake zinaonekana hapa ikishatuma kitu.",
    "Try it on this phone" to "Ijaribu kwenye simu hii",
    "Done" to "Imekamilika",
    "Remove %s?" to "Uondoe %s?",
    "The group and its glow go away. The apps themselves stay on your phone." to
        "Kikundi na mwanga wake vinaondoka. Programu zenyewe zinabaki kwenye simu yako.",
    "Its glow goes away. You can add it again any time." to "Mwanga wake unaondoka. Unaweza kuiongeza tena wakati wowote.",
    "Keep" to "Iache",
    "This is how %s will glow. Swipe this row away to clear it." to "Hivi ndivyo %s itakavyowaka. Telezesha mstari huu kuufuta.",

    // ---- panel
    "Nothing new" to "Hakuna jipya",
    "%d new · tap to open, swipe to clear" to "Mpya %d · gusa kufungua, telezesha kufuta",
    "Close" to "Funga",
    "Nothing waiting here." to "Hakuna kinachosubiri hapa.",
    "Clear all" to "Futa zote",
    "Open link" to "Fungua kiungo",
    "Open %s" to "Fungua %s",
    "+%d earlier message" to "+%d ujumbe wa awali",
    "+%d earlier messages" to "+%d jumbe za awali",
    "Reply" to "Jibu",
    "Mark read" to "Imesomwa",
    "Reply to %s" to "Mjibu %s",
    "Send" to "Tuma",
    "Marked as read" to "Imewekwa kama imesomwa",
    "Couldn't mark it as read. Tap the message to open the app." to "Imeshindwa kuweka kama imesomwa. Gusa ujumbe kufungua programu.",
    "Sent: %s" to "Imetumwa: %s",
    "Couldn't send. Tap the message to reply in the app." to "Imeshindwa kutuma. Gusa ujumbe ujibu kwenye programu.",
    "Photo" to "Picha",
    "now" to "sasa",
    "%d min" to "dk %d",
    "%d h" to "saa %d",
    "%d d" to "siku %d",

    // ---- lock screen
    "Tap a glow to unlock and read it · tap anywhere else to close" to "Gusa mwanga ufungue simu na uusome · gusa mahali pengine kufunga",
    "Lock screen glow" to "Mwanga wa skrini ya kufunga",
    "Lets Glint show its dark screen with your glows over the lock screen. Silent." to
        "Inaruhusu Glint ionyeshe skrini yake nyeusi yenye mianga yako juu ya skrini ya kufunga. Kimya.",
    "A glow is waiting" to "Mwanga unasubiri",

    // ---- permissions
    "Two permissions.\nThat's all." to "Ruhusa mbili.\nBasi.",
    "Glint lights a sliver of the screen edge for the apps you pick, and lets you peek at what arrived without leaving what you're doing. Nothing is sent anywhere." to
        "Glint inawasha kipande cha ukingo wa skrini kwa programu unazochagua, na inakuruhusu kuchungulia kilichofika bila kuacha unachofanya. Hakuna kinachotumwa popote.",
    "Enter Glint" to "Ingia Glint",
    "Allow the first two to continue" to "Ruhusu mbili za kwanza ili kuendelea",
    "Allow" to "Ruhusu",
    "Notification access" to "Ufikiaji wa arifa",
    "So Glint can tell which app just spoke up. It only reads the apps you add." to
        "Ili Glint ijue ni programu ipi imetoa arifa. Inasoma tu programu unazoongeza.",
    "Draw over other apps" to "Chora juu ya programu nyingine",
    "The glow sits on the very edge while the screen is on, without covering anything." to
        "Mwanga unakaa ukingoni kabisa skrini ikiwa imewashwa, bila kufunika chochote.",
    "Battery, optional" to "Betri, si lazima",
    "Battery optimisation is already off for Glint." to "Uboreshaji wa betri tayari umezimwa kwa Glint.",
    "Some phones put background apps to sleep. Turning this off keeps glows on time." to
        "Simu nyingine huzilaza programu zinazofanya kazi chinichini. Kuzima hili kunafanya mianga ifike kwa wakati.",
    "Lock screen, optional" to "Skrini ya kufunga, si lazima",
    "Glint can show its dark screen with your glows over the lock screen." to
        "Glint inaweza kuonyesha skrini yake nyeusi yenye mianga yako juu ya skrini ya kufunga.",
    "Needed for the lock screen glow and for waking the screen. Glint posts a silent notification only to get past the lock screen." to
        "Inahitajika kwa mwanga wa skrini ya kufunga na kuwasha skrini. Glint inatuma arifa ya kimya ili tu kupita skrini ya kufunga.",

    // ---- picker, groups, quiet
    "Choose an app" to "Chagua programu",
    "Search apps" to "Tafuta programu",
    "All apps" to "Programu zote",
    "Loading apps…" to "Inapakia programu…",
    "In %s" to "Kwenye %s",
    "Already glowing" to "Tayari inawaka",
    "Social" to "Kijamii", "Messaging" to "Ujumbe", "Work" to "Kazi", "Family" to "Familia",
    "News" to "Habari", "Shop" to "Ununuzi",
    "Edit group" to "Hariri kikundi",
    "Several apps share one glow and one panel." to "Programu kadhaa zinashiriki mwanga mmoja na paneli moja.",
    "Name" to "Jina",
    "Create group" to "Unda kikundi",
    "Save group" to "Hifadhi kikundi",
    "In %s, moves here" to "Kwenye %s, inahamia hapa",
    "Has its own glow, moves here" to "Ina mwanga wake, inahamia hapa",
    "While one of these apps is on screen, glows wait. Anything that arrives in the meantime lights up as soon as you leave it." to
        "Moja ya programu hizi ikiwa kwenye skrini, mianga inasubiri. Chochote kitakachofika wakati huo kitawaka mara tu utakapoiacha.",
    "Usage access" to "Ruhusa ya matumizi",
    "Suggested" to "Zinazopendekezwa",
    "Usage access is on" to "Ruhusa ya matumizi imewashwa",
    "Glint can tell which app is in front. That's all it checks, and it stays on your phone." to
        "Glint inaweza kujua ni programu ipi iko mbele. Hicho tu ndicho inachoangalia, na kinabaki kwenye simu yako.",
    "Allow usage access" to "Ruhusu matumizi",
    "Android only tells Glint which app is open if this is switched on. Glint checks that and nothing else, and it never leaves your phone." to
        "Android inaiambia Glint programu iliyo wazi tu hili likiwa limewashwa. Glint inaangalia hilo pekee, na halitoki kwenye simu yako.",
    "Open settings" to "Fungua mipangilio",
    "No video or game apps found. Pick any app below." to "Hakuna programu za video au michezo. Chagua yoyote hapa chini.",
    "Back" to "Rudi",

    // ---- walkthrough
    "Skip" to "Ruka",
    "Next" to "Endelea",
    "Get started" to "Anza",
    "Walkthrough" to "Mwongozo",
    "A quick tour of what Glint can do." to "Ziara fupi ya kile Glint inaweza kufanya.",
    "A glint at the edge." to "Mng'ao ukingoni.",
    "Glint lights a thin sliver of your screen edge when an app you care about has something new. No banners, no sounds: just light." to
        "Glint inawasha kipande chembamba cha ukingo wa skrini yako programu unayoijali ikiwa na jipya. Hakuna mabango, hakuna sauti: mwanga tu.",
    "Every app, its own light." to "Kila programu, mwanga wake.",
    "Give each app a colour, an edge and an effect, so you know who it is before you look. Put several apps in a group to share one glow." to
        "Ipe kila programu rangi, ukingo na mchezo wa mwanga, ili ujue ni nani kabla hujatazama. Weka programu kadhaa kwenye kikundi zishiriki mwanga mmoja.",
    "Swipe in to read. Reply right there." to "Telezesha ndani usome. Jibu papo hapo.",
    "Swipe a glow inward, or tap it, and the messages open beside it. Reply, mark as read or clear them without leaving what you're doing." to
        "Telezesha mwanga kuelekea ndani, au uguse, na jumbe zinafunguka kando yake. Jibu, weka kama imesomwa au zifute bila kuacha unachofanya.",
    "Even on the lock screen." to "Hata kwenye skrini ya kufunga.",
    "Glint can show its own dark screen with the time and your glows, and wake the screen dimly when something arrives." to
        "Glint inaweza kuonyesha skrini yake nyeusi yenye saa na mianga yako, na kuwasha skrini kwa ufifi kitu kikifika.",
    "Free and private." to "Bure na ya faragha.",
    "Every feature is open, with no ads and no accounts. Glint has no internet permission, so your notifications never leave your phone." to
        "Kila kipengele kiko wazi, bila matangazo wala akaunti. Glint haina ruhusa ya intaneti, kwa hiyo arifa zako haziondoki kwenye simu yako.",
    "Are you coming tonight?" to "Utakuja leo usiku?",
    "Bring the speaker 🎶" to "Lete spika 🎶",
    "Turn on" to "Washa",
    "On" to "Imewashwa",
    "Show glows over the lock screen" to "Onyesha mwangaza juu ya skrini iliyofungwa",
    "Turn on Glint in Accessibility settings." to "Washa Glint kwenye mipangilio ya Ufikivu.",
    "Glows sit right on your lock screen. Tap one to read and reply." to "Mwangaza unaonekana moja kwa moja kwenye skrini iliyofungwa. Gusa mmoja kusoma na kujibu.",
    "Turn on Glint in Accessibility settings. Without it Glint shows its own dark screen instead, which some phones block." to
        "Washa Glint kwenye mipangilio ya Ufikivu. Bila hiyo, Glint huonyesha skrini yake nyeusi badala yake, ambayo baadhi ya simu huizuia.",
    "Glows on the lock screen" to "Mwangaza kwenye skrini iliyofungwa",
    "Android only lets an accessibility service draw above the lock screen. Glint uses it for that alone: it doesn't read your screen, your typing or anything else.\n\nIn the next screen, open Glint (it may be under Installed apps or Downloaded apps) and switch it on. If it's greyed out, go to App info for Glint, tap ⋮ and choose Allow restricted settings, then try again." to
        "Android huruhusu huduma ya ufikivu pekee kuchora juu ya skrini iliyofungwa. Glint huitumia kwa hilo tu: haisomi skrini yako, unachoandika wala kitu kingine.\n\nKwenye skrini inayofuata, fungua Glint (huenda iko chini ya Programu zilizosakinishwa au Programu zilizopakuliwa) kisha uiwashe. Ikiwa imefifia, nenda kwenye Maelezo ya programu ya Glint, gusa ⋮ na uchague Ruhusu mipangilio iliyozuiliwa, kisha ujaribu tena.",
    "Not now" to "Si sasa",
    "Your glows show right on the lock screen." to "Mwangaza wako unaonekana moja kwa moja kwenye skrini iliyofungwa.",
    "Turn on Glint in Accessibility settings so glows can show on the lock screen. It reads nothing on screen." to
        "Washa Glint kwenye mipangilio ya Ufikivu ili mwangaza uonekane kwenye skrini iliyofungwa. Haisomi chochote kwenye skrini.",
    "Waking the screen, optional" to "Kuwasha skrini, si lazima",
    "Glint can light the screen dimly when something arrives while it's off." to "Glint inaweza kuwasha skrini kwa ufifi kitu kikifika ikiwa imezimwa.",
    "Lets Glint light the screen dimly when something arrives while it's off. Glint posts a silent notification only for this." to
        "Huruhusu Glint kuwasha skrini kwa ufifi kitu kikifika ikiwa imezimwa. Glint hutuma arifa ya kimya kwa ajili ya hili tu.",
    "Glows are showing through Glint's accessibility service for now. Allow this too, so they keep working if that's ever switched off." to "Mwangaza unaonyeshwa kupitia huduma ya ufikivu ya Glint kwa sasa. Ruhusu hii pia, ili uendelee kufanya kazi hiyo ikizimwa.",
    "Saving backup…" to "Inahifadhi nakala…",
    "Reading backup…" to "Inasoma nakala…",
    "That file isn't a Glint backup, or it's damaged. Nothing was changed." to "Faili hiyo si nakala ya Glint, au imeharibika. Hakuna kilichobadilishwa.",
    "Lit glows show while the phone is locked." to "Mwangaza unaowaka unaonekana simu ikiwa imefungwa.",
    "Glows stay hidden while the phone is locked and come back when you unlock." to "Mwangaza hufichwa simu ikiwa imefungwa na hurudi ukiifungua.",
    "The screen stays off. You'll see the glow the next time you turn it on." to "Skrini inabaki imezimwa. Utaona mwangaza utakapoiwasha tena.",
    "Give %s its own glow?" to "Ipe %s mwangaza wake?",
    "%1\$s is the only app in %2\$s, so the group goes away and %1\$s glows on its own." to "%1\$s ndiyo programu pekee kwenye %2\$s, kwa hiyo kikundi kinaondoka na %1\$s inawaka peke yake.",
    "%1\$s will leave %2\$s and glow on its own. Its unread messages move with it." to "%1\$s itaondoka kwenye %2\$s na kuwaka peke yake. Ujumbe wake ambao haujasomwa unahamia nayo.",
    "Give it its own glow" to "Ipe mwangaza wake",
    "Keep it in the group" to "Iache kwenye kikundi",
    "In %s. Tap to give it its own glow." to "Kwenye %s. Gusa kuipa mwangaza wake."
)
