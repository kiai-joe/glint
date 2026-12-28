package app.glint

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * Edit the quick replies that sit above the reply box. Each reply has its own field, can be
 * reordered, and the preview shows exactly how tapping one fills in the reply bar.
 */
class TemplatesActivity : Page() {
    private val items = ArrayList<String>()
    private var previewIndex = -1
    private var backCallback: Any? = null

    private lateinit var listBox: LinearLayout
    private lateinit var addButton: TextView
    private lateinit var countLabel: TextView
    private lateinit var hintLabel: TextView
    private lateinit var previewChips: LinearLayout
    private lateinit var previewField: TextView
    private lateinit var save: TextView
    private val fields = ArrayList<EditText>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = savedInstanceState?.getStringArrayList(STATE_ITEMS)
        if (saved != null) items.addAll(saved) else items.addAll(Prefs.replyTemplates)
        previewIndex = savedInstanceState?.getInt(STATE_PREVIEW, -1) ?: -1

        val root = ui.vbox()
        root.addView(ui.back(this, title = "Reply templates", size = 30f, onBack = { tryClose() }))
        root.addView(ui.dim("Shown above the reply box when you reply from a glow. Tap one to fill it in, then edit or send.", 14.5f),
            lin(top = dp(2)))

        root.addView(ui.section("Preview"))
        root.addView(buildPreview())

        val repliesHead = ui.hbox().apply { setPadding(dp(4), dp(30), 0, dp(10)) }
        repliesHead.addView(ui.text(tr("Your replies").uppercase(L.locale()), 11.5f, C.DIM, F.medium).apply {
            letterSpacing = 0.09f
        }, lin(0, WRAP, 1f))
        countLabel = ui.text("", 12.5f, C.DIM, F.medium)
        repliesHead.addView(countLabel, lin(WRAP, WRAP, end = dp(10)))
        repliesHead.addView(ui.chipButton("Reset", R.drawable.lc_undo_2) { resetDefaults() }, lin(WRAP, WRAP))
        root.addView(repliesHead)

        listBox = ui.vbox()
        root.addView(listBox)
        addButton = ui.button("Add reply", primary = false, iconRes = R.drawable.lc_plus) {
            if (ReplyTemplates.canAdd(items)) {
                items.add("")
                renderList(items.lastIndex)
                renderPreview()
            }
        }
        root.addView(addButton, lin(top = dp(2)))
        hintLabel = ui.dim("", 13f).apply { setPadding(dp(4), dp(10), dp(4), dp(6)) }
        root.addView(hintLabel)

        val footer = ui.vbox()
        save = ui.button("Save templates", iconRes = R.drawable.lc_check) { saveTemplates() }
        footer.addView(save)
        scaffold(root, footer)

        renderList()
        renderPreview()
        if (Build.VERSION.SDK_INT >= 33) {
            val cb = OnBackInvokedCallback { tryClose() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            backCallback = cb
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putStringArrayList(STATE_ITEMS, ArrayList(items))
        out.putInt(STATE_PREVIEW, previewIndex)
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) {
            (backCallback as? OnBackInvokedCallback)?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        }
        backCallback = null
        super.onDestroy()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = tryClose()

    private fun hasChanges(): Boolean = ReplyTemplates.clean(items) != Prefs.replyTemplates

    private fun tryClose() {
        if (!hasChanges()) { finish(); return }
        Dialogs.builder(this)
            .setTitle(tr("Discard changes?"))
            .setMessage(tr("Your edits to reply templates won't be saved."))
            .setPositiveButton(tr("Discard")) { _, _ -> finish() }
            .setNegativeButton(tr("Keep editing"), null)
            .show()
    }

    private fun saveTemplates() {
        val clean = ReplyTemplates.clean(items)
        if (clean.isEmpty()) return
        Prefs.replyTemplates = clean
        finish()
    }

    private fun buildPreview(): View {
        val card = ui.vbox().apply {
            background = GradientDrawable().apply { cornerRadius = dpf(22f); setColor(C.SURFACE); setStroke(dp(1), C.LINE) }
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val msg = ui.hbox().apply { gravity = Gravity.TOP }
        msg.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.SURFACE_HI) }
            addView(ui.lucide(R.drawable.lc_reply, 16, C.ACCENT),
                FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        }, lin(dp(36), dp(36), end = dp(10)))
        val col = ui.vbox()
        col.addView(ui.text("Amina", 15f, C.TEXT, F.semibold))
        col.addView(ui.dim("Are you coming tonight?", 13.5f).apply { setPadding(0, dp(2), 0, 0) })
        msg.addView(col, lin(0, WRAP, 1f))
        card.addView(msg)

