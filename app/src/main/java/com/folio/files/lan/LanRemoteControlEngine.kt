package com.folio.files.lan

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import com.folio.files.shizuku.IShizukuFileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class RemoteControlBackend(val id: String, val label: String) {
    SHIZUKU("shizuku", "Shizuku 特权触控（毫秒级跟手）"),
    ACCESSIBILITY("accessibility", "无障碍手势触控"),
    NONE("none", "未授权（需 Shizuku 或无障碍服务）")
}

/**
 * Unified LAN Remote Phone Control Engine supporting two zero-root backends:
 * 1. Primary: Shizuku privileged `InputManagerGlobal.injectInputEvent` (sub-1ms real-time touch drag,
 *    taps, swipes, hardware keys, and Unicode clipboard paste — works out-of-the-box when Shizuku is running).
 * 2. Fallback: Native Android [FolioRemoteControlService] AccessibilityService gestures & global actions.
 */
class LanRemoteControlEngine(
    private val context: Context? = null,
    private val shizukuServiceProvider: () -> IShizukuFileService? = { null },
    private val displayDimensionsProvider: () -> Pair<Int, Int> = { 1080 to 2400 }
) {
    private val _enabled = MutableStateFlow(true)
    val enabledFlow: StateFlow<Boolean> = _enabled.asStateFlow()

    var enabled: Boolean
        get() = _enabled.value
        set(value) {
            _enabled.value = value
        }

    fun activeBackend(): RemoteControlBackend {
        val shizuku = runCatching { shizukuServiceProvider() }.getOrNull()
        if (shizuku != null) return RemoteControlBackend.SHIZUKU
        if (FolioRemoteControlService.isConnected) return RemoteControlBackend.ACCESSIBILITY
        return RemoteControlBackend.NONE
    }

    fun statusMap(): Map<String, Any?> {
        val backend = activeBackend()
        val (dw, dh) = displayDimensionsProvider()
        return linkedMapOf(
            "controlEnabled" to enabled,
            "controlBackend" to backend.id,
            "controlBackendLabel" to backend.label,
            "controlReady" to (enabled && backend != RemoteControlBackend.NONE),
            "displayWidth" to dw,
            "displayHeight" to dh
        )
    }

    /**
     * Builds an Android Settings deep-link Intent that highlights/opens `Folio 局域网远程操控`
     * directly inside Accessibility settings on AOSP / Honor MagicOS / HyperOS / OneUI / Pixel,
     * falling back gracefully to the Accessibility root screen on ROMs ignoring extras.
     */
    fun buildAccessibilitySettingsIntent(ctx: Context): Intent {
        val componentFlat = ComponentName(
            ctx.packageName,
            FolioRemoteControlService::class.java.name
        ).flattenToString()
        val showArgs = Bundle().apply {
            putString(":settings:fragment_args_key", componentFlat)
        }
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            putExtra(":settings:fragment_args_key", componentFlat)
            putExtra(":settings:show_fragment_args", showArgs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    fun buildAppDetailsSettingsIntent(ctx: Context): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", ctx.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    fun openAccessibilitySettings(): Boolean {
        val ctx = context ?: return false
        val primary = runCatching {
            ctx.startActivity(buildAccessibilitySettingsIntent(ctx))
            true
        }.getOrDefault(false)
        if (primary) return true
        return runCatching {
            val fallback = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun openAppDetailsSettings(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            ctx.startActivity(buildAppDetailsSettingsIntent(ctx))
            true
        }.getOrDefault(false)
    }

    /**
     * Zero-allocation fast path for 60–120Hz WebSocket touch frames (`d`/`m`/`u`/`c`).
     */
    fun executeFastTouch(actionChar: Char, nx: Double, ny: Double): Pair<Boolean, String> {
        if (!enabled) return false to "手机端已关闭「允许电脑操控手机」"
        val backend = activeBackend()
        if (backend == RemoteControlBackend.NONE) {
            return false to "未开启操控权限：请先启动 Shizuku 或在手机开启「Folio 局域网远程操控」无障碍服务"
        }
        val (dispW, dispH) = displayDimensionsProvider()
        if (dispW <= 0 || dispH <= 0) return false to "无法获取手机屏幕尺寸"
        val (px, py) = mapNormalizedToScreenPx(nx, ny, dispW, dispH)
        val motionAction = when (actionChar) {
            'd' -> MotionEvent.ACTION_DOWN
            'm' -> MotionEvent.ACTION_MOVE
            'u' -> MotionEvent.ACTION_UP
            'c' -> MotionEvent.ACTION_CANCEL
            else -> return false to "无效的触控动作"
        }
        return if (backend == RemoteControlBackend.SHIZUKU) {
            val ok = runCatching { shizukuServiceProvider()?.injectTouchEvent(motionAction, px, py) == true }
                .getOrDefault(false)
            if (ok) true to "ok" else false to "Shizuku 触控注入失败"
        } else {
            if (motionAction == MotionEvent.ACTION_UP) {
                val ok = FolioRemoteControlService.instance?.performTap(px, py) == true
                if (ok) true to "ok" else false to "无障碍点击失败"
            } else {
                true to "ok"
            }
        }
    }

    /**
     * Executes a single remote control JSON payload from `/api/screen/control`.
     * Returns `Pair(success, message)`.
     */
    fun executeCommand(payload: Map<String, Any?>): Pair<Boolean, String> {
        if (!enabled) return false to "手机端已关闭「允许电脑操控手机」"
        val backend = activeBackend()
        if (backend == RemoteControlBackend.NONE) {
            return false to "未开启操控权限：请先启动 Shizuku 或在手机开启「Folio 局域网远程操控」无障碍服务"
        }

        val (dispW, dispH) = displayDimensionsProvider()
        if (dispW <= 0 || dispH <= 0) {
            return false to "无法获取手机屏幕尺寸"
        }

        val type = payload["type"]?.toString()?.lowercase().orEmpty()
        return when (type) {
            "touch" -> handleTouch(payload, backend, dispW, dispH)
            "tap" -> handleTap(payload, backend, dispW, dispH)
            "long_press" -> handleLongPress(payload, backend, dispW, dispH)
            "swipe" -> handleSwipe(payload, backend, dispW, dispH)
            "key" -> handleKey(payload, backend, dispW, dispH)
            "text" -> handleText(payload, backend)
            else -> false to "不支持的操控指令: $type"
        }
    }

    private fun handleTouch(
        payload: Map<String, Any?>,
        backend: RemoteControlBackend,
        dispW: Int,
        dispH: Int
    ): Pair<Boolean, String> {
        val nx = asDouble(payload["nx"]) ?: return false to "缺少触控坐标"
        val ny = asDouble(payload["ny"]) ?: return false to "缺少触控坐标"
        val (px, py) = mapNormalizedToScreenPx(nx, ny, dispW, dispH)
        val actionStr = payload["action"]?.toString()?.lowercase().orEmpty()
        val motionAction = when (actionStr) {
            "down" -> MotionEvent.ACTION_DOWN
            "move" -> MotionEvent.ACTION_MOVE
            "up" -> MotionEvent.ACTION_UP
            "cancel" -> MotionEvent.ACTION_CANCEL
            else -> return false to "无效的触控动作: $actionStr"
        }
        return if (backend == RemoteControlBackend.SHIZUKU) {
            val ok = runCatching { shizukuServiceProvider()?.injectTouchEvent(motionAction, px, py) == true }
                .getOrDefault(false)
            if (ok) true to "ok" else false to "Shizuku 触控注入失败"
        } else {
            // Accessibility backend relies on high-level tap / swipe / long_press
            if (motionAction == MotionEvent.ACTION_UP) {
                val ok = FolioRemoteControlService.instance?.performTap(px, py) == true
                if (ok) true to "ok" else false to "无障碍点击失败"
            } else {
                true to "ok"
            }
        }
    }

    private fun handleTap(
        payload: Map<String, Any?>,
        backend: RemoteControlBackend,
        dispW: Int,
        dispH: Int
    ): Pair<Boolean, String> {
        val nx = asDouble(payload["nx"]) ?: return false to "缺少点击坐标"
        val ny = asDouble(payload["ny"]) ?: return false to "缺少点击坐标"
        val (px, py) = mapNormalizedToScreenPx(nx, ny, dispW, dispH)
        val ok = when (backend) {
            RemoteControlBackend.SHIZUKU -> runCatching {
                val svc = shizukuServiceProvider() ?: return@runCatching false
                if (svc.injectTouchEvent(MotionEvent.ACTION_DOWN, px, py)) {
                    Thread.sleep(24L)
                    svc.injectTouchEvent(MotionEvent.ACTION_UP, px, py)
                } else {
                    svc.runInputCommand("tap", px.toInt().toString(), py.toInt().toString(), "", "", "")
                }
            }.getOrDefault(false)
            RemoteControlBackend.ACCESSIBILITY -> FolioRemoteControlService.instance?.performTap(px, py) == true
            RemoteControlBackend.NONE -> false
        }
        return if (ok) true to "ok" else false to "点击执行失败"
    }

    private fun handleLongPress(
        payload: Map<String, Any?>,
        backend: RemoteControlBackend,
        dispW: Int,
        dispH: Int
    ): Pair<Boolean, String> {
        val nx = asDouble(payload["nx"]) ?: return false to "缺少长按坐标"
        val ny = asDouble(payload["ny"]) ?: return false to "缺少长按坐标"
        val dur = (asDouble(payload["durationMs"])?.toInt() ?: 600).coerceIn(350, 2500)
        val (px, py) = mapNormalizedToScreenPx(nx, ny, dispW, dispH)
        val ok = when (backend) {
            RemoteControlBackend.SHIZUKU -> runCatching {
                shizukuServiceProvider()?.injectSwipe(px, py, px, py, dur) == true
            }.getOrDefault(false)
            RemoteControlBackend.ACCESSIBILITY -> FolioRemoteControlService.instance?.performLongPress(px, py, dur.toLong()) == true
            RemoteControlBackend.NONE -> false
        }
        return if (ok) true to "ok" else false to "长按执行失败"
    }

    private fun handleSwipe(
        payload: Map<String, Any?>,
        backend: RemoteControlBackend,
        dispW: Int,
        dispH: Int
    ): Pair<Boolean, String> {
        val nx1 = asDouble(payload["nx1"]) ?: return false to "缺少滑动起点"
        val ny1 = asDouble(payload["ny1"]) ?: return false to "缺少滑动起点"
        val nx2 = asDouble(payload["nx2"]) ?: return false to "缺少滑动终点"
        val ny2 = asDouble(payload["ny2"]) ?: return false to "缺少滑动终点"
        val dur = (asDouble(payload["durationMs"])?.toInt() ?: 240).coerceIn(40, 2000)
        val (x1, y1) = mapNormalizedToScreenPx(nx1, ny1, dispW, dispH)
        val (x2, y2) = mapNormalizedToScreenPx(nx2, ny2, dispW, dispH)

        val ok = when (backend) {
            RemoteControlBackend.SHIZUKU -> runCatching {
                shizukuServiceProvider()?.injectSwipe(x1, y1, x2, y2, dur) == true
            }.getOrDefault(false)
            RemoteControlBackend.ACCESSIBILITY -> FolioRemoteControlService.instance?.performSwipe(x1, y1, x2, y2, dur.toLong()) == true
            RemoteControlBackend.NONE -> false
        }
        return if (ok) true to "ok" else false to "滑动执行失败"
    }

    private fun handleKey(
        payload: Map<String, Any?>,
        backend: RemoteControlBackend,
        dispW: Int,
        dispH: Int
    ): Pair<Boolean, String> {
        val actionName = payload["action"]?.toString()?.lowercase().orEmpty()
        val explicitCode = asDouble(payload["keyCode"])?.toInt()

        if (actionName == "notifications") {
            val ok = when (backend) {
                RemoteControlBackend.SHIZUKU -> runCatching {
                    // Swipe smoothly down from top status bar center to pull down Honor/Android notification shade
                    shizukuServiceProvider()?.injectSwipe(dispW * 0.5f, 8f, dispW * 0.5f, dispH * 0.58f, 220) == true
                }.getOrDefault(false)
                RemoteControlBackend.ACCESSIBILITY -> FolioRemoteControlService.instance?.performSystemAction("notifications") == true
                RemoteControlBackend.NONE -> false
            }
            return if (ok) true to "ok" else false to "下拉通知栏失败"
        }

        val keyCode = resolveKeyCode(actionName, explicitCode)
        if (keyCode <= 0) return false to "不支持的按键: $actionName"

        val ok = when (backend) {
            RemoteControlBackend.SHIZUKU -> runCatching {
                shizukuServiceProvider()?.injectKeyEvent(keyCode) == true
            }.getOrDefault(false)
            RemoteControlBackend.ACCESSIBILITY -> {
                FolioRemoteControlService.instance?.performSystemAction(actionName, keyCode) == true
            }
            RemoteControlBackend.NONE -> false
        }
        return if (ok) true to "ok" else {
            if (backend == RemoteControlBackend.ACCESSIBILITY) {
                false to "无障碍模式仅支持返回/主页/多任务/通知栏/锁屏，音量与键盘按键需 Shizuku"
            } else {
                false to "按键发送失败"
            }
        }
    }

    private fun handleText(
        payload: Map<String, Any?>,
        backend: RemoteControlBackend
    ): Pair<Boolean, String> {
        val text = payload["text"]?.toString().orEmpty()
        if (text.isEmpty()) return false to "输入内容为空"

        return when (backend) {
            RemoteControlBackend.SHIZUKU -> {
                val svc = shizukuServiceProvider() ?: return false to "Shizuku 未连接"
                val isSimpleAscii = text.all { it.code in 0x21..0x7E && it != '\'' && it != '"' && it != '\\' && it != '$' && it != '`' }
                if (isSimpleAscii && text.length <= 48 && context == null) {
                    val ok = runCatching { svc.runInputCommand("text", text, "", "", "", "") }.getOrDefault(false)
                    return if (ok) true to "ok" else false to "文本输入失败"
                }
                // Universal Unicode / Chinese / Emoji path: write phone clipboard + inject KEYCODE_PASTE (279)
                val clipOk = writePhoneClipboardSync(text)
                if (clipOk) {
                    Thread.sleep(35L)
                    val pasted = runCatching { svc.injectKeyEvent(KeyEvent.KEYCODE_PASTE) }.getOrDefault(false)
                    if (pasted) return true to "ok"
                }
                // Fallback for simple ASCII when clipboard paste fails
                if (isSimpleAscii) {
                    val ok = runCatching { svc.runInputCommand("text", text, "", "", "", "") }.getOrDefault(false)
                    if (ok) return true to "ok"
                }
                false to "文本输入失败，请先点击手机输入框获取焦点"
            }
            RemoteControlBackend.ACCESSIBILITY -> {
                val ok = FolioRemoteControlService.instance?.inputTextToFocusedNode(text) == true
                if (ok) true to "ok" else false to "请先点击手机输入框获取焦点后再发送文字"
            }
            RemoteControlBackend.NONE -> false to "未开启操控权限"
        }
    }

    private fun writePhoneClipboardSync(text: String): Boolean {
        val ctx = context ?: return false
        val latch = CountDownLatch(1)
        var success = false
        Handler(Looper.getMainLooper()).post {
            try {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("FolioRemote", text))
                success = true
            } catch (_: Throwable) {
                success = false
            } finally {
                latch.countDown()
            }
        }
        latch.await(600L, TimeUnit.MILLISECONDS)
        return success
    }

    private fun asDouble(raw: Any?): Double? = when (raw) {
        is Number -> raw.toDouble()
        is String -> raw.toDoubleOrNull()
        else -> null
    }

    companion object {
        /**
         * Pure-JVM testable normalized `[0.0..1.0]` -> physical screen pixel coordinate mapper.
         */
        fun mapNormalizedToScreenPx(
            nx: Double,
            ny: Double,
            displayWidth: Int,
            displayHeight: Int
        ): Pair<Float, Float> {
            val w = displayWidth.coerceAtLeast(1)
            val h = displayHeight.coerceAtLeast(1)
            val clampedX = nx.coerceIn(0.0, 1.0)
            val clampedY = ny.coerceIn(0.0, 1.0)
            val px = (clampedX * (w - 1)).toFloat().coerceIn(0f, (w - 1).toFloat())
            val py = (clampedY * (h - 1)).toFloat().coerceIn(0f, (h - 1).toFloat())
            return px to py
        }

        fun resolveKeyCode(action: String, explicitKeyCode: Int? = null): Int {
            if (explicitKeyCode != null && explicitKeyCode in 1..320) return explicitKeyCode
            return when (action.lowercase()) {
                "back" -> KeyEvent.KEYCODE_BACK
                "home" -> KeyEvent.KEYCODE_HOME
                "recents", "overview", "app_switch" -> KeyEvent.KEYCODE_APP_SWITCH
                "power", "lock" -> KeyEvent.KEYCODE_POWER
                "vol_up", "volume_up" -> KeyEvent.KEYCODE_VOLUME_UP
                "vol_down", "volume_down" -> KeyEvent.KEYCODE_VOLUME_DOWN
                "enter" -> KeyEvent.KEYCODE_ENTER
                "backspace", "del" -> KeyEvent.KEYCODE_DEL
                "escape", "esc" -> KeyEvent.KEYCODE_ESCAPE
                "tab" -> KeyEvent.KEYCODE_TAB
                "space" -> KeyEvent.KEYCODE_SPACE
                "up" -> KeyEvent.KEYCODE_DPAD_UP
                "down" -> KeyEvent.KEYCODE_DPAD_DOWN
                "left" -> KeyEvent.KEYCODE_DPAD_LEFT
                "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
                "paste" -> KeyEvent.KEYCODE_PASTE
                else -> -1
            }
        }
    }
}
