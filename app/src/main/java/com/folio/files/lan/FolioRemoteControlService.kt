package com.folio.files.lan

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional zero-Shizuku / zero-Root fallback AccessibilityService for LAN Remote Control.
 * Stays completely idle unless explicitly enabled by the user in Android Accessibility settings
 * and actively receives a command from [LanRemoteControlEngine].
 */
class FolioRemoteControlService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive by design — zero CPU overhead during normal phone usage
    }

    override fun onInterrupt() {
        // Nothing to interrupt
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun performTap(x: Float, y: Float): Boolean {
        return performStroke(x, y, x, y, 36L)
    }

    fun performLongPress(x: Float, y: Float, durationMs: Long = 600L): Boolean {
        return performStroke(x, y, x, y, durationMs.coerceIn(350L, 2500L))
    }

    fun performSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 240L): Boolean {
        return performStroke(x1, y1, x2, y2, durationMs.coerceIn(40L, 2000L))
    }

    private fun performStroke(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val sx1 = x1.coerceAtLeast(1f)
        val sy1 = y1.coerceAtLeast(1f)
        val sx2 = x2.coerceAtLeast(1f)
        val sy2 = y2.coerceAtLeast(1f)
        val path = Path().apply {
            moveTo(sx1, sy1)
            if (sx1 != sx2 || sy1 != sy2) {
                lineTo(sx2, sy2)
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun performSystemAction(actionName: String, keyCode: Int = 0): Boolean {
        val globalAction = when (actionName.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "power" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_LOCK_SCREEN else -1
            else -> when (keyCode) {
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> GLOBAL_ACTION_BACK
                KeyEvent.KEYCODE_HOME -> GLOBAL_ACTION_HOME
                KeyEvent.KEYCODE_APP_SWITCH -> GLOBAL_ACTION_RECENTS
                KeyEvent.KEYCODE_POWER -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_LOCK_SCREEN else -1
                else -> -1
            }
        }
        return if (globalAction >= 0) performGlobalAction(globalAction) else false
    }

    fun inputTextToFocusedNode(text: String): Boolean {
        if (text.isEmpty()) return false
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return try {
            // Prefer clipboard + ACTION_PASTE so existing text is preserved and Chinese/Emoji work cleanly
            mainHandler.post {
                runCatching {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("FolioRemote", text))
                }
            }
            Thread.sleep(30L)
            if (focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
                true
            } else {
                val existing = focused.text?.toString().orEmpty()
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, existing + text)
                }
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        } catch (_: Throwable) {
            false
        } finally {
            @Suppress("DEPRECATION")
            runCatching { focused.recycle() }
        }
    }

    companion object {
        @Volatile
        var instance: FolioRemoteControlService? = null
            private set

        val isConnected: Boolean
            get() = instance != null
    }
}
