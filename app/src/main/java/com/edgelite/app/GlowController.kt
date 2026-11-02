package com.edgelite.app

import android.annotation.SuppressLint
import androidx.core.app.NotificationManagerCompat
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

object GlowController {

    private lateinit var ctx: Context
    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val strips = HashMap<String, Strip>()
    private var scrim: View? = null
    private var panel: LinearLayout? = null
    private var panelPkg: String? = null

    class Strip(val app: EdgeApp, val holder: FrameLayout, val lp: WindowManager.LayoutParams) {
        var lastArrive: Long = SystemClock.elapsedRealtime()
    }

    private val frame = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            for ((pkg, s) in strips.entries.toList()) {
                s.holder.invalidate()
                if (now - s.lastArrive > 10 * 60 * 1000L) hide(pkg)
            }
            handler.postDelayed(this, 33)
        }
    }

    fun init(c: Context) {
        if (::ctx.isInitialized) return
        ctx = c
        wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        handler.post(frame)
    }

    fun canDraw(): Boolean = Settings.canDrawOverlays(ctx)

    fun hasNotificationAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun ready(): Boolean = hasNotificationAccess() && canDraw()

    fun arrive(pkg: String) {
        init(ctx)
        val app = Store.byPkg(pkg) ?: return
        if (!app.enabled) return
        strips[pkg]?.lastArrive = SystemClock.elapsedRealtime()
        if (panelPkg == pkg) refreshPanel()
        if (strips[pkg] == null) buildStrip(app)?.let { strips[pkg] = it }
    }

    fun hide(pkg: String) {
        val s = strips.remove(pkg) ?: return
        runCatching { wm.removeView(s.holder) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildStrip(app: EdgeApp): Strip? {
        if (!canDraw()) return null
        val bleed = Screen.dp(ctx, app.bloom)
        val screenW = Screen.screenW(ctx).toFloat()
        val screenH = Screen.screenH(ctx).toFloat()
        val vertical = app.edge < 2
        val primary = if (vertical) screenH else screenW
        val stripLen = app.length * primary
        val winLen = stripLen + bleed * 2f
        val winThick = Screen.dp(ctx, app.thickness) + bleed * 2f
        val winW = if (vertical) winThick else winLen
        val winH = if (vertical) winLen else winThick

        val glow = GlowView(ctx, app, stripLen)
        glow.arrivalAt = SystemClock.elapsedRealtime()
        val holder = FrameLayout(ctx)
        holder.addView(
            glow,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        val lp = WindowManager.LayoutParams(
            winW.toInt(), winH.toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        )
        applyBasePosition(lp, app, bleed, stripLen, screenW, screenH)
        lp.gravity = Gravity.TOP or Gravity.START

        var downX = 0f; var downY = 0f; var t0 = 0L; var mode = 0
        var downLpX = 0; var downLpY = 0
        holder.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x; downY = ev.y
                    t0 = SystemClock.elapsedRealtime()
                    mode = 0
                    downLpX = lp.x; downLpY = lp.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (mode == 0) {
                        val dx = ev.x - downX
                        val dy = ev.y - downY
                        val inward = if (vertical) dx * (if (app.edge == 0) 1 else -1) else dy * (if (app.edge == 2) 1 else -1)
                        val along = if (vertical) dy else dx
                        if (abs(inward) > Screen.dp(ctx, 16) && abs(along) < Screen.dp(ctx, 40)) mode = 3
                        else if (SystemClock.elapsedRealtime() - t0 > 380 && abs(along) > Screen.dp(ctx, 4) && abs(inward) < Screen.dp(ctx, 40)) mode = 2
                    }
                    when (mode) {
                        2 -> {
                            if (vertical) lp.y = clamp(downLpY + (ev.y - downY).toInt(), -bleed.toInt(), (primary.toInt() - stripLen.toInt()))
                            else lp.x = clamp(downLpX + (ev.x - downX).toInt(), -bleed.toInt(), (primary.toInt() - stripLen.toInt()))
                            runCatching { wm.updateViewLayout(holder, lp) }
                        }
                        3 -> {
                            val inward = if (vertical) (ev.x - downX) * (if (app.edge == 0) 1 else -1) else (ev.y - downY) * (if (app.edge == 2) 1 else -1)
                            if (inward > Screen.dp(ctx, 110)) {
                                openPeek(app.pkg)
                                mode = 4
                                return@setOnTouchListener true
                            }
                            runCatching { wm.updateViewLayout(holder, lp) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dt = SystemClock.elapsedRealtime() - t0
                    when {
                        mode == 4 -> Unit
                        mode == 0 && dt < 320 -> openPeek(app.pkg)
                        mode == 2 -> {
                            val maxSpan = (primary - stripLen).toInt()
                            Store.byPkg(app.pkg)?.let {
                                val f = if (vertical)
                                    (lp.y + bleed) / maxSpan.toFloat()
                                else
                                    (lp.x + bleed) / maxSpan.toFloat()
                                it.position = ((f.coerceIn(0.05f, 1f) * 100f).toInt() / 100f)
                                Store.add(it)
                            }
                            rebuildStrip(app)
                        }
                        mode == 3 -> rebuildStrip(app)
                    }
                    true
                }
                else -> false
            }
        }

        return runCatching { wm.addView(holder, lp); Strip(app, holder, lp) }
            .getOrElse { null }
    }

    private fun applyBasePosition(
        lp: WindowManager.LayoutParams, app: EdgeApp,
        bleedF: Float, stripLenF: Float, screenW: Float, screenH: Float
    ) {
        val vertical = app.edge < 2
        val primary = if (vertical) screenH else screenW
        val bleed = bleedF
        val span = (primary - stripLenF)
        if (vertical) {
            lp.y = (app.position * span - bleed).toInt()
            lp.x = if (app.edge == 0) 0 else (screenW - (winThickF(app, bleedF))).toInt()
        } else {
            lp.x = (app.position * span - bleed).toInt()
            lp.y = if (app.edge == 2) 0 else (screenH - winThickF(app, bleedF)).toInt()
        }
    }

    private fun winThickF(app: EdgeApp, bleed: Float): Float =
        Screen.dp(ctx, app.thickness) + bleed * 2f

    private fun rebuildStrip(app: EdgeApp) {
        val s = strips.remove(app.pkg) ?: return
        runCatching { wm.removeView(s.holder) }
        buildStrip(app)?.let { strips[app.pkg] = it }
    }

    private fun clamp(v: Int, lo: Int, hi: Int): Int = if (v < lo) lo else if (v > hi) hi else v

    // ---------- peek panel ----------

    fun openPeek(pkg: String) {
        val app = Store.byPkg(pkg) ?: return
        closePanel()
        panelPkg = pkg

        val s = View(ctx).apply {
            setBackgroundColor(Color.argb(119, 0, 0, 0))
            setOnTouchListener { _, _ -> closePanel(); true }
        }
        scrim = s
        val slim = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        if (canDraw()) runCatching { wm.addView(s, slim) }

        val p = buildPanel(app)
        panel = p
        val lp = panelLp(app)
        if (canDraw()) {
            runCatching { wm.addView(p, lp) }
            p.post {
                val vertical = app.edge < 2
                val fromX = if (vertical) (if (app.edge == 0) -p.width.toFloat() else p.width.toFloat()) else 0f
                val fromY = if (!vertical) (if (app.edge == 2) -p.height.toFloat() else p.height.toFloat()) else 0f
                p.translationX = fromX; p.translationY = fromY
                p.animate().translationX(0f).translationY(0f).setDuration(160).start()
            }
        }
    }

    private fun panelLp(app: EdgeApp): WindowManager.LayoutParams {
        val vertical = app.edge < 2
        val gravity = if (vertical)
            Gravity.CENTER_VERTICAL or if (app.edge == 0) Gravity.START else Gravity.END
        else
            Gravity.CENTER_HORIZONTAL or if (app.edge == 2) Gravity.TOP else Gravity.BOTTOM
        val lp = WindowManager.LayoutParams(
            minOf((Screen.screenW(ctx) * 0.92f).toInt(), Screen.dp(ctx, 360).toInt()),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = gravity
        lp.x = 0
        lp.y = 0
        return lp
    }

    private fun refreshPanel() {
        val pkg = panelPkg ?: return
        val app = Store.byPkg(pkg) ?: return
        panel?.let { runCatching { wm.removeView(it) } }
        panel = buildPanel(app)
        if (canDraw()) runCatching { wm.addView(panel, panelLp(app)) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPanel(app: EdgeApp): LinearLayout {
        val pad = Screen.dp(ctx, 18).toInt()
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = Screen.dp(ctx, 30)
            setColor(0xCC15151C.toInt())
            setStroke(Screen.dpF(ctx, 1.2f).toInt(), (0xB0000000.toInt() or (app.color and 0x00FFFFFF)))
        }
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(ctx).apply {
            text = app.label
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(app.color)
        }
        val sub = TextView(ctx).apply {
            text = "Preview · swipe a row to clear it"
            textSize = 12f
            setTextColor(Color.parseColor("#9A9AA5"))
        }
        val close = TextView(ctx).apply {
            text = "✕"
            textSize = 16f
            setTextColor(Color.parseColor("#EDEDF2"))
            setPadding(Screen.dp(ctx, 14).toInt(), 0, Screen.dp(ctx, 6).toInt(), 0)
            setOnClickListener { closePanel() }
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; addView(title); addView(sub) }
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(close)
        }
        root.addView(head)

        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Screen.dp(ctx, 6).toInt(), 0, 0)
        }
        val rows = NotifBuffer.rows(app.pkg)
        if (rows.isEmpty()) {
            list.addView(TextView(ctx).apply {
                text = "Nothing waiting."
                setTextColor(Color.parseColor("#9A9AA5"))
                setPadding(0, Screen.dp(ctx, 10).toInt(), 0, Screen.dp(ctx, 10).toInt())
            })
        } else {
            for (r in rows) list.addView(rowWrap(app, r))
        }
        root.addView(list)

        root.addView(TextView(ctx).apply {
            text = "Tap or swipe the glow to peek, hold it to move it.\nTap a row to open the app."
            textSize = 12f
            isSingleLine = false
            setTextColor(Color.parseColor("#9A9AA5"))
            setPadding(0, Screen.dp(ctx, 12).toInt(), 0, 0)
        })

        val outer = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        outer.addView(root)
        return outer
    }

    private fun rowWrap(app: EdgeApp, r: NotifBuffer.Row): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Screen.dp(ctx, 20)
                setColor(0xFF24242E.toInt())
                setStroke(Screen.dp(ctx, 1).toInt(), (0x40000000.toInt() or (app.color and 0x00FFFFFF)))
            }
            setPadding(Screen.dp(ctx, 14).toInt(), Screen.dp(ctx, 12).toInt(), Screen.dp(ctx, 14).toInt(), Screen.dp(ctx, 12).toInt())
        }
        val t = TextView(ctx).apply {
            text = r.title.ifEmpty { app.label }
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#EDEDF2"))
        }
        val at = TextView(ctx).apply {
            text = DateUtils.getRelativeTimeSpanString(r.at).toString()
            textSize = 11f
            setTextColor(Color.parseColor("#9A9AA5"))
            setPadding(Screen.dp(ctx, 10).toInt(), 0, 0, 0)
        }
        val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(at)
        }
        row.addView(inner)
        if (r.text.isNotEmpty()) row.addView(TextView(ctx).apply {
            text = r.text
            textSize = 13f
            setTextColor(Color.parseColor("#C8C8D0"))
        })

        var downX = 0f; var downY = 0f; var tracked = false
        row.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x; downY = ev.y; tracked = false; false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - downX; val dy = ev.y - downY
                    if (!tracked && abs(dx) > abs(dy) && abs(dx) > Screen.dp(ctx, 8)) tracked = true
                    if (tracked) {
                        v.translationX = dx
                        true
                    } else false
                }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    val dt = ev.eventTime - ev.downTime
                    if (tracked && abs(dx) > Screen.dp(ctx, 90)) {
                        NotifBuffer.drop(r)
                        v.animate().alpha(0f).translationX(dx * 1.4f).setDuration(130).withEndAction {
                            if (NotifBuffer.rows(app.pkg).isEmpty()) {
                                closePanel(); hide(app.pkg)
                            } else refreshPanel()
                        }.start()
                    } else {
                        if (!tracked && dt < 300 && abs(dy) < Screen.dp(ctx, 10)) {
                            NotifBuffer.drop(r)
                            openFor(app)
                            if (NotifBuffer.rows(app.pkg).isEmpty()) hide(app.pkg)
                            closePanel()
                        } else {
                            v.animate().translationX(0f).setDuration(140).start()
                        }
                    }
                    true
                }
                else -> true
            }
        }
        val wrap = FrameLayout(ctx)
        wrap.addView(
            row,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Screen.dp(ctx, 8).toInt() }
        )
        return wrap
    }

    private fun openFor(app: EdgeApp) {
        runCatching {
            val launch = ctx.packageManager.getLaunchIntentForPackage(app.pkg)
            launch?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch != null) ctx.startActivity(launch)
        }
    }

    fun closePanel() {
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
        scrim?.let { runCatching { wm.removeView(it) } }
        scrim = null
        panelPkg = null
    }
}
