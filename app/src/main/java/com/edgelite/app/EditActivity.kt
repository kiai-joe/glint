package com.edgelite.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class EditActivity : AppCompatActivity() {

    private lateinit var app: EdgeApp

    companion object {
        fun intent(c: Context, pkg: String): Intent =
            Intent(c, EditActivity::class.java).putExtra("pkg", pkg)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        app = Store.byPkg(intent.getStringExtra("pkg") ?: "") ?: run {
            finish(); return
        }
        buildUi()
    }

    private fun buildUi() {
        val pad = Screen.dpF(this, 20f).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad)
        }

        val back = TextView(this).apply { text = "←"; textSize = 22f; setTextColor(Color.parseColor("#EDEDF2")) }
        back.setOnClickListener { finish() }
        val remove = TextView(this).apply {
            text = "Remove"; textSize = 15f; setTextColor(Color.parseColor("#EDEDF2"))
            setPadding(12, 8, 8, 8)
        }
        remove.setOnClickListener {
            GlowController.hide(app.pkg)
            Store.remove(app.pkg)
            finish()
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(back)
            addView(View(this@EditActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(remove)
        }
        root.addView(head)

        root.addView(TextView(this).apply {
            text = app.label
            textSize = 30f
            typeface = Typeface.SERIF
            setTextColor(Color.parseColor("#EDEDF2"))
            setPadding(0, Screen.dpF(this@EditActivity, 24f).toInt(), 0, 0)
        })

        section(root, "Edge")
        root.addView(
            Ui.pillRow(
                this,
                listOf("Left", "Right", "Top", "Bottom"),
                app.edge
            ) { i -> app.edge = i; apply() }
        )

        section(root, "Colour")
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        GlowPalette.swatches.forEachIndexed { i, c ->
            val v = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(
                        Screen.dpF(this@EditActivity, if (app.color == c) 4f else 1f).toInt(),
                        if (app.color == c) 0xFFFFFFFF.toInt() else Color.TRANSPARENT
                    )
                }
                setOnClickListener {
                    app.color = c
                    apply()
                    (parent as? ViewGroup)?.let { buildUi() }
                }
            }
            colorRow.addView(
                v,
                LinearLayout.LayoutParams(
                    Screen.dpF(this@EditActivity, 38f).toInt(), Screen.dpF(this@EditActivity, 38f).toInt()
                ).apply { rightMargin = Screen.dpF(this@EditActivity, 10f).toInt() }
            )
        }
        root.addView(colorRow)

        section(root, "Animation", tag = "+ Pro")
        val animRow = Ui.pillRow(
            this,
            Anims.ALL,
            Anims.ALL.indexOf(app.animation)
        ) { i ->
            app.animation = Anims.ALL[i]
            apply()
            desc.text = Anims.DESC[app.animation]
        }
        root.addView(Ui.pillRowScroll(this, animRow))
        desc = TextView(this).apply {
            text = Anims.DESC[app.animation]
            textSize = 13f
            setTextColor(Color.parseColor("#9A9AA5"))
            setPadding(0, Screen.dpF(this@EditActivity, 8f).toInt(), 0, 0)
        }
        root.addView(desc)

        section(root, "Shape")
        slider(root, "Position", (app.position * 100).toInt(), 0, 100) { v ->
            app.position = v / 100f; label("posV", "$v%"); apply()
        }
        slider(root, "Length", (app.length * 100).toInt(), 2, 100) { v ->
            app.length = v / 100f; label("lenV", "$v%"); apply()
        }
        slider(root, "Thickness", app.thickness, 2, 40) { v ->
            app.thickness = v; label("thickV", "$v dp"); apply()
        }
        slider(root, "Bloom", app.bloom, 4, 60) { v ->
            app.bloom = v; label("bloomV", "$v dp"); apply()
        }

        val tryBtn = TextView(this).apply {
            text = "Try it on this phone"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#100C0A"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Screen.dpF(this@EditActivity, 28f)
                setColor(Color.parseColor("#EDEDF2"))
            }
            setPadding(0, Screen.dpF(this@EditActivity, 16f).toInt(), 0, Screen.dpF(this@EditActivity, 16f).toInt())
            setOnClickListener {
                Store.add(app)
                GlowController.arrive(app.pkg)
            }
        }
        root.addView(
            tryBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Screen.dpF(this@EditActivity, 18f).toInt()
            }
        )

        val done = TextView(this).apply {
            text = "Done"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#EDEDF2"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Screen.dpF(this@EditActivity, 28f)
                setColor(Color.parseColor("#1D1D26"))
                setStroke(Screen.dpF(this@EditActivity, 1f).toInt(), Color.parseColor("#2A2A33"))
            }
            setPadding(0, Screen.dpF(this@EditActivity, 16f).toInt(), 0, Screen.dpF(this@EditActivity, 16f).toInt())
            setOnClickListener { Store.add(app); finish() }
        }
        root.addView(
            done,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Screen.dpF(this@EditActivity, 10f).toInt()
            }
        )

        val sv = androidx.core.widget.NestedScrollView(this)
        sv.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(sv)
        Ui.insets(this, sv, Screen.dpF(this, 6f).toInt())
    }

    private lateinit var desc: TextView
    private val labels = HashMap<String, TextView>()

    private fun label(id: String, text: String) {
        labels[id]?.text = text
    }

    private fun apply() {
        Store.add(app)
        if (GlowController.canDraw()) {
            GlowController.hide(app.pkg)
            GlowController.arrive(app.pkg)
        }
    }

    private fun section(parent: ViewGroup, title: String, tag: String? = null) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(Color.parseColor("#9A9AA5"))
            setPadding(0, Screen.dpF(this@EditActivity, 22f).toInt(), 0, Screen.dpF(this@EditActivity, 12f).toInt())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (tag != null) row.addView(TextView(this).apply {
            text = tag
            textSize = 12f
            setTextColor(Color.parseColor("#9A9AA5"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Screen.dpF(this@EditActivity, 16f)
                setColor(Color.parseColor("#1D1D26"))
            }
            setPadding(Screen.dpF(this@EditActivity, 10f).toInt(), 4, Screen.dpF(this@EditActivity, 10f).toInt(), 4)
        })
        parent.addView(row)
        parent.addView(
            divider(),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Screen.dpF(this, 1f).toInt()
            )
        )
    }

    private fun slider(
        parent: ViewGroup, name: String, value: Int, min: Int, max: Int,
        onChange: (Int) -> Unit
    ) {
        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(TextView(this).apply {
            text = name
            textSize = 17f
            setTextColor(Color.parseColor("#EDEDF2"))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val lbl = TextView(this).apply {
            text = when (name) {
                "Position" -> "$value%"
                "Length" -> "$value%"
                else -> "$value dp"
            }
            textSize = 15f
            setTextColor(Color.parseColor("#EDEDF2"))
            id = View.generateViewId()
        }
        when (name) {
            "Position" -> labels["posV"] = lbl
            "Length" -> labels["lenV"] = lbl
            "Thickness" -> labels["thickV"] = lbl
            else -> labels["bloomV"] = lbl
        }
        titleRow.addView(lbl)
        parent.addView(titleRow)

        val seek = SeekBar(this)
        seek.progress = value
        seek.setMin(min)
        seek.setMax(max)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    lbl.text = when (name) {
                        "Position" -> "$p%"
                        "Length" -> "$p%"
                        else -> "$p dp"
                    }
                    onChange(p)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        parent.addView(seek)
    }

    private fun divider(): View {
        return View(this).apply {
            setBackgroundColor(Color.parseColor("#2A2A33"))
        }
    }

    private fun scrollView(v: View): android.widget.HorizontalScrollView =
        android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(
                v,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
}
