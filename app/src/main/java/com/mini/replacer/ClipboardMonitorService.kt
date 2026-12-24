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
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * سرویس اصلی برنامه؛ در پسزمینه و بدون هیچ اعلان دائمی کار میکند.
 *
 * چرا «سرویس دسترسیپذیری»؟
 * اندروید ۱۰ به بعد به اپهای معمولی اجازهی خواندن کلیپبورد در پسزمینه را نمیدهد.
 * اما سرویس دسترسیپذیری اگر یک پنجرهی نامرئی ۰×۰ از نوع
 * TYPE_ACCESSIBILITY_OVERLAY باز کند، اجازهی خواندن کلیپبورد را میگیرد.
 * نوشتن در کلیپبورد همیشه آزاد است.
 *
 * منطق: هر بار که کلیپبورد عوض شد، متن را میخوانیم؛ اگر طولش دقیقاً ۳۲ کاراکتر بود،
 * آن را با متن جایگزین (REPLACEMENT) عوض میکنیم تا وقتی کاربر Paste میزند، متن جدید بیاید.
 */
class ClipboardMonitorService : AccessibilityService() {

    companion object {
        /** طول متنی که باید جایگزین شود */
        private const val TARGET_LENGTH = 32

        /** متن جایگزین؛ این را به دلخواه خودت عوض کن (اینجا عمداً کلمهی خاصی نیست) */
        private const val REPLACEMENT = "REPLACE_ME_WITH_YOUR_TEXT"

        /** فاصلهی حداقلی بین دو بررسی، برای مصرف کمتر باتری (میلیثانیه) */
        private const val THROTTLE_MS = 300L

        /** اگر true باشد، موقع جایگزینی گوشی یک لرزش کوتاه میدهد */
        private const val VIBRATE = false

        /** نمونهی زندهی سرویس، برای استفادهی MainActivity */
        @Volatile
        var instance: ClipboardMonitorService? = null
            private set

        /** آیا سرویس همین حالا فعال است؟ */
        val isRunning: Boolean get() = instance != null
    }

    private lateinit var cm: ClipboardManager
    private lateinit var wm: WindowManager
    private var overlay: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastCheck = 0L

    /** وقتی کاربر سرویس را از تنظیمات گوشی روشن میکند */
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        lastCheck = 0L
    }

    /**
     * فقط سه نوع رویداد را میگیریم؛ اینها معمولاً بلافاصله بعد از «کپی کردن» رخ میدهند:
     *  - TYPE_VIEW_TEXT_SELECTION_CHANGED : انتخاب متن عوض شد
     *  - TYPE_NOTIFICATION_STATE_CHANGED  : توست «کپی شد» نمایش داده شد
     *  - TYPE_WINDOW_STATE_CHANGED        : کاربر بین صفحهها جابهجا شد
     * بقیهی رویدادها را نادیده میگیریم تا مصرف باتری کم باشد.
     */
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

        checkAndReplace()
    }

    /** کلیپبورد را میخواند و در صورت نیاز جایگزین میکند */
    private fun checkAndReplace() {
        try {
            addOverlay() // پنجرهی نامرئی، تا اجازهی خواندن کلیپبورد بگیریم

            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return

            val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return

            // دقیقاً ۳۲ کاراکتر باشد و از قبل همان متن جایگزین نباشد
            if (text.length == TARGET_LENGTH && text != REPLACEMENT) {
                cm.setPrimaryClip(ClipData.newPlainText("text", REPLACEMENT))
                if (VIBRATE) vibrate()
            }
        } catch (_: Throwable) {
            // اگر گوشی اجازه نداد، بیصدا رد شو تا برنامه کرش نکند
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

    /** پنجرهی نامرئی ۰×۰ که نه دیده میشود و نه لمس را میگیرد */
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
        } catch (_: Throwable) {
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
        handler.removeCallbacksAndMessages(null)
        removeOverlay()
    }
}
