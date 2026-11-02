package com.edgelite.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class PermissionsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        build()
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val pad = Screen.dpF(this, 20f).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 24f
            typeface = Typeface.SERIF
            setTextColor(Color.parseColor("#EDEDF2"))
        })

        root.addView(TextView(this).apply {
            text = "Two permissions.\nOnce."
            textSize = 34f
            typeface = Typeface.SERIF
            setTextColor(Color.parseColor("#EDEDF2"))
            setPadding(0, Screen.dpF(this@PermissionsActivity, 30f).toInt(), 0, 0)
        })

        root.addView(TextView(this).apply {
            text = "EdgeLite lights a sliver of the screen edge for the apps you choose, and lets you peek at what arrived without leaving what you're doing. Nothing is sent anywhere."
            textSize = 15f
            setTextColor(Color.parseColor("#9A9AA5"))
            setPadding(0, Screen.dpF(this@PermissionsActivity, 14f).toInt(), 0, Screen.dpF(this@PermissionsActivity, 8f).toInt())
        })

        val nl_ok = GlowController.hasNotificationAccess()
        val ov_ok = GlowController.canDraw()
        val pm = getSystemService(PowerManager::class.java)
        val batt_ok = pm != null && pm.isIgnoringBatteryOptimizations(packageName)

        root.addView(permRow(
            "01", "Notification access",
            "So EdgeLite can see which app just spoke up. It only reads the apps you add.",
            nl_ok
        ) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })

        root.addView(permRow(
            "02", "Draw over other apps",
            "The glow sits on the very edge while the screen is on, without covering anything.",
            ov_ok
        ) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })

        root.addView(permRow(
            "03", "Battery, optional",
            "So the glow is never late.",
            batt_ok
        ) {
            try {
                val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                startActivity(i)
            } catch (_: Exception) {
            }
        })

        val enter = TextView(this).apply {
            text = "Enter EdgeLite"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#100C0A"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Screen.dpF(this@PermissionsActivity, 30f)
                setColor(Color.parseColor("#EDEDF2"))
            }
            setPadding(0, Screen.dpF(this@PermissionsActivity, 16f).toInt(), 0, Screen.dpF(this@PermissionsActivity, 16f).toInt())
            setOnClickListener { finish() }
        }
        root.addView(
            enter,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Screen.dpF(this@PermissionsActivity, 26f).toInt()
            }
        )

        val sv = androidx.core.widget.NestedScrollView(this)
        sv.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(sv)
        Ui.insets(this, sv, Screen.dpF(this, 6f).toInt())
    }

    private fun permRow(num: String, title: String, body: String, ok: Boolean, click: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Screen.dpF(this@PermissionsActivity, 18f).toInt(), 0, Screen.dpF(this@PermissionsActivity, 18f).toInt())
        }
        row.addView(TextView(this).apply {
            text = num
            textSize = 13f
            setTextColor(Color.parseColor("#9A9AA5"))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = Screen.dpF(this@PermissionsActivity, 12f).toInt() })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@PermissionsActivity).apply {
                text = title
                textSize = 17f
                setTextColor(Color.parseColor("#EDEDF2"))
            })
            addView(TextView(this@PermissionsActivity).apply {
                text = body
                textSize = 13f
                setTextColor(Color.parseColor("#9A9AA5"))
            })
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = if (ok) "Done" else "Go"
            textSize = 14f
            setTextColor(Color.parseColor(if (ok) "#3DDC84" else "#F5347C"))
        })
        row.setOnClickListener { click() }
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(row)
        wrap.addView(View(this).apply { setBackgroundColor(Color.parseColor("#2A2A33")) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Screen.dpF(this, 1f).toInt()))
        return wrap
    }
}
