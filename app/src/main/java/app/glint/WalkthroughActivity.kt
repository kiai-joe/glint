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
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.abs

/**
 * First-launch tour: five short pages with live illustrations, then on to permissions.
 * Swipe or tap Next; Skip jumps straight to the end. Can be replayed from the home screen.
 */
class WalkthroughActivity : Page() {

    private data class Step(val title: String, val body: String, val art: () -> View)

    private lateinit var stage: FrameLayout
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

    private val steps by lazy { if (cornersTour) cornerSteps() else glowSteps() }

    private fun cornerSteps() = listOf(
        Step("Your corners, turned into controls.",
            "Swipe in from a short line near the top or bottom of either side. A ruler wraps around the corner: slide to a level, then lift.",
        ) { cornerArt { w, h -> RulerView(this, CornerFrame(Corners.TR, w, h), CornerActions.scale(Corners.Act.MEDIA)).apply { pos = 47f } } },
        Step("Below zero.",
            "On a brightness corner, keep sliding past 0 and the screen gets darker than your phone allows on its own. Slide back above 0 to undo it.",
        ) {
            cornerArt { w, h ->
                RulerView(this, CornerFrame(Corners.TL, w, h), CornerActions.scale(Corners.Act.BRIGHTNESS)).apply { pos = if (CornerPrefs.extraDim) -12f else 0f }
            }
        },
        Step("Lift to pick.",
            "App, tool, contact and glow corners slide their items through a ring in the corner. Lift on the one you want, or on the × to cancel.",
        ) {
            cornerArt { w, h ->
                val tools = listOf(Corners.Tool.FLASHLIGHT, Corners.Tool.SOUND, Corners.Tool.WIFI, Corners.Tool.PLAY, Corners.Tool.ROTATE)
                val items = listOf(PickItem(tr("Cancel"), cancel = true)) + tools.map { PickItem(tr(it.title), toolIcon = cornerIcon(it.icon), sub = tr("Lift to use")) }
                PickerView(this, CornerFrame(Corners.BR, w, h), items, tr("Slide to pick")).apply { pos = 1f }
            }
        },
        Step("Tap or hold.",
            "A tap and a hold can each do one more thing: go back to your last level, turn on the flashlight, or copy the newest verification code.",
        ) { cornerArt(null) },
        Step("Never on the lock screen.",
            "Corners hide while the phone is locked. They can also rest while the phone is sideways, or in apps you choose.",
        ) { cornerArt(null) }
    )

