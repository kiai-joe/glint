package app.glint

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.abs
import kotlin.math.min

/**
 * First-launch tour with live illustrations, in three parts: glows, corners and privacy, then
 * permissions. Swipe or tap Next, or tap a part's name to jump to it; Skip leaves. Can be replayed
 * from Settings; the Corners tab opens the corners part on its own.
 */
class WalkthroughActivity : Page() {

    private data class Step(
        val kicker: String,
        val title: String,
        val body: String,
        val points: List<String> = emptyList(),
        val art: () -> View
    )

    private lateinit var stage: SwipeStage
    private lateinit var dots: LinearLayout
    private lateinit var next: TextView
    private lateinit var skip: TextView
    private lateinit var prev: TextView
    private lateinit var counter: TextView
    private var index = 0
    private var backCallback: Any? = null
    private val replay get() = intent.getBooleanExtra("replay", false)
    /** The short tour of the Corners tab instead of Glint's own. */
    private val cornersTour get() = intent.getBooleanExtra("corners", false)

    /** A named part of the tour and the pages in it. */
    private class Part(val name: String, val steps: List<Step>)

    private val parts by lazy {
        if (cornersTour) listOf(Part("Corners", cornerSteps()))
        else listOf(Part("Glows", glowSteps()), Part("Corners", cornerSteps()), Part("Privacy", privacySteps()))
    }
    private val steps by lazy { parts.flatMap { it.steps } }
    private fun firstOf(part: Int) = parts.take(part).sumOf { it.steps.size }
    private fun partOf(page: Int) = parts.indices.last { firstOf(it) <= page }

    private fun cornerSteps() = listOf(
        Step("Corners",
            "Your corners, turned into controls.",
            "Swipe in from a short line near the top or bottom of either side. A ruler wraps around the corner: slide to a level, then lift.",
        ) { cornerArt { w, h -> RulerView(this, CornerFrame(Corners.TR, w, h), CornerActions.scale(Corners.Act.MEDIA)).apply { pos = 47f } } },
        Step("Corners",
            "Below zero.",
            "On a brightness corner, keep sliding past 0 and the screen gets darker than your phone allows on its own. Slide back above 0 to undo it.",
        ) {
            cornerArt { w, h ->
                RulerView(this, CornerFrame(Corners.TL, w, h), CornerActions.scale(Corners.Act.BRIGHTNESS)).apply { pos = if (CornerPrefs.extraDim) -12f else 0f }
            }
        },
        Step("Corners",
            "Lift to pick.",
            "App, tool, contact and glow corners slide their items through a ring in the corner. Lift on the one you want, or on the × to cancel.",
        ) {
            cornerArt { w, h ->
                val tools = listOf(Corners.Tool.FLASHLIGHT, Corners.Tool.SOUND, Corners.Tool.WIFI, Corners.Tool.PLAY, Corners.Tool.ROTATE)
                val items = listOf(PickItem(tr("Cancel"), cancel = true)) + tools.map { PickItem(tr(it.title), toolIcon = cornerIcon(it.icon), sub = tr("Lift to use")) }
                PickerView(this, CornerFrame(Corners.BR, w, h), items, tr("Slide to pick")).apply { pos = 1f }
            }
        },
        Step("Corners",
            "Tap or hold.",
            "A tap and a hold can each do one more thing: go back to your last level, turn on the flashlight, or copy the newest verification code.",
        ) {
            cornerScene(
                miniRow(R.drawable.lc_pointer, "Tap", "Back to your last level"),
                miniRow(R.drawable.lc_flashlight, "Hold", "Flashlight"),
                miniRow(R.drawable.lc_copy, "Double-tap", "Copy the newest code"))
        },
        Step("Corners",
            "Never on the lock screen.",
            "Corners hide while the phone is locked. They can also rest while the phone is sideways, or in apps you choose.",
        ) {
            cornerScene(
                miniRow(R.drawable.lc_lock, "Locked phone", "Always hidden"),
                miniRow(R.drawable.lc_rotate_cw_square, "Phone sideways", "Rest if you like"),
                miniRow(R.drawable.lc_app_window, "Chosen apps", "Rest if you like"))
        }
    )

