package app.glint

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.min

/** The small panel that opens from a glow: what arrived, tap to open, swipe to clear. */
object PeekPanel {

    interface Host {
        val canBubble: Boolean
        fun close()
        fun open(row: NotifBuffer.Row)
        fun cleared(row: NotifBuffer.Row)
        fun clearAll()
        fun openApp(pkg: String)
        /** Open a web link found in a message. */
        fun openLink(url: String)
        fun toBubble(rawX: Float, rawY: Float)
        /** Send [text] as a reply, or to everyone when [replyAll] is set. Returns false if the app refused it. */
        fun reply(row: NotifBuffer.Row, text: String, replyAll: Boolean = false): Boolean
        /** Fire the app's own "Mark as read". Returns false if it refused. */
        fun markRead(row: NotifBuffer.Row): Boolean
        /** Fire another one-tap action the app offered, such as Archive or Delete. */
        fun action(row: NotifBuffer.Row, action: Notification.Action): Boolean
        /** Ask Android to snooze this notification and show it again after [durationMs]. */
        fun snooze(row: NotifBuffer.Row, durationMs: Long): Boolean
        /** The snoozed row has left the panel. */
        fun snoozed(row: NotifBuffer.Row)
        /** Give someone who wrote a colour of their own, or change the one they have. */
        fun person(name: String)
        /** Keep this chat dark until [until]. */
        fun mute(row: NotifBuffer.Row, until: Long)
        /** The muted row has left the panel. */
        fun muted(row: NotifBuffer.Row)
        /** Rows still available to restore after an accidental clear. */
        fun undoCount(): Int
        /** Restores the last cleared rows. */
        fun undoClear(): Boolean
        /** The reply box wants (or no longer wants) the keyboard. */
        fun keyboard(field: android.widget.EditText?)
    }

    private class MaxScroll(c: Context, val maxH: Int) : ScrollView(c) {
        override fun onMeasure(w: Int, h: Int) =
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
    }

    /** Stack cards the user has tapped open, keyed "glowId/pkg"; they stay open across refreshes. */
    private val openStacks = HashSet<String>()

