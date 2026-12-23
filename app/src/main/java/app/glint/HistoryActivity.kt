package app.glint

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** A searchable log of what arrived: which app, when, and what it said. Stays on the phone. */
class HistoryActivity : Page() {
    companion object {
        fun intent(c: Context) = Intent(c, HistoryActivity::class.java)
        private const val DAY = 86_400_000L
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var list: LinearLayout
    private var query = ""
    private var all: List<History.Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ui.vbox()
        root.addView(ui.back(this, ui.action("Clear", R.drawable.lc_trash_2) { confirmClear() }, ui.user(tr("Notification history")), 28f))
        root.addView(ui.para(tr("Everything that lit a glow recently, newest first. It stays on this phone — Glint has no internet permission.")))

        val search = EditText(this).apply {
            hint = tr("Search")
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dpf(14f); setColor(C.SURFACE); setStroke(dp(1), C.LINE)
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c2: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c2: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString()?.trim().orEmpty(); render() }
        })
        root.addView(search, lin(MATCH, WRAP, top = dp(10)))

        list = ui.vbox()
        root.addView(ui.card().apply { addView(list, LinearLayout.LayoutParams(MATCH, WRAP)) }, lin(MATCH, WRAP, top = dp(14)))
        scaffold(root, header = null)
        load()
    }

    private fun load() {
        thread {
            val entries = History.entries(this)
            main.post {
                all = entries
                render()
            }
        }
    }

    private fun render() {
        list.removeAllViews()
        val q = query.lowercase()
        val shown = if (q.isEmpty()) all else all.filter {
            it.title.lowercase().contains(q) || it.text.lowercase().contains(q) ||
                    Apps.label(it.pkg).lowercase().contains(q)
        }
        if (shown.isEmpty()) {
            list.addView(ui.note(if (all.isEmpty()) tr("Nothing here yet. When a glow lights up, what arrived shows up here.")
            else tr("Nothing matches that search.")))
            return
        }
        val day = SimpleDateFormat("EEE d MMM", Locale.getDefault())
        val time = android.text.format.DateFormat.getTimeFormat(this)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        for (e in shown) {
            val d = Date(e.at)
            val stamp = if (SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(d) == today)
                time.format(d) else trf("%s · %s", day.format(d), time.format(d))
            val col = ui.vbox()
            col.addView(ui.text(ui.user(e.title.ifBlank { Apps.label(e.pkg) }), 15f, C.TEXT, F.medium).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (e.text.isNotBlank()) col.addView(ui.dim(e.text, 13f).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            list.addView(ui.hbox().apply {
                setPadding(dp(16), dp(14), dp(16), dp(14)); minimumHeight = dp(56)
                addView(ui.icon(e.pkg, 34), lin(dp(34), dp(34), end = dp(12)))
                addView(col, lin(0, WRAP, 1f, end = dp(10)))
                addView(ui.dim(stamp, 12f))
                contentDescription = ui.user(
                    android.text.SpannableStringBuilder()
                        .append(e.title.ifBlank { Apps.label(e.pkg) }).append(". ")
                        .apply { if (e.text.isNotBlank()) append(e.text).append(". ") }
                        .append(stamp)
                )
            })
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Clear history"))
            .setMessage(tr("Everything in the log goes away. Nothing outside Glint is affected."))
            .setPositiveButton(tr("Clear")) { _, _ -> History.clear(this) { load() } }
            .setNegativeButton(tr("Keep"), null)
            .show()
    }
}
