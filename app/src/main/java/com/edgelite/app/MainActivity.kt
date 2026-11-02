package com.edgelite.app

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var statusDot: View
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        GlowController.init(this)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Screen.dpF(this@MainActivity, 20f).toInt(), Screen.dpF(this@MainActivity, 12f).toInt(), Screen.dpF(this@MainActivity, 20f).toInt(), 0)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 26f
            typeface = Typeface.SERIF
            setTextColor(Color.parseColor("#EDEDF2"))
        }
        val chip = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Screen.dp(this@MainActivity, 30)
                setColor(Color.parseColor("#1D1D26"))
                setStroke(Screen.dp(this@MainActivity, 1).toInt(), Color.parseColor("#2A2A33"))
            }
            setPadding(Screen.dpF(this@MainActivity, 10f).toInt(), Screen.dpF(this@MainActivity, 6f).toInt(), Screen.dpF(this@MainActivity, 16f).toInt(), Screen.dpF(this@MainActivity, 6f).toInt())
            setOnClickListener { startActivity(Intent(this@MainActivity, PermissionsActivity::class.java)) }
        }
        statusDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#F5347C")) }
        }
        statusText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#EDEDF2"))
            setPadding(6, 0, 6, 0)
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(statusDot, LinearLayout.LayoutParams(Screen.dpF(this@MainActivity, 9f).toInt(), Screen.dpF(this@MainActivity, 9f).toInt()))
            addView(statusText)
        }
        chip.addView(
            chipRow,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(chip)
        root.addView(header)

        val sv = androidx.core.widget.NestedScrollView(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Screen.dpF(this@MainActivity, 24f).toInt(), 0, Screen.dpF(this@MainActivity, 24f).toInt())
        }
        sv.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        Ui.insets(this, root, Screen.dpF(this, 6f).toInt())
    }

    private fun refresh() {
        val ready = GlowController.ready()
        (statusDot.background as GradientDrawable).setColor(
            Color.parseColor(if (ready) "#3DDC84" else "#F5347C")
        )
        statusText.text = if (ready) "Ready" else "Setup needed"

        list.removeAllViews()
        heading("Apps · ${Store.all().size} free")
        if (Store.all().isEmpty()) {
            emptyHint()
        } else {
            for (a in Store.all()) list.addView(appRow(a))
        }
        list.addView(addRow())
        list.addView(permRow())
    }

    private fun heading(t: String) {
        list.addView(TextView(this).apply {
            text = t
            textSize = 13f
            setTextColor(Color.parseColor("#9A9AA5"))
            setPadding(0, Screen.dpF(this@MainActivity, 10f).toInt(), 0, Screen.dpF(this@MainActivity, 10f).toInt())
        })
    }

    private fun emptyHint() {
        list.addView(TextView(this).apply {
            text = "Light on the edge. Each app you add owns a sliver of the screen edge. When it speaks, the sliver glows. Swipe it to peek."
            textSize = 15f
            setTextColor(Color.parseColor("#9A9AA5"))
            setPadding(0, Screen.dpF(this@MainActivity, 16f).toInt(), 0, Screen.dpF(this@MainActivity, 16f).toInt())
        })
    }

    private fun appRow(a: EdgeApp): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Screen.dpF(this@MainActivity, 12f).toInt(), 0, Screen.dpF(this@MainActivity, 12f).toInt())
        }
        val icon = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#24242E")) }
            tag = a.pkg
        }
        try {
            icon.foreground = packageManager.getApplicationIcon(a.pkg)
        } catch (_: Exception) {
        }
        row.addView(icon, LinearLayout.LayoutParams(Screen.dpF(this@MainActivity, 44f).toInt(), Screen.dpF(this@MainActivity, 44f).toInt()).apply { rightMargin = Screen.dpF(this@MainActivity, 14f).toInt() })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val name = TextView(this).apply {
            text = a.label
            textSize = 16f
            setTextColor(Color.parseColor("#EDEDF2"))
        }
        val sub = TextView(this).apply {
            text = if (a.enabled) "${a.animation} · ${a.edgeName()} edge · ${(a.length * 100).toInt()}%" else "Off"
            textSize = 12f
            setTextColor(Color.parseColor("#9A9AA5"))
        }
        col.addView(name)
        col.addView(sub)
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val dot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(a.color) }
        }
        row.addView(dot, LinearLayout.LayoutParams(Screen.dpF(this@MainActivity, 11f).toInt(), Screen.dpF(this@MainActivity, 11f).toInt()).apply { rightMargin = Screen.dpF(this@MainActivity, 14f).toInt() })

        val sw = Switch(this).apply {
            isClickable = false
            isChecked = a.enabled
        }
        val toggleWrap = FrameLayout(this)
        toggleWrap.addView(sw)
        toggleWrap.setOnClickListener {
            a.enabled = !a.enabled
            Store.add(a)
            if (!a.enabled) GlowController.hide(a.pkg)
            refresh()
        }
        row.addView(toggleWrap)

        row.setOnClickListener { startActivity(EditActivity.intent(this, a.pkg)) }
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(row)
        wrap.addView(divider())
        return wrap
    }

    private fun addRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Screen.dpF(this@MainActivity, 14f).toInt(), 0, Screen.dpF(this@MainActivity, 14f).toInt())
        }
        val plus = TextView(this).apply {
            text = "+"
            textSize = 20f
            setTextColor(Color.parseColor("#EDEDF2"))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Screen.dp(this@MainActivity, 16)
                setColor(Color.parseColor("#24242E"))
                setStroke(Screen.dp(this@MainActivity, 1).toInt(), Color.parseColor("#2A2A33"))
            }
        }
        row.addView(plus, LinearLayout.LayoutParams(Screen.dpF(this@MainActivity, 44f).toInt(), Screen.dpF(this@MainActivity, 44f).toInt()).apply { rightMargin = Screen.dpF(this@MainActivity, 14f).toInt() })
        row.addView(TextView(this).apply {
            text = "Add an app"
            textSize = 16f
            setTextColor(Color.parseColor("#EDEDF2"))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.setOnClickListener { showPicker() }
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(row)
        wrap.addView(divider())
        return wrap
    }

    private fun permRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Screen.dpF(this@MainActivity, 14f).toInt(), 0, Screen.dpF(this@MainActivity, 14f).toInt())
        }
        row.addView(TextView(this).apply {
            text = if (GlowController.ready()) "Permissions" else "Permissions needed"
            textSize = 14f
            setTextColor(Color.parseColor(if (GlowController.ready()) "#9A9AA5" else "#F5347C"))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = "›"
            textSize = 18f
            setTextColor(Color.parseColor("#9A9AA5"))
        })
        row.setOnClickListener { startActivity(Intent(this, PermissionsActivity::class.java)) }
        return row
    }

    private fun divider(): View {
        return View(this).apply {
            setBackgroundColor(Color.parseColor("#2A2A33"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Screen.dpF(this@MainActivity, 1f).toInt())
        }.also { it.layoutParams = it.layoutParams }
    }

    private fun showPicker() {
        val pm = packageManager
        val launchables = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        val self = packageName
        val entries = launchables
            .mapNotNull { ri ->
                val pkg = ri.activityInfo.packageName
                if (pkg == self || Store.byPkg(pkg) != null) null
                else Triple(pkg, ri.loadLabel(pm).toString(), ri.activityInfo.packageName)
            }
            .groupBy({ it.first }) { it.second }
            .map { it.key to it.value.first() }
            .sortedBy { it.second }
        if (entries.isEmpty()) {
            toast("No more apps")
            return
        }
        val labels = entries.map { it.second }.toTypedArray()
        AlertDialog.Builder(this, R.style.Theme_EdgeLite)
            .setTitle("Add an app")
            .setItems(labels) { _, i ->
                val pkg = entries[i].first
                val count = Store.all().size
                val app = EdgeApp(
                    pkg = pkg,
                    label = entries[i].second,
                    edge = listOf(0, 1, 0, 1)[count % 4],
                    color = GlowPalette.swatches[count % GlowPalette.swatches.size]
                )
                Store.add(app)
                refresh()
                startActivity(EditActivity.intent(this, pkg))
            }
            .show()
    }

    private fun toast(m: String) {
        android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show()
    }
}