    /** The collapsed "N more from X" card at the end of an app's visible rows. */
    private fun stackCard(
        c: Context, ui: Ui, g: Glow, pkg: String, stacked: List<NotifBuffer.Row>, onOpen: () -> Unit
    ): View {
        val unread = stacked.sumOf { it.unread }
        val label = ui.hbox().apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(ui.icon(pkg, 18).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = c.dp(8)
            })
            addView(ui.text(
                ui.user(trf("%d more from %s", stacked.size, Apps.label(pkg))), 14.5f, C.TEXT, F.medium
            ).apply {
                isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
            }, lin(0, WRAP, 1f))
            addView(ui.dim(timeAgo(stacked.first().at), 11.5f).apply { setPadding(c.dp(10), 0, 0, 0) })
        }
        val card = ui.vbox().apply {
            background = GradientDrawable().apply { cornerRadius = c.dpf(18f); setColor(C.SURFACE_HI) }
            setPadding(c.dp(14), c.dp(12), c.dp(14), c.dp(12))
            minimumHeight = c.dp(48)
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(label)
            addView(ui.dim(trf("%d new · tap to show", unread), 12f).apply { setPadding(0, c.dp(2), 0, 0) })
            contentDescription = ui.user(trf("%d more from %s. Tap to show.", stacked.size, Apps.label(pkg)))
        }
        card.setOnClickListener { onOpen() }
        return FrameLayout(c).apply { addView(card); setPadding(0, c.dp(8), 0, 0) }
    }

    /** The slim "show fewer" line that replaces a stack card once it's expanded. */
    private fun showFewer(c: Context, ui: Ui, pkg: String, onClose: () -> Unit): View =
        ui.dim(trf("Show fewer from %s", Apps.label(pkg)), 12f).apply {
            setPadding(c.dp(16), c.dp(10), c.dp(16), c.dp(10))
            setOnClickListener { onClose() }
        }

    @SuppressLint("ClickableViewAccessibility")
    fun build(c: Context, g: Glow, host: Host): View {
        val ui = Ui(c)
        val card = ui.vbox().apply {
            background = GradientDrawable().apply {
                cornerRadius = c.dpf(28f)
                setColor((C.SURFACE and 0x00FFFFFF) or 0xF5000000.toInt())
                setStroke(c.dp(1), (0x66000000 or (g.color and 0x00FFFFFF)))
            }
            setPadding(c.dp(18), c.dp(16), c.dp(18), c.dp(14))
            elevation = c.dpf(12f)
        }

        val rows = NotifBuffer.rows(g.id)

        // header
        val head = ui.hbox()
        // a group shows the app its newest message came from, not whichever app was added first
        head.addView(ui.icon(rows.maxByOrNull { it.at }?.pkg ?: g.pkgs.first(), 30))
        val col = ui.vbox().apply { setPadding(c.dp(12), 0, c.dp(8), 0) }
        col.addView(ui.text(ui.user(g.label), 24f, C.TEXT, F.display).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
        col.addView(ui.dim(
            if (rows.isEmpty()) tr("Nothing new") else if (rows.all { it.fill != null }) tr("In progress") else trf("%d new · tap to open, swipe to clear", rows.sumOf { it.unread }), 12.5f
        ))
        head.addView(col, lin(0, WRAP, 1f))
        head.addView(FrameLayout(c).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.SURFACE_HI) }
            addView(ui.lucide(R.drawable.lc_x, 16, C.DIM), FrameLayout.LayoutParams(c.dp(16), c.dp(16), android.view.Gravity.CENTER))
            setOnClickListener { host.close() }
            contentDescription = tr("Close")
        }, lin(c.dp(32), c.dp(32)))
        card.addView(head)

        // pull the panel further in (by its header) to turn it into a bubble
        if (host.canBubble) {
            val edge = GlowController.screenEdge(g).first
            var x0 = 0f; var y0 = 0f; var dragging = false
            head.setOnTouchListener { _, ev ->
                val dx = ev.rawX - x0; val dy = ev.rawY - y0
                val inward = when (edge) { 0 -> dx; 1 -> -dx; 2 -> dy; else -> -dy }
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { x0 = ev.rawX; y0 = ev.rawY; dragging = false }
                    MotionEvent.ACTION_MOVE -> {
                        if (!dragging && inward > c.dpf(10f)) dragging = true
                        if (dragging) {
                            val tx = when (edge) { 0, 1 -> dx; else -> 0f }
                            val ty = when (edge) { 2, 3 -> dy; else -> 0f }
                            card.translationX = tx; card.translationY = ty
                            card.alpha = 1f - min(0.5f, inward / c.dpf(400f))
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (dragging && inward > c.dpf(120f)) host.toBubble(ev.rawX, ev.rawY)
                        else card.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(150).start()
                        dragging = false
                    }
                }
                true
            }
        }

        // rows, with cross-conversation stacking: many separate notifications from one app
        // collapse into a single "N more" card until it's tapped
        val list = ui.vbox().apply { setPadding(0, c.dp(8), 0, 0) }
        fun renderRows() {
            list.removeAllViews()
            val now = NotifBuffer.rows(g.id)
            if (now.isEmpty()) {
                list.addView(ui.dim("Nothing waiting here.", 14f).apply { setPadding(0, c.dp(12), 0, c.dp(12)) })
                return
            }
            // stacks this glow has open, stored as "glowId/pkg" — resolve to plain pkgs here
            val expanded = openStacks.filter { it.startsWith(g.id + "/") }.map { it.substringAfter("/") }.toSet()
            for (slot in NotifBuffer.slots(now, expanded = expanded)) {
                val pkg = slot.visible.firstOrNull()?.pkg ?: slot.stacked.firstOrNull()?.pkg ?: continue
                slot.visible.forEach { list.addView(row(c, ui, g, it, host)) }
                if (slot.stacked.isNotEmpty()) list.addView(stackCard(c, ui, g, pkg, slot.stacked) {
                    openStacks.add(g.id + "/" + pkg); renderRows()
                })
                else if (pkg in expanded) list.addView(showFewer(c, ui, pkg) {
                    openStacks.remove(g.id + "/" + pkg); renderRows()
                })
            }
        }
        renderRows()
        val maxH = (c.resources.displayMetrics.heightPixels * 0.55f).toInt()
        card.addView(MaxScroll(c, maxH).apply { isVerticalScrollBarEnabled = false; addView(list) })

        // footer
        val foot = ui.hbox().apply { setPadding(c.dp(2), c.dp(12), c.dp(2), 0) }
        if (host.undoCount() > 0) foot.addView(ui.action("Undo clear", R.drawable.lc_undo_2) {
            host.undoClear()
        }.apply { setPadding(0, c.dp(6), c.dp(16), c.dp(6)) })
        if (rows.isNotEmpty()) foot.addView(ui.action("Clear all", R.drawable.lc_trash_2) { host.clearAll() }.apply {
            setPadding(0, c.dp(6), c.dp(16), c.dp(6))
        })
        foot.addView(View(c), lin(0, 1, 1f))
        if (!g.group) foot.addView(ui.action(ui.user(trf("Open %s", g.label)), R.drawable.lc_external_link, C.TEXT) {
            host.openApp(g.pkgs.first())
        }.apply { setPadding(c.dp(16), c.dp(6), 0, c.dp(6)) })
        card.addView(foot)

        return FrameLayout(c).apply {
            setPadding(c.dp(6), c.dp(6), c.dp(6), c.dp(6))
            clipToPadding = false
            addView(card)
        }
    }

    /** The newest web link in this conversation, with a scheme safe to hand to a browser. */
    private fun firstLink(r: NotifBuffer.Row): String? {
        val texts = ArrayList<String>()
        if (r.text.isNotBlank()) texts.add(r.text)
        for (m in r.thread.asReversed()) if (m.text.isNotBlank()) texts.add(m.text)
        for (text in texts) {
            val m = android.util.Patterns.WEB_URL.matcher(text)
            while (m.find()) {
                val raw = m.group() ?: continue
                val scheme = raw.substringBefore("://", "").lowercase()
                if (scheme.isNotEmpty() && scheme != "http" && scheme != "https") continue
                return if (scheme.isEmpty()) "https://$raw" else raw
            }
        }
        return null
    }

    /** Copies [text] to the clipboard and confirms with a short toast. */
    private fun copyToClipboard(c: Context, text: String, sensitive: Boolean = Rules.looksLikeOtp(text)) {
        runCatching {
            val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = android.content.ClipData.newPlainText(null, text)
            // codes stay out of clipboard previews and keyboard suggestions where Android allows it
            if (sensitive) clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            cm.setPrimaryClip(clip)
            android.widget.Toast.makeText(c, tr("Copied"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /** Milliseconds until the next morning, at the time set in Quiet. */
    private fun untilMorning(): Long = Rules.morning() - System.currentTimeMillis()

    /** The newest unread messages, with older retained messages expandable in place. */
    private fun threadView(c: Context, ui: Ui, g: Glow, r: NotifBuffer.Row): View {
        val wrap = ui.hbox().apply { gravity = android.view.Gravity.TOP; setPadding(0, c.dp(6), 0, 0) }
        wrap.addView(View(c).apply {
            background = GradientDrawable().apply { cornerRadius = c.dpf(2f); setColor((0x99000000.toInt()) or (g.color and 0x00FFFFFF)) }
        }, lin(c.dp(2), MATCH, end = c.dp(10)))
        val col = ui.vbox()
        val preview = r.thread.takeLast(NotifBuffer.THREAD_PREVIEW)
        val older = r.thread.dropLast(NotifBuffer.THREAD_PREVIEW)
        var expanded = false
        val toggle = ui.dim("", 11.5f).apply { setTextColor(C.TEXT); setPadding(0, 0, 0, c.dp(4)) }

        fun addLine(m: NotifBuffer.Msg, newest: Boolean) {
            val line = android.text.SpannableStringBuilder()
            if (r.groupChat && !m.sender.isNullOrBlank()) {
                line.append(m.sender)
                line.setSpan(FontSpan(F.medium), 0, line.length, 0)
                line.setSpan(android.text.style.ForegroundColorSpan(C.TEXT), 0, line.length, 0)
                line.append("  ")
            }
            line.append(m.text)
            col.addView(ui.text(line, 13.5f, if (newest) C.TEXT else C.DIM).apply {
                maxLines = if (newest) 4 else 2; ellipsize = TextUtils.TruncateAt.END
                setPadding(0, if (col.childCount == 0) 0 else c.dp(5), 0, 0)
                // hold a message to copy its text
                isLongClickable = true
                setOnLongClickListener {
                    copyToClipboard(c, m.text)
                    true
                }
            })
        }

        fun earlierLine() = ui.dim(
            trf(if (r.earlier == 1) "+%d earlier message" else "+%d earlier messages", r.earlier), 11.5f
        ).apply { setPadding(0, 0, 0, c.dp(4)) }

        fun render() {
            col.removeAllViews()
            if (expanded) {
                if (r.earlier > 0) col.addView(earlierLine())
                older.forEach { addLine(it, false) }
                if (older.isNotEmpty()) {
                    toggle.text = tr("Show less")
                    col.addView(toggle)
                }
            } else {
                // one label, not two: the expandable count wins; the app's own earlier count
                // only shows when everything retained is already on screen
                when {
                    older.isNotEmpty() -> {
                        toggle.text = trf(if (older.size == 1) "+%d earlier message" else "+%d earlier messages", older.size)
                        col.addView(toggle)
                    }
                    r.earlier > 0 -> col.addView(earlierLine())
                }
            }
            preview.forEachIndexed { i, m -> addLine(m, i == preview.lastIndex) }
        }

        toggle.setOnClickListener { expanded = !expanded; render() }
        render()
        wrap.addView(col, lin(0, WRAP, 1f))
        return wrap
    }

    /** Link, reply, app actions and snooze chips; Reply opens an inline text box with a send button. */
    private fun replyArea(c: Context, ui: Ui, g: Glow, r: NotifBuffer.Row, host: Host, link: String?): View {
        // the same 12dp above the quick replies (from the message) as below them (to the reply box)
        val holder = ui.vbox().apply { setPadding(0, c.dp(12), 0, 0) }
        val status = ui.dim("", 12.5f).apply { visibility = View.GONE; setPadding(c.dp(4), c.dp(6), 0, 0) }
        val actions = ui.vbox()
        // every action sits in one row that scrolls sideways when it is wider than the panel:
        // Reply first, then the rest
        val chips = ui.hbox()
        val chip = ui.chipButton("Reply", R.drawable.lc_reply) {}
        if (r.reply != null) chips.addView(chip, lin(WRAP, WRAP, end = c.dp(8)))
        val allChip = ui.chipButton("Reply all", R.drawable.lc_reply) {}
        if (r.replyAll != null) chips.addView(allChip, lin(WRAP, WRAP, end = c.dp(8)))
        val readChip = ui.chipButton("Mark read", R.drawable.lc_check_check) {}
        if (r.markRead != null) chips.addView(readChip, lin(WRAP, WRAP, end = c.dp(8)))
        if (link != null) chips.addView(ui.chipButton("Open link", R.drawable.lc_external_link) {
            host.openLink(link)
        }, lin(WRAP, WRAP, end = c.dp(8)))
        // one-time code in the newest message: copy it with one tap
        NotifBuffer.otpCode(r)?.let { code ->
            chips.addView(ui.chipButton("Copy code", R.drawable.lc_copy) {
                copyToClipboard(c, code, sensitive = true)
            }, lin(WRAP, WRAP, end = c.dp(8)))
        }
        for (a in r.quickActions) {
            val label = a.title?.toString()?.trim().orEmpty()
            if (label.isBlank()) continue
            val extra = ui.chipButton(label, null) {}
            extra.setOnClickListener {
                val ok = host.action(r, a)
                status.visibility = View.VISIBLE
                if (ok) {
                    status.setTextColor(C.OK)
                    status.text = tr("Done")
                } else {
                    status.setTextColor(C.WARN)
                    status.text = tr("Couldn't do that. Tap the message to open the app.")
                }
            }
            chips.addView(extra, lin(WRAP, WRAP, end = c.dp(8)))
        }
        if (!r.key.startsWith("glint-test-")) {
            val snoozeChip = ui.chipButton("Snooze", R.drawable.lc_clock) {}
            fun snoozeTo(durationMs: Long, done: String) {
                val ok = host.snooze(r, durationMs)
                status.visibility = View.VISIBLE
                if (ok) {
                    status.setTextColor(C.OK)
                    status.text = tr(done)
                    status.postDelayed({ host.snoozed(r) }, 900)
                } else {
                    status.setTextColor(C.WARN)
                    status.text = tr("Couldn't snooze. Tap the message to open the app.")
                }
            }
            snoozeChip.setOnClickListener {
                val menu = android.widget.PopupMenu(c, snoozeChip)
                fun choice(label: String, durationMs: Long, done: String) {
                    menu.menu.add(label).setOnMenuItemClickListener { snoozeTo(durationMs, done); true }
                }
                choice(tr("Snooze 30 minutes"), 30L * 60L * 1000L, "Snoozed for 30 minutes")
                choice(tr("Snooze 1 hour"), 60L * 60L * 1000L, "Snoozed for 1 hour")
                choice(tr("Snooze 3 hours"), 3L * 60L * 60L * 1000L, "Snoozed for 3 hours")
                choice(tr("Snooze until morning"), untilMorning(), "Snoozed until morning")
                menu.show()
            }
            chips.addView(snoozeChip, lin(WRAP, WRAP))
        }
        // colours and mutes for whoever wrote, folded away until asked for (or their name is held)
        val moreBox = moreList(c, ui, g, r, host, status)
        if (moreBox != null) {
            moreBox.tag = MORE
            chips.addView(ui.chipButton("More", null) { toggleMore(moreBox) }, lin(WRAP, WRAP, start = if (chips.childCount > 0) c.dp(8) else 0))
        }
        if (chips.childCount > 0) actions.addView(android.widget.HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(chips)
        }, lin(MATCH, WRAP))
        if (moreBox != null) actions.addView(moreBox, lin(MATCH, WRAP, top = c.dp(10)))
        // full width, so the sideways-scrolling row isn't cut to the width of its first chip
        holder.addView(actions, lin(MATCH, WRAP).apply {
            bottomMargin = c.dp(10)
        })

        val bar = ui.hbox().apply {
            visibility = View.GONE
            background = GradientDrawable().apply { cornerRadius = c.dpf(26f); setColor(C.SURFACE_HI) }
            // the send button sits 6dp in from every side of the box, never against its rounded end
            setPadding(c.dp(16), c.dp(6), c.dp(6), c.dp(6))
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val field = android.widget.EditText(c).apply {
            hint = trf("Reply to %s", Rules.shorten(r.title.ifBlank { Apps.label(r.pkg) }, 26))
            setHintTextColor(C.FAINT); setTextColor(C.TEXT); typeface = F.body
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            background = null
            maxLines = 4
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(0, c.dp(6), c.dp(10), c.dp(6))
            tag = r.key
        }
        bar.addView(field, lin(0, WRAP, 1f))
        val send = FrameLayout(c).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(g.color) }
            addView(ui.lucide(R.drawable.lc_send_horizontal, 18, C.INK),
                FrameLayout.LayoutParams(c.dp(18), c.dp(18), android.view.Gravity.CENTER))
            contentDescription = tr("Send")
        }
        bar.addView(send, lin(c.dp(40), c.dp(40)))
        // the reply box with the canned-response row above it; they share one vbox so they stack
        val templates = ui.hbox()
        for (t in Prefs.replyTemplates) {
            templates.addView(ui.templateChip(t) {
                field.setText(t)
                field.setSelection(t.length)
            }, lin(WRAP, WRAP, end = c.dp(8)))
        }
        val templatesScroll = HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            visibility = View.GONE
            addView(templates)
        }
        val barBox = ui.vbox()
        barBox.addView(templatesScroll, lin(MATCH, WRAP, bottom = c.dp(10)))
        barBox.addView(bar, lin(MATCH, WRAP))
        holder.addView(barBox, lin(MATCH, WRAP))
        fun showBar() {
            if (templates.childCount > 0) templatesScroll.visibility = View.VISIBLE
            bar.visibility = View.VISIBLE
        }
        fun hideBar() {
            bar.visibility = View.GONE
            templatesScroll.visibility = View.GONE
        }

        val outer = ui.vbox()
        outer.addView(holder)
        outer.addView(status)

        var all = false
        chip.setOnClickListener {
            all = false
            field.hint = trf("Reply to %s", Rules.shorten(r.title.ifBlank { Apps.label(r.pkg) }, 26))
            actions.visibility = View.GONE
            showBar()
            host.keyboard(field)
        }
        allChip.setOnClickListener {
            all = true
            field.hint = trf("Reply all to %s", Rules.shorten(r.title.ifBlank { Apps.label(r.pkg) }, 22))
            actions.visibility = View.GONE
            showBar()
            host.keyboard(field)
        }
        readChip.setOnClickListener {
            val ok = host.markRead(r)
            status.visibility = View.VISIBLE
            if (ok) {
                actions.visibility = View.GONE
                status.setTextColor(C.OK)
                status.text = tr("Marked as read")
                status.postDelayed({ host.cleared(r) }, 900)
            } else {
                status.setTextColor(C.WARN)
                status.text = tr("Couldn't mark it as read. Tap the message to open the app.")
            }
        }
        send.setOnClickListener {
            val text = field.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return@setOnClickListener
            val ok = host.reply(r, text, all)
            host.keyboard(null)
            if (ok) {
                hideBar()
                status.visibility = View.VISIBLE
                status.setTextColor(C.OK)
                status.text = trf("Sent: %s", text)
                status.postDelayed({ host.cleared(r) }, 1100)
            } else {
                status.visibility = View.VISIBLE
                status.setTextColor(C.WARN)
                status.text = tr("Couldn't send. Tap the message to reply in the app.")
            }
        }
        return outer
    }

    private const val MORE = "more"

    private fun toggleMore(box: View) {
        box.visibility = if (box.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    /** "Give Amina a colour", "Mute for 8 hours": what can be done about who wrote. Null when nothing can. */
    private fun moreList(c: Context, ui: Ui, g: Glow, r: NotifBuffer.Row, host: Host, status: android.widget.TextView): View? {
        if (r.fill != null || r.missedCall || r.key.startsWith("glint-test-") || r.title.isBlank()) return null
        val box = ui.vbox().apply {
            visibility = View.GONE
            background = GradientDrawable().apply { cornerRadius = c.dpf(16f); setColor(C.SURFACE) }
            clipToOutline = true
        }
        fun line(icon: Int, title: String, sub: String?, act: () -> Unit) {
            if (box.childCount > 0) box.addView(View(c).apply { setBackgroundColor(C.LINE) }, lin(MATCH, maxOf(1, c.dp(0.8f)), start = c.dp(14), end = c.dp(14)))
            val col = ui.vbox().apply { setPadding(c.dp(12), 0, 0, 0) }
            col.addView(ui.text(ui.user(title), 14.5f, C.TEXT, F.medium))
            if (sub != null) col.addView(ui.dim(ui.user(sub), 12f))
            box.addView(ui.hbox().apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = c.dp(50)
                setPadding(c.dp(14), c.dp(7), c.dp(14), c.dp(7))
                addView(ui.lucide(icon, 17, C.TEXT))
                addView(col, lin(0, WRAP, 1f))
                setOnClickListener { act() }
            })
        }
        // in a group chat, everyone who wrote lately; otherwise the chat itself
        val names = if (r.groupChat) (r.thread.asReversed().mapNotNull { it.sender } + listOfNotNull(r.sender))
            .filter { it.isNotBlank() }.distinctBy { People.key(it) }.take(3).ifEmpty { listOf(r.title) } else listOf(r.title)
        for (n in names) {
            val had = g.people.any { People.same(it.name, n) }
            val short = Rules.shorten(n.trim().removePrefix("~").trim(), 22)
            line(R.drawable.lc_sparkles, trf(if (had) "Change %s's colour" else "Give %s a colour", short),
                if (had || names.size > 1) null else tr("Know who it is before you look")) { host.person(n) }
        }
        fun mute(label: String, until: Long) {
            val at = SettingsActions.whenAt(c, until)
            line(R.drawable.lc_volume_off, tr(label), trf("Until %s", at)) {
                host.mute(r, until)
                box.visibility = View.GONE
                status.visibility = View.VISIBLE
                status.setTextColor(C.OK)
                status.text = trf("Muted until %s", at)
                status.postDelayed({ host.muted(r) }, 1100)
            }
        }
        val now = System.currentTimeMillis()
        mute("Mute this chat for 8 hours", now + 8 * 3_600_000L)
        mute("Mute this chat for a week", now + 7 * 86_400_000L)
        return box
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun row(c: Context, ui: Ui, g: Glow, r: NotifBuffer.Row, host: Host): View {
        val box = ui.vbox().apply {
            background = GradientDrawable().apply { cornerRadius = c.dpf(18f); setColor(C.SURFACE_HI) }
            setPadding(c.dp(14), c.dp(12), c.dp(14), c.dp(12))
        }
        val top = ui.hbox()
        if (g.group) top.addView(ui.icon(r.pkg, 18).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = c.dp(8)
        })
        top.addView(ui.text(ui.user(r.title.ifBlank { Apps.label(r.pkg) }), 15f, C.TEXT, F.medium).apply {
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        }, lin(0, WRAP, 1f))
        val stamp = if (r.fill?.known == true) trf("%d%%", r.fill.percent()) else timeAgo(r.at)
        top.addView(ui.dim(ui.user(stamp), 11.5f).apply { setPadding(c.dp(10), 0, 0, 0) })
        box.addView(top)
        // screen readers hear the whole row as one item: sender, message, age
        val desc = android.text.SpannableStringBuilder()
            .append(r.title.ifBlank { Apps.label(r.pkg) }).append(". ")
        if (r.groupChat && !r.sender.isNullOrBlank()) desc.append(r.sender).append(": ")
        if (r.text.isNotBlank()) desc.append(r.text).append(". ")
        desc.append(stamp)
        box.contentDescription = ui.user(desc)
        if (r.thread.size > 1) box.addView(threadView(c, ui, g, r))
        else if (r.text.isNotBlank()) {
            // a group's single message: who said it, then what, the same as each line of a thread
            val line = android.text.SpannableStringBuilder()
            val who = r.sender?.takeIf { r.groupChat && it.isNotBlank() && it != r.title }
            if (who != null) {
                line.append(who)
                line.setSpan(FontSpan(F.medium), 0, line.length, 0)
                line.setSpan(android.text.style.ForegroundColorSpan(C.TEXT), 0, line.length, 0)
                line.append("  ")
            }
            line.append(r.text)
            box.addView(ui.text(ui.user(line), 13.5f, C.DIM).apply {
                maxLines = 4; ellipsize = TextUtils.TruncateAt.END; setPadding(0, c.dp(3), 0, 0)
            })
        }
        NotifBuffer.image(r.key)?.let { bmp ->
            box.addView(android.widget.ImageView(c).apply {
                setImageBitmap(bmp)
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { cornerRadius = c.dpf(14f); setColor(C.SURFACE_HI) }
                clipToOutline = true
                contentDescription = tr("Photo")
                setOnClickListener { host.open(r) }
            }, lin(MATCH, minOf(c.dp(220), (c.dp(300) * bmp.height / maxOf(1, bmp.width))).coerceAtLeast(c.dp(90)), top = c.dp(8)))
        }
        val link = firstLink(r)
        if (link != null || r.reply != null || r.replyAll != null || r.markRead != null ||
            r.quickActions.isNotEmpty() || !r.key.startsWith("glint-test-"))
            box.addView(replyArea(c, ui, g, r, host, link))

        // A tap is a tap: it opens on release no matter how long the finger rested, and a finger
        // that wanders a little still counts. Only a clear sideways drag becomes a swipe-to-clear.
        val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop.toFloat()
        var x0 = 0f; var y0 = 0f; var swiping = false; var dragged = false
        // holding the name opens the same list as More; a hold is never also a tap
        var held = false
        val hold = Runnable {
            box.findViewWithTag<View>(MORE)?.let { held = true; Haptics.click(c); box.alpha = 1f; toggleMore(it) }
        }
        box.setOnClickListener { host.open(r) }
        box.setOnTouchListener { v, ev ->
            val dx = ev.rawX - x0; val dy = ev.rawY - y0
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = ev.rawX; y0 = ev.rawY; swiping = false; dragged = false; held = false; v.alpha = 0.85f
                    if (ev.y <= top.bottom + c.dp(6)) v.postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!swiping) {
                        if (abs(dx) > slop && abs(dx) > abs(dy)) {
                            swiping = true; v.parent?.requestDisallowInterceptTouchEvent(true)
                        } else if (abs(dx) > slop || abs(dy) > slop) dragged = true
                        if (swiping || dragged) v.removeCallbacks(hold)
                    }
                    if (swiping) { v.translationX = dx; v.alpha = 1f - min(0.7f, abs(dx) / c.dpf(300f)) }
                }
                MotionEvent.ACTION_UP -> {
                    v.alpha = 1f
                    v.removeCallbacks(hold)
                    if (swiping && abs(dx) > c.dpf(90f)) {
                        v.animate().translationX(dx * 2.2f).alpha(0f).setDuration(140)
                            .withEndAction { host.cleared(r) }.start()
                    } else if (held && !swiping) {
                        // the list is open now; lifting the finger does nothing more
                    } else if (!swiping && !dragged) {
                        v.performClick()   // the click listener above opens the message
                    } else v.animate().translationX(0f).setDuration(140).start()
                }
                MotionEvent.ACTION_CANCEL -> { v.removeCallbacks(hold); v.alpha = 1f; v.animate().translationX(0f).setDuration(140).start() }
            }
            true
        }
        return FrameLayout(c).apply { addView(box); setPadding(0, c.dp(8), 0, 0) }
    }
}

