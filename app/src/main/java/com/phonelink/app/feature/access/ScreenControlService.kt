package com.phonelink.app.feature.access

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Lets Rory see the screen and drive the phone: screenshots, UI dump, taps, swipes, typing. */
class ScreenControlService : AccessibilityService() {

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    companion object {
        @Volatile var instance: ScreenControlService? = null
        private val exec = Executors.newSingleThreadExecutor()

        fun isConnected() = instance != null

        fun screenshot(maxWidth: Int, quality: Int): JSONObject {
            val svc = instance ?: return err()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
                return JSONObject().put("error", "screenshots need Android 11+")
            val latch = CountDownLatch(1)
            var out: JSONObject = JSONObject().put("error", "screenshot timed out")
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, exec, object : TakeScreenshotCallback {
                override fun onSuccess(res: ScreenshotResult) {
                    try {
                        val hb = res.hardwareBuffer
                        var bmp = Bitmap.wrapHardwareBuffer(hb, res.colorSpace)
                            ?.copy(Bitmap.Config.ARGB_8888, false)
                        hb.close()
                        if (bmp == null) { out = JSONObject().put("error", "capture failed"); latch.countDown(); return }
                        if (bmp.width > maxWidth) {
                            val h = bmp.height * maxWidth / bmp.width
                            bmp = Bitmap.createScaledBitmap(bmp, maxWidth, h, true)
                        }
                        val bos = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 90), bos)
                        val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                        out = JSONObject().put("image", b64).put("mime", "image/jpeg")
                            .put("w", bmp.width).put("h", bmp.height)
                    } catch (e: Exception) { out = JSONObject().put("error", e.message) }
                    latch.countDown()
                }
                override fun onFailure(code: Int) {
                    out = JSONObject().put("error", "screenshot failed code $code"); latch.countDown()
                }
            })
            latch.await(8, TimeUnit.SECONDS)
            return out
        }

        fun dump(): JSONObject {
            val svc = instance ?: return err()
            val root = svc.rootInActiveWindow ?: return JSONObject().put("error", "no active window")
            val sb = StringBuilder()
            val count = intArrayOf(0)
            walk(root, sb, count)
            return JSONObject().put("package", root.packageName?.toString() ?: "")
                .put("elements", sb.toString().take(9000))
        }

        private fun walk(node: AccessibilityNodeInfo?, sb: StringBuilder, count: IntArray) {
            if (node == null || count[0] > 200) return
            val text = node.text?.toString()
            val desc = node.contentDescription?.toString()
            if (!text.isNullOrBlank() || !desc.isNullOrBlank() || node.isClickable) {
                val r = Rect(); node.getBoundsInScreen(r)
                val cx = (r.left + r.right) / 2; val cy = (r.top + r.bottom) / 2
                val label = (text ?: desc ?: "").take(60)
                val kind = if (node.isEditable) "input" else if (node.isClickable) "button" else "text"
                sb.append("[$kind] \"$label\" @${cx},${cy}\n")
                count[0]++
            }
            for (i in 0 until node.childCount) walk(node.getChild(i), sb, count)
        }

        fun tap(x: Int, y: Int, durationMs: Long = 50): JSONObject = gesture(x, y, x, y, durationMs, "tapped")
        fun longPress(x: Int, y: Int): JSONObject = gesture(x, y, x, y, 600, "long-pressed")

        fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): JSONObject =
            gesture(x1, y1, x2, y2, ms.coerceIn(50, 3000), "swiped")

        private fun gesture(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long, verb: String): JSONObject {
            val svc = instance ?: return err()
            val path = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
            val stroke = GestureDescription.StrokeDescription(path, 0, ms)
            val gd = GestureDescription.Builder().addStroke(stroke).build()
            val latch = CountDownLatch(1)
            var okFlag = false
            val dispatched = svc.dispatchGesture(gd, object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { okFlag = true; latch.countDown() }
                override fun onCancelled(d: GestureDescription?) { latch.countDown() }
            }, null)
            if (!dispatched) return JSONObject().put("error", "gesture not dispatched")
            latch.await(ms + 2000, TimeUnit.MILLISECONDS)
            return JSONObject().put(verb, true).put("ok", okFlag)
        }

        fun scroll(direction: String): JSONObject {
            val svc = instance ?: return err()
            val dm = svc.resources.displayMetrics
            val w = dm.widthPixels; val h = dm.heightPixels
            return when (direction.lowercase()) {
                "up" -> swipe(w / 2, h / 3, w / 2, (h * 2) / 3, 300)
                "down" -> swipe(w / 2, (h * 2) / 3, w / 2, h / 3, 300)
                "left" -> swipe((w * 2) / 3, h / 2, w / 3, h / 2, 300)
                "right" -> swipe(w / 3, h / 2, (w * 2) / 3, h / 2, 300)
                else -> JSONObject().put("error", "direction must be up/down/left/right")
            }
        }

        fun inputText(text: String): JSONObject {
            val svc = instance ?: return err()
            val node = findFocusedEditable(svc.rootInActiveWindow)
                ?: return JSONObject().put("error", "no text field is focused")
            val args = android.os.Bundle()
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            return JSONObject().put("typed", ok).put("text", text)
        }

        private fun findFocusedEditable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (root == null) return null
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it }
            return firstEditable(root)
        }

        private fun firstEditable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.isEditable) return n
            for (i in 0 until n.childCount) firstEditable(n.getChild(i))?.let { return it }
            return null
        }

        fun tapText(text: String): JSONObject {
            val svc = instance ?: return err()
            val root = svc.rootInActiveWindow ?: return JSONObject().put("error", "no active window")
            val matches = root.findAccessibilityNodeInfosByText(text)
            val node = matches?.firstOrNull() ?: return JSONObject().put("error", "no element with text \"$text\"")
            var target: AccessibilityNodeInfo? = node
            while (target != null && !target.isClickable) target = target.parent
            return if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                JSONObject().put("tapped", text)
            else {
                val r = Rect(); node.getBoundsInScreen(r)
                tap((r.left + r.right) / 2, (r.top + r.bottom) / 2)
            }
        }

        fun global(action: String): JSONObject {
            val svc = instance ?: return err()
            val code = when (action.lowercase()) {
                "back" -> GLOBAL_ACTION_BACK
                "home" -> GLOBAL_ACTION_HOME
                "recents" -> GLOBAL_ACTION_RECENTS
                "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
                "quick_settings", "quicksettings" -> GLOBAL_ACTION_QUICK_SETTINGS
                "lock", "lock_screen" -> GLOBAL_ACTION_LOCK_SCREEN
                "power_dialog" -> GLOBAL_ACTION_POWER_DIALOG
                "screenshot" -> GLOBAL_ACTION_TAKE_SCREENSHOT
                else -> return JSONObject().put("error", "unknown action: $action")
            }
            val ok = svc.performGlobalAction(code)
            return JSONObject().put("action", action).put("ok", ok)
        }

        private fun err() = JSONObject().put("error", "screen control not enabled (turn on Phone Link in Accessibility)")
    }
}
