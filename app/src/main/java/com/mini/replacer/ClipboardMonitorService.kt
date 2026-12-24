package com.mini.replacer

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

class ClipboardMonitorService : AccessibilityService() {

    companion object {
        private const val TAG = "MiniReplacer"

        private const val MATCH_BY_LENGTH = true
        private const val TARGET_LENGTH = 5
        private const val TARGET_TEXT = "abcde"
        private const val REPLACEMENT = "hello"

        /** هر چند میلیثانیه کلیپبورد بررسی شود */
        private const val POLL_MS = 400L
        private const val VIBRATE = false

        @Volatile
        var instance: ClipboardMonitorService? = null
            private set

        val isRunning: Boolean get() = instance != null

        fun matches(raw: String): Boolean {
            val t = raw.trim()
            return if (MATCH_BY_LENGTH) t.length == TARGET_LENGTH else t == TARGET_TEXT
        }

        fun replacementText(): String = REPLACEMENT
    }

    private lateinit var cm: ClipboardManager
    private lateinit var wm: WindowManager
    private var overlay: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastSeen: String? = null
    private var blockedLogged = false

    private val poller = object : Runnable {
        override fun run() {
            try {
                checkAndReplace()
            } catch (t: Throwable) {
                Log.w(TAG, "poll failed: $t")
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        addOverlay()          // پنجرهی نامرئی ۰×۰ برای گرفتن اجازهی خواندن کلیپبورد
        handler.postDelayed(poller, POLL_MS)
        Log.i(TAG, "service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        checkAndReplace()
    }

    private fun checkAndReplace() {
        addOverlay()

        val clip = cm.primaryClip
        if (clip == null || clip.itemCount == 0) {
            if (!blockedLogged) {
                blockedLogged = true
                Log.w(TAG, "clipboard is null — دسترسی خواندن کلیپبورد بسته است")
            }
            return
        }

        val raw = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
        val text = raw.trim()
        if (text.isEmpty()) return

        if (text == lastSeen) return
        lastSeen = text

        Log.d(TAG, "clip len=${text.length} head=${text.take(20)}")

        if (matches(raw) && text != REPLACEMENT) {
            cm.setPrimaryClip(ClipData.newPlainText("text", REPLACEMENT))
            lastSeen = REPLACEMENT
            Log.i(TAG, "REPLACED (len=${text.length}) -> len=${REPLACEMENT.length}")
            if (VIBRATE) vibrate()
        }
    }

    private fun vibrate() {
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(30)
            }
        } catch (_: Throwable) {
        }
    }

    private fun addOverlay() {
        if (overlay != null) return
        val p = WindowManager.LayoutParams(
            0, 0,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        val v = View(this)
        try {
            wm.addView(v, p)
            overlay = v
        } catch (t: Throwable) {
            Log.w(TAG, "addOverlay failed: $t")
        }
    }

    private fun removeOverlay() {
        val v = overlay ?: return
        overlay = null
        try {
            wm.removeView(v)
        } catch (_: Throwable) {
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        instance = null
        Log.i(TAG, "service disconnected")
        handler.removeCallbacksAndMessages(null)
        removeOverlay()
    }
}
