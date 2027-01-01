package app.glint

import android.annotation.SuppressLint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

/** Moves the item at [from] to [to]; the list comes back unchanged for places it doesn't have. */
fun <T> moved(list: List<T>, from: Int, to: Int): List<T> {
    if (from !in list.indices || to !in list.indices || from == to) return list
    return list.toMutableList().also { it.add(to, it.removeAt(from)) }
}

/** Puts the glows on the Glows tab in the order that suits: drag by the grip, or tap to send one to the top. */
class OrderActivity : Page() {
    private lateinit var card: Card
    private var dragging = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ui.vbox()
        root.addView(ui.back(this, title = "Order of glows", size = 26f))
        root.addView(ui.dim("Drag a glow by its handle, or tap it to send it to the top.", 14f), lin(top = dp(6), bottom = dp(14), start = dp(4)))
        card = ui.card()
        root.addView(card)
        scaffold(root)
        render()
    }

    private fun move(from: Int, to: Int) {
        Store.reorder(moved(Store.all().map { it.id }, from, to))
        render()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun render() {
        card.clearRows()
        val glows = Store.all()
        glows.forEachIndexed { me, g ->
            val grip = ui.lucide(R.drawable.lc_grip, 22, C.DIM).apply {
                setPadding(dp(11), dp(11), dp(11), dp(11))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val trail = ui.hbox().apply { addView(grip, lin(dp(44), dp(44))) }
            val row = ui.item(null, ui.user(g.label), null, trail, leading = ui.icon(g.pkgs.first(), 38)) {
                if (me > 0 && !dragging) { Haptics.click(this); move(me, 0) }
            }
            // the same moves for screen readers, which can't drag
            row.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    if (me > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.glint_move_up, tr("Move up")))
                    if (me < glows.lastIndex) info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.glint_move_down, tr("Move down")))
                }
                override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
                    R.id.glint_move_up -> { move(me, me - 1); true }
                    R.id.glint_move_down -> { move(me, me + 1); true }
                    else -> super.performAccessibilityAction(host, action, args)
                }
            }
            grip.setOnTouchListener(Drag(row, me))
            card.add(row)
        }
    }

    /** Follows the finger with one row while the others make room. Rows are all the same height. */
    private inner class Drag(private val row: View, private val me: Int) : View.OnTouchListener {
        private var y0 = 0f
        private var target = me
        private val rows get() = (0 until card.childCount step 2).map { card.getChildAt(it) }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val all = rows
            val step = if (all.size > 1) (all[1].top - all[0].top).toFloat() else row.height.toFloat()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true; y0 = e.rawY; target = me
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    for (i in 1 until card.childCount step 2) card.getChildAt(i).alpha = 0f
                    row.elevation = dpf(8f)
                    row.background = GradientDrawable().apply { cornerRadius = dpf(16f); setColor(C.SURFACE_HI) }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (e.rawY - y0).coerceIn(-me * step, (all.lastIndex - me) * step)
                    row.translationY = dy
                    val t = (me + Math.round(dy / step)).coerceIn(0, all.lastIndex)
                    if (t != target) {
                        target = t; Haptics.tick(row.context)
                        all.forEachIndexed { i, r ->
                            if (i != me) r.animate().translationY(when (i) {
                                in (me + 1)..t -> -step
                                in t until me -> step
                                else -> 0f
                            }).setDuration(150).start()
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    val to = if (e.actionMasked == MotionEvent.ACTION_UP) target else me
                    // rebuild once this touch is over: removing a view in the middle of its own touch can crash
                    row.animate().translationY((to - me) * step).setDuration(140).withEndAction {
                        row.post { dragging = false; if (!isDestroyed) move(me, to) }
                    }.start()
                }
            }
            return true
        }
    }
}
