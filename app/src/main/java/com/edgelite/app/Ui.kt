package com.edgelite.app

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

object Ui {

    fun pill(c: Context, text: String, selected: Boolean): TextView {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = c.resources.displayMetrics.density * 40f
            setColor(Color.parseColor(if (selected) "#EDEDF2" else "#00000000"))
            setStroke(
                (c.resources.displayMetrics.density * 1.2f).toInt(),
                Color.parseColor(if (selected) "#EDEDF2" else "#3A3A45")
            )
        }
        return TextView(c).apply {
            this.text = text
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(if (selected) "#100C0A" else "#EDEDF2"))
            background = bg
            isClickable = true
        }
    }

    fun pillRow(
        c: Context,
        names: List<String>,
        selectedIdx: Int,
        onChange: () -> Unit = {},
        onSelect: (Int) -> Unit = {}
    ): LinearLayout {
        val v = c.resources.displayMetrics.density
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        names.forEachIndexed { i, name ->
            val p = pill(c, name, i == selectedIdx)
            p.setOnClickListener {
                onSelect(i)
                // restyle row
                for (j in 0 until row.childCount) {
                    val child = row.getChildAt(j)
                    val sel = j == i
                    child.background = pill(c, (child as TextView).text.toString(), sel).background
                    child.setTextColor(Color.parseColor(if (sel) "#100C0A" else "#EDEDF2"))
                }
                onChange()
            }
            row.addView(
                p,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Screen.dp(c, 40).toInt()
                ).apply { rightMargin = (v * 10).toInt() }
            )
        }
        return row
    }

    fun pillRowScroll(c: Context, row: View): HorizontalScrollView =
        HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            addView(
                row,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }

    fun insets(activity: Activity, root: View, extraTop: Int = 0) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top + extraTop)
            insets
        }
    }
}
