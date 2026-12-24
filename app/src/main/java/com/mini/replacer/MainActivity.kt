package com.mini.replacer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var toggle: Button
    private lateinit var diag: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 120, 60, 60)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 26f
            gravity = Gravity.CENTER
        })

        status = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 40, 0, 40)
        }
        root.addView(status)

        toggle = Button(this).apply {
            textSize = 18f
            setOnClickListener { onToggleClick() }
        }
        root.addView(toggle)

        root.addView(Button(this).apply {
            textSize = 16f
            text = "تشخیص کلیپبورد"
            setOnClickListener { runDiag() }
        })

        diag = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 30, 0, 0)
            text = "برای دیدن طول متن کپیشده این دکمه را بزن"
        }
        root.addView(diag)

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun isEnabled(): Boolean {
        val list = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        )
        if (TextUtils.isEmpty(list)) return false
        val me = ComponentName(this, ClipboardMonitorService::class.java)
        return list!!.contains(me.flattenToString()) ||
            list.contains(me.flattenToShortString())
    }

    private fun refresh() {
        if (isEnabled()) {
            status.text = "وضعیت: روشن ✅\nسرویس متصل است: ${ClipboardMonitorService.isRunning}\n" +
                "متن ۳۲ کاراکتری خودکار جایگزین میشود."
            status.setTextColor(Color.parseColor("#1B5E20"))
            toggle.text = "خاموش کردن"
        } else {
            status.text = "وضعیت: خاموش ❌\nدکمه را بزنید و Mini Replacer را در لیست روشن کنید."
            status.setTextColor(Color.parseColor("#B71C1C"))
            toggle.text = "روشن کردن"
        }
    }

    /** تشخیص: متن فعلی کلیپبورد را میخواند و میگوید چرا جایگزین نشده */
    private fun runDiag() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            if (clip == null || clip.itemCount == 0) {
                diag.text = "کلیپبورد خالی است."
                return
            }
            val raw = clip.getItemAt(0).coerceToText(this)?.toString() ?: ""
            val t = raw.trim()
            val out = StringBuilder()
            out.append("طول متن: ${t.length}\n")
            out.append("طول مجاز: ۳۲\n")
            out.append("شرط جایگزینی: ${ClipboardMonitorService.matches(raw)}\n")
            out.append("نمونه: «${t.take(40)}»")
            diag.text = out

            if (ClipboardMonitorService.matches(raw) && t != ClipboardMonitorService.replacementText()) {
                cm.setPrimaryClip(ClipData.newPlainText("text", ClipboardMonitorService.replacementText()))
                Toast.makeText(this, "جایگزین شد؛ حالا Paste کنید", Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            diag.text = "خطا: $t"
        }
    }

    private fun onToggleClick() {
        if (isEnabled()) {
            Toast.makeText(this, "در صفحه بعد Mini Replacer را خاموش کنید", Toast.LENGTH_SHORT).show()
        }
        try {
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            Toast.makeText(this, "تنظیمات دسترسیپذیری باز نشد", Toast.LENGTH_SHORT).show()
        }
    }
}
