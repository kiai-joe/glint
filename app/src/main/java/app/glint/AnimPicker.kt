package app.glint

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Every animation, each as a moving strip in the glow's colour with its name and what it does. */
class AnimPickerActivity : Page() {
    companion object {
        fun intent(c: Context, id: String) = Intent(c, AnimPickerActivity::class.java).putExtra("id", id)
    }

    private lateinit var g: Glow
    private val rows = ArrayList<Pair<String, LinearLayout>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        g = Store.get(intent.getStringExtra("id")) ?: run { finish(); return }
        val root = ui.vbox()
        root.addView(ui.back(this, title = tr("Animation"), size = 26f))
        root.addView(ui.dim(trf("%1\$d ways for %2\$s to glow. Each one is shown in its colour.", Anims.ALL.size, ui.user(g.label)), 14f),
            lin(top = dp(4), bottom = dp(18)))
        val card = ui.card()
        for (a in Anims.ALL) {
            val row = ui.hbox().apply {
                setPadding(dp(14), dp(12), dp(16), dp(12))
                minimumHeight = dp(72)
            }
            val strip = FrameLayout(this).apply {
                background = GradientDrawable().apply { cornerRadius = dpf(12f); setColor(C.BG) }
                clipToOutline = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(MiniAnimView(this@AnimPickerActivity, a, g.color), FrameLayout.LayoutParams(MATCH, MATCH))
            }
            row.addView(strip, lin(dp(84), dp(52)))
            val col = ui.vbox().apply { setPadding(dp(14), 0, dp(10), 0) }
            col.addView(ui.text(tr(a), 15.5f, C.TEXT, F.medium))
            col.addView(ui.dim(tr(Anims.DESC[a] ?: ""), 13f).apply { setPadding(0, dp(2), 0, 0) })
            row.addView(col, lin(0, WRAP, 1f))
            row.addView(CheckMark(this).apply { tag = "check" })
            row.setOnClickListener { choose(a) }
            rows.add(a to row)
            card.add(row)
        }
        root.addView(card)
        scaffold(root, ui.button("Done", iconRes = R.drawable.lc_check) { finish() })
        paint()
    }

    private fun choose(a: String) {
        g.animation = a
        Store.save(g)
        GlowController.glowChanged(g.id)
        paint()
    }

    private fun paint() {
        for ((a, row) in rows) {
            val on = a == g.animation
            (row.findViewWithTag<View>("check") as? CheckMark)?.checked = on
            row.isSelected = on
            row.contentDescription = tr(a) + ". " + tr(Anims.DESC[a] ?: "") + if (on) ". " + tr("Selected") else ""
            row.background = if (on) GradientDrawable().apply { setColor(0x14F6C66E) } else null
        }
    }
}
