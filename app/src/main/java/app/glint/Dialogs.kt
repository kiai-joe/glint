package app.glint

import android.annotation.SuppressLint
import android.app.Dialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableStringBuilder
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

/**
 * Dialogs drawn with Glint's own typography, rounded surfaces and pill buttons instead of the
 * system alert box. Light/dark follows the app's appearance, not the phone's.
 */
object Dialogs {
    fun theme(c: Context): Int {
        Prefs.init(c)
        return if (Theme.isLight(c)) R.style.Theme_Glint_Dialog_Light else R.style.Theme_Glint_Dialog
    }

    fun builder(c: Context): GlintDialogBuilder = GlintDialogBuilder(c)

    fun timePicker(
        c: Context,
        listener: TimePickerDialog.OnTimeSetListener,
        hourOfDay: Int,
        minute: Int,
        is24HourView: Boolean
    ): TimePickerDialog = TimePickerDialog(c, theme(c), listener, hourOfDay, minute, is24HourView)
}

/** Builds a Glint-styled dialog with an optional message, custom view, single-choice list and up to two actions. */
class GlintDialogBuilder(private val c: Context) {
    private var title: CharSequence? = null
    private var message: CharSequence? = null
    private var custom: View? = null
    private var choices: Array<out CharSequence>? = null
    private var checked = -1
    private var onChoice: ((DialogInterface, Int) -> Unit)? = null
    /** A plain list (setItems): no tick marks, closes on tap. */
    private var plainItems = false
    /** Tick-box list (setMultiChoiceItems): stays open, each row toggles. */
    private var multi: BooleanArray? = null
    private var onMulti: ((DialogInterface, Int, Boolean) -> Unit)? = null
    private var positive: Pair<String, ((DialogInterface, Int) -> Unit)?>? = null
    private var negative: Pair<String, ((DialogInterface, Int) -> Unit)?>? = null
    private var onCancel: DialogInterface.OnCancelListener? = null
    private var cancelable = true

    fun setTitle(title: CharSequence?): GlintDialogBuilder {
        this.title = title
        return this
    }

    fun setMessage(message: CharSequence?): GlintDialogBuilder {
        this.message = message
        return this
    }

    fun setView(view: View?): GlintDialogBuilder {
        custom = view
        return this
    }

    fun setSingleChoiceItems(
        items: Array<out CharSequence>,
        checkedItem: Int,
        listener: ((DialogInterface, Int) -> Unit)?
    ): GlintDialogBuilder {
        choices = items
        checked = checkedItem
        onChoice = listener
        return this
    }

    /** A list that closes and reports the row tapped, with no tick marks. */
    fun setItems(items: Array<out CharSequence>, listener: ((DialogInterface, Int) -> Unit)?): GlintDialogBuilder {
        choices = items
        checked = -1
        plainItems = true
        multi = null
        onChoice = listener
        return this
    }

    /** A list of tick boxes that stays open; [checkedItems] is updated as rows are toggled. */
    fun setMultiChoiceItems(
        items: Array<out CharSequence>,
        checkedItems: BooleanArray?,
        listener: ((DialogInterface, Int, Boolean) -> Unit)?
    ): GlintDialogBuilder {
        choices = items
        checked = -1
        plainItems = false
        multi = checkedItems ?: BooleanArray(items.size)
        onMulti = listener
        return this
    }

    fun setPositiveButton(text: String, listener: ((DialogInterface, Int) -> Unit)?): GlintDialogBuilder {
        positive = text to listener
        return this
    }

    fun setNegativeButton(text: String, listener: ((DialogInterface, Int) -> Unit)?): GlintDialogBuilder {
        negative = text to listener
        return this
    }

    fun setOnCancelListener(listener: DialogInterface.OnCancelListener?): GlintDialogBuilder {
        onCancel = listener
        return this
    }

    fun setCancelable(cancelable: Boolean): GlintDialogBuilder {
        this.cancelable = cancelable
        return this
    }