    /** A small dark phone holding a live corner drawing, or just the corner lines. */
    private fun cornerArt(make: ((Float, Float) -> View)?): View {
        val outer = FrameLayout(this)
        val w = dp(200); val h = dp(400)
        val phone = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = dpf(26f); setColor(0xFF141418.toInt()); setStroke(dp(1), C.LINE_STRONG) }
            clipToOutline = true
        }
        if (make != null) phone.addView(make(w.toFloat(), h.toFloat()), FrameLayout.LayoutParams(w, h))
        else phone.addView(CornerPhoneView(this).apply { lit = Corners.IDS.toSet() }, FrameLayout.LayoutParams(w, h))
        outer.addView(phone, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
        return outer
    }

    private fun glowSteps() = listOf(
            Step("A light, not a buzz.",
                "When an app you care about has something new, Glint lights a thin sliver of the screen edge. No banners, no sounds.",
            ) { phone(listOf(demo(0, 0.28f, 0.36f, 7, "Breathe"))) },
            Step("Know who it is at a glance.",
                "Each app gets its own colour, edge and effect, so you know who it is before you look. Put several apps in a group to share one glow.",
            ) {
                phone(listOf(
                    demo(0, 0.2f, 0.3f, 7, "Wave"),
                    demo(1, 0.55f, 0.28f, 1, "Comet"),
                    demo(2, 0.5f, 0.35f, 3, "Pulse")
                ))
            },
            Step("Swipe in, read, reply.",
                "Tap a glow or swipe it inward and the messages open beside it. Reply, mark as read or clear them without leaving what you're doing. Or have new notifications open their panel straight away when they arrive.",
            ) { panelArt() },
            Step("Corners that do things.",
                "Short lines on the sides turn into controls: brightness, volume, apps and quick tools. They stay off until you turn them on.",
            ) { cornerArt(null) },
            Step("Free and private.",
                "Every feature is free, with no ads and no accounts. Glint has no internet permission, so your notifications never leave your phone.",
            ) { phone(listOf(demo(0, 0.15f, 0.7f, 7, "Prism"), demo(1, 0.15f, 0.7f, 10, "Aurora"))) }
        )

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

        stage = FrameLayout(this)
        root.addView(stage, lin(MATCH, 0, 1f))

        // bottom: dots and "2 of 5", then Back and Next
        val bottom = ui.vbox().apply { setPadding(side, dp(8), side, dp(20)) }
        val where = ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        dots = ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        where.addView(dots, lin(0, WRAP, 1f))
        counter = ui.text("", 13f, C.DIM, F.medium)
        where.addView(counter)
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
        swipes(stage)
        show(0, 0)
        if (Build.VERSION.SDK_INT >= 33) {
            val cb = OnBackInvokedCallback { back() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            backCallback = cb
        }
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
        val page = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(28), dp(8), dp(28), 0) }
        page.addView(s.art(), lin(MATCH, 0, 1f))
        page.addView(ui.display(tr(s.title), 36f).apply { gravity = Gravity.CENTER; markHeading() }, lin(top = dp(20)))
        page.addView(ui.dim(s.body, 15f).apply { gravity = Gravity.CENTER }, lin(top = dp(12), bottom = dp(8)))

        val old = if (stage.childCount > 0) stage.getChildAt(0) else null
        stage.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        if (old != null && dir != 0) {
            val w = stage.width.toFloat().coerceAtLeast(1f)
            page.translationX = w * 0.25f * dir; page.alpha = 0f
            page.animate().translationX(0f).alpha(1f).setDuration(260).start()
            old.animate().translationX(-w * 0.25f * dir).alpha(0f).setDuration(200)
                .withEndAction { stage.removeView(old) }.start()
        } else if (old != null) stage.removeView(old)

        dots.removeAllViews()
        for (k in steps.indices) {
            val on = k == i
            dots.addView(View(this).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(4f); setColor(if (on) C.TEXT else C.LINE_STRONG) }
            }, lin(dp(if (on) 22 else 8), dp(8), start = dp(4), end = dp(4)))
        }
        val last = i == steps.lastIndex
        next.text = tr(if (last) (if (replay || cornersTour) "Done" else "Set up Glint") else "Next")
        skip.visibility = if (last) View.INVISIBLE else View.VISIBLE
        prev.visibility = if (i == 0) View.GONE else View.VISIBLE
        counter.text = trf("%1\$d of %2\$d", i + 1, steps.size)
        page.contentDescription = null
        if (dir != 0) stage.announceForAccessibility(trf("%1\$d of %2\$d. %3\$s", i + 1, steps.size, tr(s.title)))
    }

    private fun finishTour() {
        if (cornersTour) { CornerPrefs.seenIntro = true; finish(); return }
        Prefs.seenWalkthrough = true
        if (!replay && !Prefs.onboarded) startActivity(Intent(this, SetupActivity::class.java))
        finish()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun swipes(v: View) {
        var x0 = 0f; var y0 = 0f
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y }
                MotionEvent.ACTION_UP -> {
                    val dx = e.x - x0; val dy = e.y - y0
                    if (abs(dx) > dp(60) && abs(dx) > abs(dy)) go(if (dx < 0) index + 1 else index - 1)
                }
            }
            true
        }
    }

    // ---------------------------------------------------------------- illustrations

    private fun demo(edge: Int, pos: Float, len: Float, colour: Int, anim: String) = Glow(
        id = "demo-$edge-$colour", label = "", pkgs = mutableListOf(), edge = edge,
        position = pos, length = len, thickness = 6, bloom = 22,
        color = GlowPalette.swatches[colour], animation = anim
    )

    private fun phone(glows: List<Glow>, lock: Boolean = false): View {
        val holder = FrameLayout(this)
        val ph = PhoneView(this).apply { this.glows = glows; lockScreen = lock }
        val w = (resources.displayMetrics.widthPixels * 0.42f).toInt()
        holder.addView(ph, FrameLayout.LayoutParams(w, (w * 2f).toInt(), Gravity.CENTER))
        return holder
    }

    /** A phone with the side panel open beside its glow, showing a short chat with Reply / Mark read. */
    private fun panelArt(): View {
        val holder = FrameLayout(this)
        val w = (resources.displayMetrics.widthPixels * 0.42f).toInt()
        val ph = PhoneView(this).apply { glows = listOf(demo(0, 0.3f, 0.3f, 7, "Breathe")) }
        holder.addView(ph, FrameLayout.LayoutParams(w, (w * 2f).toInt(), Gravity.CENTER))

        val card = ui.vbox().apply {
            background = GradientDrawable().apply {
                cornerRadius = dpf(20f); setColor((C.SURFACE and 0x00FFFFFF) or 0xF5000000.toInt())
                setStroke(dp(1), 0x6622D3C5)
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            elevation = dpf(10f)
        }
        card.addView(ui.text("Amina", 16f, C.TEXT, F.display))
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
        val cw = (resources.displayMetrics.widthPixels * 0.62f).toInt()
        holder.addView(card, FrameLayout.LayoutParams(cw, WRAP, Gravity.CENTER_VERTICAL or Gravity.START).apply {
            leftMargin = ((resources.displayMetrics.widthPixels - dp(56)) / 2 - w / 2) - dp(6)
            topMargin = -dp(30)
        })
        return holder
    }

    private fun dpf(v: Float) = (this as android.content.Context).dpf(v)
}
