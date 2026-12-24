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

/**
 * سرویس اصلی برنامه؛ در پسزمینه و بدون هیچ اعلان دائمی کار میکند.
 * برای دیدن اینکه چه میکند: adb logcat -s MiniReplacer
 */
class ClipboardMonitorService : AccessibilityService() {

    companion object {
        private const val TAG = "MiniReplacer"

        // ------- حالت تطبیق -------
        // true  : هر متنی که طولش دقیقاً برابر TARGET_LENGTH باشد جایگزین میشود
        // false : فقط متنی که دقیقاً برابر TARGET_TEXT باشد جایگزین میشود
        private const val MATCH_BY_LENGTH = true

        /** طول متنی که باید جایگزین شود (فاصلههای اول و آخر متن حساب نمیشوند) */
        private const val TARGET_LENGTH = 32

        /** وقتی MATCH_BY_LENGTH=false است، این متن هدف است */
        private const val TARGET_TEXT = "abcd"

        /** متن جایگزین؛ این را به دلخواه خودت عوض کن */
        private const val REPLACEMENT = "hello world"

        /** فاصلهی حداقلی بین دو بررسی (میلیثانیه) */
        private const val THROTTLE_MS = 300L

        /** اگر true باشد، موقع جایگزینی گوشی یک لرزش کوتاه میدهد */
        private const val VIBRATE = true

        @Volatile
        var instance: ClipboardMonitorService? = null
            private set

        val isRunning: Boolean get() = instance != null

        /** آیا این متن باید جایگزین شود؟ */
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
    private var lastCheck = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        lastCheck = 0L
        Log.i(TAG, "service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> Unit
            else -> return
        }

        val now = System.currentTimeMillis()
        if (now - lastCheck < THROTTLE_MS) return
        lastCheck = now

        checkAndReplace(event.eventType)
    }

    private fun checkAndReplace(eventType: Int) {
        try {
            addOverlay() // پنجرهی نامرئی، تا اجازهی خواندن کلیپبورد بگیریم

            val clip = cm.primaryClip
            if (clip == null || clip.itemCount == 0) {
                Log.d(TAG, "clip is null/empty (event=$eventType)")
                return
            }

            val raw = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
            val text = raw.trim()
            if (text.isEmpty()) return

            Log.d(TAG, "event=$eventType len=${text.length} head=${text.take(20)}")

            if (matches(raw) && text != REPLACEMENT) {
                cm.setPrimaryClip(ClipData.newPlainText("text", REPLACEMENT))
                Log.i(TAG, "REPLACED (len=${text.length}) -> len=${REPLACEMENT.length}")
                if (VIBRATE) vibrate()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "check failed: $t")
        } finally {
            handler.postDelayed({ removeOverlay() }, 50L)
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