    fun show(): Dialog {
        Prefs.init(c)
        Theme.apply(c)
        F.init(c)
        val ui = Ui(c)

        val dialog = Dialog(c)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)
        if (onCancel != null) dialog.setOnCancelListener(onCancel)

        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = c.dpf(28f)
                setColor(C.SURFACE)
                setStroke(c.dp(1), C.LINE_STRONG)
            }
            clipToOutline = true
            setPadding(c.dp(22), c.dp(22), c.dp(22), c.dp(20))
        }

        if (!title.isNullOrBlank()) {
            card.addView(ui.display(title!!, 25f).apply {
                markHeading()
                setLineSpacing(0f, 1.02f)
                isFocusable = false
                setDefaultFocusHighlightEnabled(false)
            })
        }

        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        var lastWasText = false

        if (!message.isNullOrBlank()) {
            body.addView(ui.dim(message!!, 14.5f).apply {
                setLineSpacing(0f, 1.26f)
                isFocusable = false
                setDefaultFocusHighlightEnabled(false)
            }, lin(MATCH, WRAP, top = if (!title.isNullOrBlank()) c.dp(10) else 0))
            lastWasText = true
        }

        custom?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            val lp = view.layoutParams as? LinearLayout.LayoutParams ?: lin(MATCH, WRAP)
            lp.topMargin = if (lastWasText) c.dp(16) else if (!title.isNullOrBlank()) c.dp(10) else 0
            body.addView(view, lp)
            lastWasText = true
        }

        choices?.let { items ->
            body.addView(choiceList(ui, dialog, items), lin(MATCH, WRAP,
                top = if (lastWasText) c.dp(16) else if (!title.isNullOrBlank()) c.dp(12) else 0))
        }

        if (body.childCount > 0) {
            val maxBody = min(
                (c.resources.displayMetrics.heightPixels * 0.56f).toInt(),
                c.dp(440)
            ).coerceAtLeast(c.dp(120))
            card.addView(CappedScrollView(c, maxBody).apply {
                isVerticalScrollBarEnabled = false
                clipToPadding = false
                addView(body, ViewGroup.LayoutParams(MATCH, WRAP))
            }, lin(MATCH, WRAP))
        }

        if (positive != null || negative != null) {
            card.addView(actions(ui, dialog), lin(MATCH, WRAP, top = c.dp(20)))
        }

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.62f)
            setGravity(Gravity.CENTER)
        }
        dialog.show()
        dialog.window?.setLayout(dialogWidth(), ViewGroup.LayoutParams.WRAP_CONTENT)
        return dialog
    }

    private fun dialogWidth(): Int {
        val screen = c.resources.displayMetrics.widthPixels
        return min(screen - c.dp(48), c.dp(420)).coerceAtLeast(c.dp(240))
    }

    private fun choiceList(ui: Ui, dialog: Dialog, items: Array<out CharSequence>): View {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = c.dpf(18f)
                setColor(C.BG)
                setStroke(c.dp(1), C.LINE)
            }
            clipToOutline = true
        }
        items.forEachIndexed { index, item ->
            if (index > 0) box.addView(View(c).apply { setBackgroundColor(C.LINE) },
                LinearLayout.LayoutParams(MATCH, maxOf(1, c.dp(0.8f))).apply {
                    marginStart = c.dp(16); marginEnd = c.dp(16)
                })
            val ticks = multi
            val selected = if (ticks != null) ticks.getOrElse(index) { false } else index == checked
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = c.dp(54)
                setPadding(c.dp(16), c.dp(13), c.dp(12), c.dp(13))
                isClickable = true
                isFocusable = true
                setDefaultFocusHighlightEnabled(false)
                foreground = RippleDrawable(ColorStateList.valueOf(C.RIPPLE), null,
                    android.graphics.drawable.ColorDrawable(Color.WHITE))
                contentDescription = SpannableStringBuilder().append(item).apply {
                    if (selected) append(", ").append(tr("Selected"))
                }
            }
            val label = ui.text(item, 15.5f, if (selected || plainItems) C.TEXT else C.DIM,
                if (selected) F.semibold else F.body).apply { isFocusable = false }
            row.addView(label, lin(0, WRAP, 1f, end = c.dp(12)))
            if (ticks != null) {
                // tick boxes: toggle in place, the dialog stays open
                var mark = ui.check(selected)
                row.addView(mark)
                row.setOnClickListener {
                    val now = !ticks[index]
                    ticks[index] = now
                    val at = row.indexOfChild(mark)
                    row.removeView(mark)
                    mark = ui.check(now)
                    row.addView(mark, at)
                    label.setTextColor(if (now) C.TEXT else C.DIM)
                    label.typeface = if (now) F.semibold else F.body
                    row.contentDescription = SpannableStringBuilder().append(item)
                        .append(", ").append(tr(if (now) "Selected" else "not selected"))
                    Haptics.tick(c)
                    onMulti?.invoke(dialog, index, now)
                }
                row.contentDescription = SpannableStringBuilder().append(item)
                    .append(", ").append(tr(if (selected) "Selected" else "not selected"))
            } else {
                if (!plainItems) row.addView(ui.check(selected))
                row.setOnClickListener {
                    dialog.dismiss()
                    onChoice?.invoke(dialog, index)
                }
            }
            box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        return box
    }

    private fun actions(ui: Ui, dialog: Dialog): View {
        val pos = positive
        val neg = negative
        val stack = pos == null || neg == null ||
            (pos.first.length + neg.first.length > 24) ||
            pos.first.length > 13 || neg.first.length > 13
        val area = LinearLayout(c).apply {
            orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (stack) Gravity.NO_GRAVITY else Gravity.CENTER_VERTICAL
        }
        if (stack) {
            if (neg != null) area.addView(button(ui, dialog, neg.first, false, DialogInterface.BUTTON_NEGATIVE, neg.second),
                lin(MATCH, WRAP, bottom = if (pos != null) c.dp(8) else 0))
            if (pos != null) area.addView(button(ui, dialog, pos.first, true, DialogInterface.BUTTON_POSITIVE, pos.second),
                lin(MATCH, WRAP))
        } else {
            area.addView(button(ui, dialog, neg!!.first, false, DialogInterface.BUTTON_NEGATIVE, neg.second),
                lin(0, WRAP, 1f, end = c.dp(5)))
            area.addView(button(ui, dialog, pos!!.first, true, DialogInterface.BUTTON_POSITIVE, pos.second),
                lin(0, WRAP, 1f, start = c.dp(5)))
        }
        return area
    }

    private fun button(
        ui: Ui, dialog: Dialog, label: String, primary: Boolean, which: Int,
        listener: ((DialogInterface, Int) -> Unit)?
    ): TextView = ui.button(label, primary = primary) {
        dialog.dismiss()
        listener?.invoke(dialog, which)
    }.apply {
        if (!primary) {
            (background as GradientDrawable).apply {
                setColor(C.SURFACE_HI)
                setStroke(c.dp(1), C.LINE_STRONG)
            }
        }
        minHeight = c.dp(50)
        gravity = Gravity.CENTER
        setDefaultFocusHighlightEnabled(false)
    }
}

/** Scrollable dialog body capped so the title and buttons stay on screen. */
@SuppressLint("ViewConstructor")
private class CappedScrollView(c: Context, private val maxHeight: Int) : ScrollView(c) {
    init {
        // It can take keyboard focus when the screen behind had a text field, but a grey focus
        // block over the message is not part of Glint's dialog look.
        setDefaultFocusHighlightEnabled(false)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
    }
}
