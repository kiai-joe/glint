package app.glint

import android.annotation.SuppressLint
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
        /** Send [text] as a reply. Returns false if the app refused it. */
        fun reply(row: NotifBuffer.Row, text: String): Boolean
        /** Fire the app's own "Mark as read". Returns false if it refused. */
        fun markRead(row: NotifBuffer.Row): Boolean
        /** The reply box wants (or no longer wants) the keyboard. */
        fun keyboard(field: android.widget.EditText?)
    }

    private class MaxScroll(c: Context, val maxH: Int) : ScrollView(c) {
        override fun onMeasure(w: Int, h: Int) =
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
    }

    @SuppressLint("ClickableViewAccessibility")
    fun build(c: Context, g: Glow, host: Host): View {
        val ui = Ui(c)
        val card = ui.vbox().apply {
            background = GradientDrawable().apply {
                cornerRadius = c.dpf(28f)
                setColor(0xF516161A.toInt())
                setStroke(c.dp(1), (0x66000000 or (g.color and 0x00FFFFFF)))
            }
            setPadding(c.dp(18), c.dp(16), c.dp(18), c.dp(14))
            elevation = c.dpf(12f)
        }

        val rows = NotifBuffer.rows(g.id)

        // header
        val head = ui.hbox()
        head.addView(ui.icon(g.pkgs.first(), 30))
        val col = ui.vbox().apply { setPadding(c.dp(12), 0, c.dp(8), 0) }
        col.addView(ui.text(ui.user(g.label), 24f, C.TEXT, F.display).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
        col.addView(ui.dim(
            if (rows.isEmpty()) tr("Nothing new") else trf("%d new · tap to open, swipe to clear", rows.sumOf { maxOf(1, it.thread.size + it.earlier) }), 12.5f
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

        // rows
        val list = ui.vbox().apply { setPadding(0, c.dp(8), 0, 0) }
        if (rows.isEmpty()) {
            list.addView(ui.dim("Nothing waiting here.", 14f).apply { setPadding(0, c.dp(12), 0, c.dp(12)) })
        } else for (r in rows) list.addView(row(c, ui, g, r, host))
        val maxH = (c.resources.displayMetrics.heightPixels * 0.55f).toInt()
        card.addView(MaxScroll(c, maxH).apply { isVerticalScrollBarEnabled = false; addView(list) })

        // footer
        val foot = ui.hbox().apply { setPadding(c.dp(2), c.dp(12), c.dp(2), 0) }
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

    /** Up to five unread messages of the conversation, oldest first, beside a thin line in the glow's colour. */
    private fun threadView(c: Context, ui: Ui, g: Glow, r: NotifBuffer.Row): View {
        val wrap = ui.hbox().apply { gravity = android.view.Gravity.TOP; setPadding(0, c.dp(6), 0, 0) }
        wrap.addView(View(c).apply {
            background = GradientDrawable().apply { cornerRadius = c.dpf(2f); setColor((0x99000000.toInt()) or (g.color and 0x00FFFFFF)) }
        }, lin(c.dp(2), MATCH, end = c.dp(10)))
        val col = ui.vbox()
        if (r.earlier > 0) col.addView(ui.dim(trf(if (r.earlier == 1) "+%d earlier message" else "+%d earlier messages", r.earlier), 11.5f).apply {
            setPadding(0, 0, 0, c.dp(4))
        })
        r.thread.forEachIndexed { i, m ->
            val newest = i == r.thread.lastIndex
            val line = android.text.SpannableStringBuilder()
            if (r.groupChat && !m.sender.isNullOrBlank()) {
                line.append(m.sender)
                line.setSpan(FontSpan(F.medium), 0, line.length, 0)
                line.setSpan(android.text.style.ForegroundColorSpan(C.TEXT), 0, line.length, 0)
                line.append("  ")
            }
            line.append(m.text)
            col.addView(ui.text(line, 13.5f, if (newest) 0xFFE2E2E8.toInt() else 0xFFB4B4BC.toInt()).apply {
                maxLines = if (newest) 4 else 2; ellipsize = TextUtils.TruncateAt.END
                setPadding(0, if (i == 0) 0 else c.dp(5), 0, 0)
            })
        }
        wrap.addView(col, lin(0, WRAP, 1f))
        return wrap
    }

    /** Link, Reply and Mark read chips; Reply opens an inline text box with a send button. */
    private fun replyArea(c: Context, ui: Ui, g: Glow, r: NotifBuffer.Row, host: Host, link: String?): View {
        val holder = FrameLayout(c).apply { setPadding(0, c.dp(10), 0, 0) }
        val actions = ui.vbox()
        if (link != null) actions.addView(ui.chipButton("Open link", R.drawable.lc_external_link) {
            host.openLink(link)
        }, lin(WRAP, WRAP))
        // Reply and Mark read sit side by side
        val chips = ui.hbox()
        if (link != null) chips.setPadding(0, c.dp(8), 0, 0)
        val chip = ui.chipButton("Reply", R.drawable.lc_reply) {}
        if (r.reply != null) chips.addView(chip, lin(WRAP, WRAP, end = c.dp(8)))
        val readChip = ui.chipButton("Mark read", R.drawable.lc_check_check) {}
        if (r.markRead != null) chips.addView(readChip, lin(WRAP, WRAP))
        if (chips.childCount > 0) actions.addView(chips, lin(WRAP, WRAP))
        holder.addView(actions, FrameLayout.LayoutParams(WRAP, WRAP))

        val bar = ui.hbox().apply {
            visibility = View.GONE
            background = GradientDrawable().apply { cornerRadius = c.dpf(22f); setColor(0xFF2A2A31.toInt()) }
            setPadding(c.dp(14), c.dp(2), c.dp(4), c.dp(2))
        }
        val field = android.widget.EditText(c).apply {
            hint = trf("Reply to %s", r.title.ifBlank { Apps.label(r.pkg) })
            setHintTextColor(C.FAINT); setTextColor(C.TEXT); typeface = F.body
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            background = null
            maxLines = 4
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(0, c.dp(10), c.dp(8), c.dp(10))
        }
        bar.addView(field, lin(0, WRAP, 1f))
        val send = FrameLayout(c).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(g.color) }
            addView(ui.lucide(R.drawable.lc_send_horizontal, 18, C.INK),
                FrameLayout.LayoutParams(c.dp(18), c.dp(18), android.view.Gravity.CENTER))
            contentDescription = tr("Send")
        }
        bar.addView(send, lin(c.dp(40), c.dp(40)))
        holder.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP))

        val status = ui.dim("", 12.5f).apply { visibility = View.GONE; setPadding(c.dp(4), c.dp(6), 0, 0) }
        val outer = ui.vbox()
        outer.addView(holder)
        outer.addView(status)

        chip.setOnClickListener {
            actions.visibility = View.GONE
            bar.visibility = View.VISIBLE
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
            val ok = host.reply(r, text)
            host.keyboard(null)
            if (ok) {
                bar.visibility = View.GONE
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

    @SuppressLint("ClickableViewAccessibility")
    private fun row(c: Context, ui: Ui, g: Glow, r: NotifBuffer.Row, host: Host): View {
        val box = ui.vbox().apply {
            background = GradientDrawable().apply { cornerRadius = c.dpf(18f); setColor(0xFF202026.toInt()) }
            setPadding(c.dp(14), c.dp(12), c.dp(14), c.dp(12))
        }
        val top = ui.hbox()
        if (g.group) top.addView(ui.icon(r.pkg, 18).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = c.dp(8)
        })
        top.addView(ui.text(ui.user(r.title.ifBlank { Apps.label(r.pkg) }), 15f, C.TEXT, F.medium).apply {
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        }, lin(0, WRAP, 1f))
        top.addView(ui.dim(timeAgo(r.at), 11.5f).apply { setPadding(c.dp(10), 0, 0, 0) })
        box.addView(top)
        if (r.thread.size > 1) box.addView(threadView(c, ui, g, r))
        else if (r.text.isNotBlank()) box.addView(ui.text(ui.user(r.text), 13.5f, 0xFFC4C4CB.toInt()).apply {
            maxLines = 4; ellipsize = TextUtils.TruncateAt.END; setPadding(0, c.dp(3), 0, 0)
        })
        NotifBuffer.image(r.key)?.let { bmp ->
            box.addView(android.widget.ImageView(c).apply {
                setImageBitmap(bmp)
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { cornerRadius = c.dpf(14f); setColor(0xFF2A2A31.toInt()) }
                clipToOutline = true
                contentDescription = tr("Photo")
                setOnClickListener { host.open(r) }
            }, lin(MATCH, minOf(c.dp(220), (c.dp(300) * bmp.height / maxOf(1, bmp.width))).coerceAtLeast(c.dp(90)), top = c.dp(8)))
        }
        val link = firstLink(r)
        if (link != null || r.reply != null || r.markRead != null)
            box.addView(replyArea(c, ui, g, r, host, link))

        var x0 = 0f; var y0 = 0f; var swiping = false; var t0 = 0L
        box.setOnTouchListener { v, ev ->
            val dx = ev.rawX - x0; val dy = ev.rawY - y0
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = ev.rawX; y0 = ev.rawY; swiping = false; t0 = ev.eventTime; v.alpha = 0.85f }
                MotionEvent.ACTION_MOVE -> {
                    if (!swiping && abs(dx) > c.dpf(10f) && abs(dx) > abs(dy)) {
                        swiping = true; v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (swiping) { v.translationX = dx; v.alpha = 1f - min(0.7f, abs(dx) / c.dpf(300f)) }
                }
                MotionEvent.ACTION_UP -> {
                    v.alpha = 1f
                    if (swiping && abs(dx) > c.dpf(90f)) {
                        v.animate().translationX(dx * 2.2f).alpha(0f).setDuration(140)
                            .withEndAction { host.cleared(r) }.start()
                    } else if (!swiping && ev.eventTime - t0 < 400 && abs(dy) < c.dpf(10f)) {
                        host.open(r)
                    } else v.animate().translationX(0f).setDuration(140).start()
                }
                MotionEvent.ACTION_CANCEL -> { v.alpha = 1f; v.animate().translationX(0f).setDuration(140).start() }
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
        Apps.icon(g.pkgs.first())?.let {
            val s = (r * 0.5f).toInt()
            it.setBounds((r - s).toInt(), (r - s).toInt(), (r + s).toInt(), (r + s).toInt())
            it.draw(cv)
        }
        val n = NotifBuffer.count(id)
        if (n > 0) {
            val br = context.dpf(9f)
            val bx = width - br - context.dpf(2f); val by = br + context.dpf(2f)
            p.color = C.TEXT; cv.drawCircle(bx, by, br, p)
            tp.color = C.INK; tp.textSize = context.dpf(11f)
            cv.drawText(if (n > 9) "9+" else n.toString(), bx, by + context.dpf(4f), tp)
        }
    }
}