    private fun glowSteps() = listOf(
        Step("Edge glows",
            "A light, not a buzz.",
            "When an app you care about has something new, Glint lights a thin sliver of the screen edge. No banners, no sounds — just a quiet glow you can notice at a glance.",
            listOf("Only the apps you add", "No banners, no sounds")
        ) { phone(listOf(demo(0, 0.28f, 0.36f, 7, "Breathe"))) },

        Step("Make it yours",
            "Every app, its own glow.",
            "Give each app its own colour, edge, length, bloom and animation. Group apps to share one glow, or filter each glow to starred contacts, skip verification codes and mute words.",
            listOf("Colour, edge & animation", "Groups & per-glow filters")
        ) {
            phone(listOf(
                demo(0, 0.18f, 0.28f, 7, "Wave"),
                demo(1, 0.48f, 0.28f, 1, "Comet"),
                demo(2, 0.50f, 0.34f, 8, "Pulse")
            ))
        },

        Step("Read & reply",
            "Open, read, reply in place.",
            "Tap a glow, swipe it inward, or let new messages open their panel automatically. Read the thread, reply or reply all, mark as read, snooze, use app actions like archive, or clear with undo — without leaving what you're doing.",
            listOf("Tap, swipe or open automatically", "Reply, snooze, clear & undo")
        ) { panelArt() },

        Step("Reply templates",
            "Quick replies, one tap away.",
            "Save up to five replies in Settings › Reply templates. They sit above the reply box in every panel — tap one to fill in your reply, then edit or send.",
            listOf("Up to five personal replies", "Edit and reorder in Settings")
        ) { templatesArt() },

        Step("Quiet & focus",
            "Quiet when you need it.",
            "Quiet hours keep the screen dark and panels closed while glows still light up. Quiet while using holds glows until you leave chosen apps, and Do Not Disturb or silent channels only glow. Pause everything from Quick Settings or a corner.",
            listOf("Quiet hours & quiet apps", "Respects Do Not Disturb", "Pause from Quick Settings")
        ) { quietArt() },

        Step("Lock screen",
            "Even on the lock screen.",
            "Show glows over your real lock screen with the optional accessibility service, or use Glint's own dark clock-and-glow screen. A new notification can wake the screen dimly, and message content still waits for you to unlock.",
            listOf("Optional lock-screen overlay", "Dim wake for new messages")
        ) { lockArt() }
    )

    private fun privacySteps() = listOf(
        Step("Private & yours",
            "No internet. No accounts.",
            "Every feature is free, with no ads or tracking. Glint has no internet permission, history stays off until you turn it on, and backups and diagnostic logs are saved only where you choose. Make it light or dark, in English or Kiswahili.",
            listOf("History off by default", "Local backup, restore & logs", "Light or dark · English or Kiswahili")
        ) { privacyArt() }
    )

    /** The four corner strips on a phone, with what they do on a card beside it. */
    private fun cornerScene(vararg rows: View): View {
        val card = artCard(0xF6C66E)
        rows.forEachIndexed { k, r -> card.addView(r, lin(top = if (k == 0) 0 else dp(10))) }
        return scene(CornerPhoneView(this).apply { lit = Corners.IDS.toSet() }, card)
    }