        card.addView(ui.text(tr("Quick replies").uppercase(L.locale()), 11.5f, C.DIM, F.medium).apply {
            letterSpacing = 0.09f
            setPadding(0, dp(16), 0, dp(8))
        })
        previewChips = ui.hbox()
        card.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(previewChips)
        }, lin(MATCH, WRAP))

        val fieldWrap = ui.hbox().apply {
            background = GradientDrawable().apply { cornerRadius = dpf(21f); setColor(C.SURFACE_HI) }
            setPadding(dp(14), dp(4), dp(4), dp(4))
            minimumHeight = dp(44)
        }
        previewField = ui.text("", 14f, C.TEXT, F.body).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(10), dp(8), dp(10))
        }
        fieldWrap.addView(previewField, lin(0, WRAP, 1f))
        fieldWrap.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.ACCENT) }
            addView(ui.lucide(R.drawable.lc_send_horizontal, 17, C.INK),
                FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, lin(dp(36), dp(36)))
        card.addView(fieldWrap, lin(top = dp(12)))
        return card
    }

    private fun renderPreview() {
        previewChips.removeAllViews()
        if (previewIndex !in items.indices || items[previewIndex].isBlank()) {
            previewIndex = items.indexOfFirst { it.isNotBlank() }
        }
        var shown = 0
        items.forEachIndexed { i, raw ->
            val text = ReplyTemplates.cleanLine(raw)
            if (text.isEmpty()) return@forEachIndexed
            shown++
            val selected = i == previewIndex
            val chip = ui.templateChip(text) {
                previewIndex = i
                renderPreview()
            }
            if (selected) {
                chip.background = GradientDrawable().apply {
                    cornerRadius = dpf(19f)
                    setColor((C.ACCENT and 0x00FFFFFF) or 0x26000000)
                    setStroke(dp(1), C.ACCENT)
                }
                (chip.getChildAt(0) as? TextView)?.setTextColor(C.ACCENT)
            }
            previewChips.addView(chip, lin(WRAP, WRAP, end = dp(8)))
        }
        if (shown == 0) {
            previewChips.addView(ui.dim("Add a reply below to see it here.", 12.5f))
        }
        val chosen = if (previewIndex in items.indices) ReplyTemplates.cleanLine(items[previewIndex]) else ""
        if (chosen.isNotEmpty()) {
            previewField.text = chosen
            previewField.setTextColor(C.TEXT)
        } else {
            previewField.text = tr("Reply to Amina")
            previewField.setTextColor(C.FAINT)
        }
    }

    private fun renderList(focusIndex: Int = -1) {
        listBox.removeAllViews()
        fields.clear()
        items.forEachIndexed { i, text ->
            listBox.addView(templateRow(i, text), lin(MATCH, WRAP, bottom = dp(10)))
        }
        updateState()
        if (focusIndex in items.indices) {
            listBox.post {
                val f = fields.getOrNull(focusIndex) ?: return@post
                f.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(f, 0)
            }
        }
    }

    private fun templateRow(index: Int, text: String): View {
        val card = ui.hbox().apply {
            background = GradientDrawable().apply { cornerRadius = dpf(18f); setColor(C.SURFACE); setStroke(dp(1), C.LINE) }
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        card.addView(TextView(this).apply {
            this.text = trf("%d", index + 1)
            gravity = Gravity.CENTER
            setTextColor(C.ACCENT)
            typeface = F.semibold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(C.SURFACE_HI); setStroke(dp(1), C.LINE_STRONG)
            }
        }, lin(dp(28), dp(28), end = dp(8)))

        val input = EditText(this).apply {
            setText(text)
            hint = tr("Write a short reply")
            setHintTextColor(C.FAINT)
            setTextColor(C.TEXT)
            typeface = F.body
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f); setColor(C.SURFACE_HI); setStroke(dp(1), C.LINE)
            }
            setPadding(dp(14), dp(11), dp(14), dp(11))
            minHeight = dp(46)
            contentDescription = trf("Reply template %d", index + 1)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val v = s?.toString().orEmpty()
                    if (index in items.indices && items[index] != v) {
                        items[index] = v
                        renderPreview()
                        updateState()
                    }
                }
            })
        }
        fields.add(input)
        card.addView(input, lin(0, WRAP, 1f, end = dp(4)))
        card.addView(iconButton(R.drawable.lc_chevron_right, "Move up", enabled = index > 0, rotated = -90f) {
            move(index, index - 1)
        }, lin(dp(40), dp(40), end = dp(2)))
        card.addView(iconButton(R.drawable.lc_chevron_right, "Move down", enabled = index < items.lastIndex, rotated = 90f) {
            move(index, index + 1)
        }, lin(dp(40), dp(40), end = dp(2)))
        card.addView(iconButton(R.drawable.lc_trash_2, "Remove reply", enabled = items.size > 1, tint = C.DIM) {
            val remaining = ReplyTemplates.remove(items.toList(), index)
            items.clear()
            items.addAll(remaining)
            when {
                previewIndex == index -> previewIndex = -1
                previewIndex > index -> previewIndex--
            }
            renderList()
            renderPreview()
        }, lin(dp(40), dp(40)))
        return card
    }

    private fun resetDefaults() {
        items.clear()
        items.addAll(Prefs.DEFAULT_TEMPLATES)
        previewIndex = -1
        renderList()
        renderPreview()
    }

    private fun move(from: Int, to: Int) {
        val moved = ReplyTemplates.move(items.toList(), from, to)
        items.clear()
        items.addAll(moved)
        if (previewIndex == from) previewIndex = to
        else if (previewIndex == to) previewIndex = from
        renderList()
        renderPreview()
    }

    private fun iconButton(
        res: Int, description: String, enabled: Boolean = true, rotated: Float = 0f, tint: Int = C.DIM,
        onClick: () -> Unit
    ): View = FrameLayout(this).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.SURFACE_HI) }
        addView(ui.lucide(res, 16, tint).apply { rotation = rotated },
            FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        contentDescription = tr(description)
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.35f
        setOnClickListener { if (enabled) onClick() }
        foreground = RippleDrawable(
            ColorStateList.valueOf(C.RIPPLE), null,
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
    }

    private fun updateState() {
        val canAdd = ReplyTemplates.canAdd(items)
        val clean = ReplyTemplates.clean(items)
        countLabel.text = trf("%d of %d", items.size, ReplyTemplates.MAX)
        ui.setButtonEnabled(addButton, canAdd, if (canAdd) "Add reply" else "Five replies is the limit")
        hintLabel.text = if (clean.isEmpty()) tr("Add at least one reply.")
        else tr("Up to five replies. Keep them short so they're easy to tap in the panel.")
        hintLabel.setTextColor(if (clean.isEmpty()) C.WARN else C.DIM)
        ui.setButtonEnabled(save, clean.isNotEmpty(), "Save templates")
    }

    companion object {
        private const val STATE_ITEMS = "items"
        private const val STATE_PREVIEW = "preview"
    }
}