/** A parked glow: the app's icon in a ring of its colour, with an unread count. */
@SuppressLint("ViewConstructor")
class BubbleView(c: Context, val id: String) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val ring = IntArray(2)
    private val ringStops = floatArrayOf(0.55f, 1f)
    private var ringShader: Shader? = null
    private var ringColor = 0
    private var ringRadius = 0f
    /** This bubble's own copy of the app icon. */
    private var icon: android.graphics.drawable.Drawable? = null
    private var iconPkg: String? = null

    @SuppressLint("DrawAllocation")
    override fun onDraw(cv: Canvas) {
        val g = Store.get(id) ?: return
        val r = width / 2f
        val col = g.color
        // the shader only changes when the size or the glow colour does
        val shader = ringShader
        if (shader == null || ringColor != col || ringRadius != r) {
            ring[0] = Color.argb(170, Color.red(col), Color.green(col), Color.blue(col))
            ring[1] = Color.argb(0, Color.red(col), Color.green(col), Color.blue(col))
            ringShader = RadialGradient(r, r, r, ring, ringStops, Shader.TileMode.CLAMP)
            ringColor = col
            ringRadius = r
        }
        p.shader = ringShader
        cv.drawCircle(r, r, r, p)
        p.shader = null
        p.color = C.SURFACE
        cv.drawCircle(r, r, r * 0.68f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(1.6f); p.color = col
        cv.drawCircle(r, r, r * 0.68f, p)
        p.style = Paint.Style.FILL
        val pkg = g.pkgs.first()
        if (iconPkg != pkg) { icon = Apps.icon(pkg); iconPkg = pkg }
        icon?.let {
            val s = (r * 0.5f).toInt()
            it.setBounds((r - s).toInt(), (r - s).toInt(), (r + s).toInt(), (r + s).toInt())
            it.draw(cv)
        }
        val n = NotifBuffer.unreadCount(id)
        val desc = StringBuilder(g.label).append(". ")
            .append(if (n == 1) tr("1 new message") else trf("%d new messages", n))
            .append(". ").append(tr("Tap to open"))
        if (contentDescription?.toString() != desc.toString()) contentDescription = desc
        if (n > 0) {
            val br = context.dpf(9f)
            val bx = width - br - context.dpf(2f); val by = br + context.dpf(2f)
            p.color = C.TEXT; cv.drawCircle(bx, by, br, p)
            tp.color = C.INK; tp.textSize = context.dpf(11f)
            cv.drawText(if (n > 9) "9+" else n.toString(), bx, by + context.dpf(4f), tp)
        }
    }
}