    /** A small dark phone holding a live corner drawing. */
    private fun cornerArt(make: (Float, Float) -> View): View {
        val w = dp(200); val h = dp(400)
        // the drawing needs its full size to look right, so the whole phone is scaled to leave room for the words
        val scale = (resources.displayMetrics.heightPixels * 0.37f / h).coerceIn(0.55f, 1f)
        val outer = FrameLayout(this).apply { clipChildren = false }
        val box = FrameLayout(this).apply { clipChildren = false }
        val phone = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = dpf(26f); setColor(0xFF141418.toInt()); setStroke(dp(1), C.LINE_STRONG) }
            clipToOutline = true
        }
        phone.addView(make(w.toFloat(), h.toFloat()), FrameLayout.LayoutParams(w, h))
        phone.pivotX = 0f; phone.pivotY = 0f
        phone.scaleX = scale; phone.scaleY = scale
        box.addView(phone, FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.LEFT))
        outer.addView(box, FrameLayout.LayoutParams((w * scale).toInt(), (h * scale).toInt(), Gravity.CENTER))
        return outer
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG) }
        val side = dp(24)

        // top bar: wordmark + Skip
        val top = ui.hbox().apply { setPadding(side, dp(14), side, 0) }
        top.addView(ui.wordmark(26f), lin(0, WRAP, 1f))
        skip = ui.text(tr("Skip"), 14.5f, C.DIM, F.medium).apply {
            setPadding(dp(16), 0, dp(4), 0)
            minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
            contentDescription = tr("Skip the tour")
            setOnClickListener { finishTour() }
        }
        top.addView(skip)
        root.addView(top)

        stage = SwipeStage()
        root.addView(stage, lin(MATCH, 0, 1f))

        // bottom: where you are and "2 of 12", then Back and Next
        val bottom = ui.vbox().apply { setPadding(side, dp(8), side, dp(20)) }
        val where = ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        dots = ui.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            // dots say nothing "2 of 5" doesn't; the names of the parts are buttons
            if (parts.size == 1) importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        where.addView(dots, lin(0, WRAP, 1f))
        counter = ui.text("", 13f, C.DIM, F.medium)
        where.addView(counter, lin(WRAP, WRAP, start = dp(14)))
        bottom.addView(where, lin(MATCH, WRAP, bottom = dp(16)))
        val buttons = ui.hbox()
        prev = ui.button("Back", primary = false) { go(index - 1) }
        buttons.addView(prev, lin(0, WRAP, 1f, end = dp(10)))
        next = ui.button("Next", iconRes = R.drawable.lc_chevrons_right) { go(index + 1) }
        buttons.addView(next, lin(0, WRAP, 2f))
        bottom.addView(buttons)
        root.addView(bottom)

        root.setOnApplyWindowInsetsListener { v, ins ->
            val t: Int; val b: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val i = ins.getInsets(WindowInsets.Type.systemBars()); t = i.top; b = i.bottom
            } else {
                @Suppress("DEPRECATION") run { t = ins.systemWindowInsetTop; b = ins.systemWindowInsetBottom }
            }
            v.setPadding(0, t, 0, b)
            ins
        }
        setContentView(root)
        index = (savedInstanceState?.getInt("page") ?: 0).coerceIn(0, steps.lastIndex)
        show(index, 0)
        if (Build.VERSION.SDK_INT >= 33) {
            val cb = OnBackInvokedCallback { back() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            backCallback = cb
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("page", index)
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) {
            (backCallback as? OnBackInvokedCallback)?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        }
        backCallback = null
        super.onDestroy()
    }

    private fun back() {
        if (index > 0) go(index - 1) else finishTour()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        back()
    }

    private fun go(i: Int) {
        if (i >= steps.size) { finishTour(); return }
        if (i < 0 || i == index) return
        val dir = if (i > index) 1 else -1
        index = i
        show(i, dir)
    }

    /** Swaps the page with a short slide-and-fade in the direction of travel. */
    @Suppress("DEPRECATION")
    private fun show(i: Int, dir: Int) {
        val s = steps[i]
        val page = ui.vbox().apply {
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(8), dp(24), dp(12))
        }
        page.addView(s.art(), lin(MATCH, WRAP))
        page.addView(ui.text(tr(s.kicker).uppercase(L.locale()), 11.5f, C.ACCENT, F.semibold).apply {
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
        }, lin(top = dp(16)))
        page.addView(ui.display(tr(s.title), 33f).apply { gravity = Gravity.CENTER; markHeading() }, lin(top = dp(8)))
        page.addView(ui.dim(s.body, 14.5f).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.28f)
        }, lin(top = dp(10)))
        if (s.points.isNotEmpty()) {
            val list = ui.vbox().apply { setPadding(dp(4), dp(14), dp(4), 0) }
            for ((k, p) in s.points.withIndex()) {
                val row = ui.hbox().apply { gravity = Gravity.TOP }
                row.addView(FrameLayout(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.ACCENT) }
                    addView(ui.lucide(R.drawable.lc_check, 11, C.INK), FrameLayout.LayoutParams(dp(11), dp(11), Gravity.CENTER))
                }, lin(dp(18), dp(18), top = dp(1), end = dp(9)))
                row.addView(ui.text(tr(p), 13.5f, C.DIM, F.medium), lin(0, WRAP, 1f))
                list.addView(row, lin(MATCH, WRAP, top = if (k == 0) 0 else dp(8)))
            }
            page.addView(list)
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(page, FrameLayout.LayoutParams(MATCH, WRAP))
        }

        val old = if (stage.childCount > 0) stage.getChildAt(0) else null
        stage.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        if (old != null && dir != 0) {
            val w = stage.width.toFloat().coerceAtLeast(1f)
            scroll.translationX = w * 0.25f * dir; scroll.alpha = 0f
            scroll.animate().translationX(0f).alpha(1f).setDuration(260).start()
            old.animate().translationX(-w * 0.25f * dir).alpha(0f).setDuration(200)
                .withEndAction { stage.removeView(old) }.start()
        } else if (old != null) stage.removeView(old)

        dots.removeAllViews()
        if (parts.size > 1) for (k in parts.indices) dots.addView(partTab(k, i), lin(0, WRAP, 1f, end = dp(8)))
        else for (k in steps.indices) {
            val on = k == i
            dots.addView(View(this).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(4f); setColor(if (on) C.ACCENT else C.LINE_STRONG) }
            }, lin(dp(if (on) 24 else 8), dp(8), start = dp(4), end = dp(4)))
        }
        // the Corners tab opens these pages the first time it's visited; once is enough
        if (!cornersTour && parts[partOf(i)].name == "Corners" && i + 1 == firstOf(partOf(i) + 1)) CornerPrefs.seenIntro = true
        val last = i == steps.lastIndex
        next.text = tr(if (last) (if (replay || cornersTour) "Done" else "Set up Glint") else "Next")
        skip.visibility = if (last) View.INVISIBLE else View.VISIBLE
        prev.visibility = if (i == 0) View.GONE else View.VISIBLE
        counter.text = trf("%1\$d of %2\$d", i + 1, steps.size)
        if (dir != 0) stage.announceForAccessibility(trf("%1\$d of %2\$d. %3\$s", i + 1, steps.size, tr(s.title)))
    }

    /** A part's name over a line that fills as its pages go by; tapping it jumps there. */
    private fun partTab(part: Int, page: Int): View {
        val name = tr(parts[part].name)
        val here = partOf(page) == part
        val count = parts[part].steps.size
        val done = (page - firstOf(part) + 1).coerceIn(0, count).toFloat()
        val box = ui.vbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            isClickable = true; isFocusable = true
            contentDescription = name + if (here) ", " + tr("selected") else ""
            setOnClickListener { if (!here) { Haptics.click(context); go(firstOf(part)) } }
        }
        box.addView(ui.text(name, 13f, if (here) C.TEXT else C.DIM, if (here) F.semibold else F.medium).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        val line = ui.hbox().apply {
            background = GradientDrawable().apply { cornerRadius = dpf(2f); setColor(C.LINE_STRONG) }
        }
        if (done > 0f) line.addView(View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dpf(2f); setColor(C.ACCENT) }
        }, lin(0, dp(4), done))
        if (done < count) line.addView(View(this), lin(0, dp(4), count - done))
        box.addView(line, lin(MATCH, dp(4), top = dp(6)))
        return box
    }

    private fun finishTour() {
        if (cornersTour) { CornerPrefs.seenIntro = true; finish(); return }
        Prefs.seenWalkthrough = true
        if (!replay && !Prefs.onboarded) startActivity(Intent(this, SetupActivity::class.java))
        finish()
    }

    /** Horizontal swipes move between pages; vertical gestures still scroll a tall page. */
    private inner class SwipeStage : FrameLayout(this@WalkthroughActivity) {
        private var x0 = 0f
        private var y0 = 0f

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = ev.x; y0 = ev.y }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - x0; val dy = ev.y - y0
                    if (abs(dx) > dp(28) && abs(dx) > abs(dy) * 1.4f) return true
                }
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - x0; val dy = ev.y - y0
                    if (abs(dx) > dp(60) && abs(dx) > abs(dy)) go(if (dx < 0) index + 1 else index - 1)
                }
            }
            return true
        }
    }

    // ---------------------------------------------------------------- illustrations

    private fun demo(edge: Int, pos: Float, len: Float, colour: Int, anim: String) = Glow(
        id = "demo-$edge-$colour-$anim", label = "", pkgs = mutableListOf(), edge = edge,
        position = pos, length = len, thickness = 6, bloom = 22,
        color = GlowPalette.swatches[colour], animation = anim
    )

    private fun phoneWidth(): Int = min((resources.displayMetrics.widthPixels * 0.34f).toInt(), dp(184))

    private fun phone(glows: List<Glow>, lock: Boolean = false): View {
        val holder = FrameLayout(this)
        val ph = PhoneView(this).apply { this.glows = glows; lockScreen = lock }
        val w = phoneWidth()
        holder.addView(ph, FrameLayout.LayoutParams(w, (w * 2f).toInt(), Gravity.CENTER))
        return holder
    }

    private fun artCard(border: Int): LinearLayout = ui.vbox().apply {
        background = GradientDrawable().apply {
            cornerRadius = dpf(20f); setColor((C.SURFACE and 0x00FFFFFF) or 0xF5000000.toInt())
            setStroke(dp(1), (0x66000000 or (border and 0x00FFFFFF)))
        }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        elevation = dpf(10f)
    }

    private fun miniRow(icon: Int, title: String, sub: String? = null, tint: Int = C.ACCENT): View = ui.hbox().apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(FrameLayout(this@WalkthroughActivity).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.SURFACE_HI) }
            addView(ui.lucide(icon, 15, tint), FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER))
        }, lin(dp(30), dp(30), end = dp(9)))
        val col = ui.vbox()
        col.addView(ui.text(tr(title), 13.5f, C.TEXT, F.medium))
        if (sub != null) col.addView(ui.dim(sub, 11.5f).apply { setPadding(0, dp(2), 0, 0) })
        addView(col, lin(0, WRAP, 1f))
    }

    /** A phone on the left with a floating panel card on the right, overlapping part of the screen. */
    private fun scene(glows: List<Glow>, card: View, lock: Boolean = false, fraction: Float = 0.60f): View =
        scene(PhoneView(this).apply { this.glows = glows; lockScreen = lock }, card, fraction)

    private fun scene(ph: View, card: View, fraction: Float = 0.60f): View {
        val holder = FrameLayout(this)
        val w = phoneWidth()
        holder.addView(ph, FrameLayout.LayoutParams(w, w * 2, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(4)
        })
        val holderW = resources.displayMetrics.widthPixels - dp(48)
        val cw = min((resources.displayMetrics.widthPixels * fraction).toInt(), holderW - dp(20))
        holder.addView(card, FrameLayout.LayoutParams(cw, WRAP, Gravity.END or Gravity.CENTER_VERTICAL))
        return holder
    }

    /** A phone with the side panel open beside its glow: a short chat, Reply / Mark read. */
    private fun panelArt(): View {
        val card = artCard(0x22D3C5)
        val head = ui.hbox()
        head.addView(ui.text("Amina", 16f, C.TEXT, F.display), lin(0, WRAP, 1f))
        head.addView(ui.dim("now", 11.5f).apply { setTextColor(C.FAINT) })
        card.addView(head)
        val thread = ui.hbox().apply { gravity = Gravity.TOP; setPadding(0, dp(6), 0, 0) }
        thread.addView(View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dpf(2f); setColor(0x9922D3C5.toInt()) }
        }, lin(dp(2), MATCH, end = dp(8)))
        val lines = ui.vbox()
        for ((k, t) in listOf(tr("Are you coming tonight?"), tr("Bring the speaker 🎶")).withIndex())
            lines.addView(ui.text(t, 12.5f, if (k == 1) C.TEXT else C.DIM).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, if (k == 0) 0 else dp(3), 0, 0)
            })
        thread.addView(lines, lin(0, WRAP, 1f))
        card.addView(thread)
        val chips = ui.hbox().apply { setPadding(0, dp(10), 0, 0) }
        chips.addView(ui.chipButton("Reply", R.drawable.lc_reply) {}, lin(WRAP, WRAP, end = dp(6)))
        chips.addView(ui.chipButton("Mark read", R.drawable.lc_check_check) {})
        card.addView(chips)
        return scene(listOf(demo(0, 0.3f, 0.3f, 7, "Breathe")), card)
    }

    /** The reply composer with quick replies above it, one already tapped. */
    private fun templatesArt(): View {
        val card = artCard(0xFF4FA3)
        val head = ui.hbox()
        head.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.SURFACE_HI) }
            addView(ui.lucide(R.drawable.lc_reply, 15, C.ACCENT), FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER))
        }, lin(dp(30), dp(30), end = dp(9)))
        val col = ui.vbox()
        col.addView(ui.text(tr("Quick replies"), 14.5f, C.TEXT, F.semibold))
        col.addView(ui.dim("Tap one to fill the reply", 11.5f).apply { setPadding(0, dp(2), 0, 0) })
        head.addView(col, lin(0, WRAP, 1f))
        card.addView(head)

        val chips = ui.hbox()
        val sample = listOf(tr("On my way"), tr("Later"), "👍")
        for ((i, t) in sample.withIndex()) {
            val chip = ui.templateChip(t)
            if (i == 0) {
                chip.background = GradientDrawable().apply {
                    cornerRadius = dpf(19f)
                    setColor((C.ACCENT and 0x00FFFFFF) or 0x26000000)
                    setStroke(dp(1), C.ACCENT)
                }
                (chip.getChildAt(0) as? TextView)?.setTextColor(C.ACCENT)
            }
            chips.addView(chip, lin(WRAP, WRAP, end = dp(6)))
        }
        card.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(chips)
        }, lin(MATCH, WRAP, top = dp(12)))

        val bar = ui.hbox().apply {
            background = GradientDrawable().apply { cornerRadius = dpf(21f); setColor(C.SURFACE_HI) }
            setPadding(dp(14), dp(4), dp(4), dp(4))
            minimumHeight = dp(42)
        }
        bar.addView(ui.text(sample[0], 13.5f, C.TEXT, F.body), lin(0, WRAP, 1f))
        bar.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.ACCENT) }
            addView(ui.lucide(R.drawable.lc_send_horizontal, 16, C.INK), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        }, lin(dp(34), dp(34)))
        card.addView(bar, lin(top = dp(10)))
        return scene(listOf(demo(0, 0.24f, 0.32f, 1, "Pulse")), card)
    }

    /** Lock-screen clock, glows and the quiet-hours controls beside it. */
    private fun quietArt(): View {
        val card = artCard(0x3FB8FF)
        card.addView(miniRow(R.drawable.lc_moon, "Quiet hours", "22:00 – 07:00"))
        card.addView(miniRow(R.drawable.lc_tv_play, "Quiet while using", "Glows wait in chosen apps"), lin(top = dp(10)))
        card.addView(miniRow(R.drawable.lc_dnd, "Do Not Disturb", "Glows, but stays quiet"), lin(top = dp(10)))
        return scene(listOf(demo(0, 0.36f, 0.32f, 9, "Breathe")), card)
    }

    /** Glint's dark clock-and-glow lock screen with the unlock reminder. */
    private fun lockArt(): View {
        val card = artCard(0xF6C66E)
        card.addView(miniRow(R.drawable.lc_lock, "Lock-screen glows", "Optional accessibility overlay"))
        card.addView(miniRow(R.drawable.lc_sun, "Wake screen dimly", "New messages only"), lin(top = dp(10)))
        card.addView(miniRow(R.drawable.lc_shield_check, "Unlock to read", "Content stays private"), lin(top = dp(10)))
        return scene(listOf(demo(0, 0.28f, 0.34f, 7, "Breathe")), card, lock = true)
    }

    /** Two glows and the on-device promises that make Glint private. */
    private fun privacyArt(): View {
        val card = artCard(0x9B6BFF)
        card.addView(miniRow(R.drawable.lc_shield_check, "No internet permission", "Nothing leaves your phone"))
        card.addView(miniRow(R.drawable.lc_x, "No accounts or ads", "Every feature is free"), lin(top = dp(10)))
        card.addView(miniRow(R.drawable.lc_history, "History off by default", "Only local backups and logs"), lin(top = dp(10)))
        return scene(listOf(demo(0, 0.15f, 0.65f, 7, "Prism"), demo(2, 0.15f, 0.65f, 10, "Aurora")), card)
    }

    private fun dpf(v: Float) = (this as android.content.Context).dpf(v)
}
