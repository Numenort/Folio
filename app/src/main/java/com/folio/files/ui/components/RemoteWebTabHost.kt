package com.folio.files.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.folio.files.BuildConfig
import com.folio.files.engine.PathRouter
import com.folio.files.model.BrowserTab
import com.folio.files.ui.theme.FolioPalette
import com.folio.files.ui.theme.FolioThemeTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

@Immutable
data class RemoteTabLoadState(
    val progress: Int = 100,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Keep-alive pool of live [WebView] instances keyed by remote [BrowserTab.id].
 * Switching to a local Home tab or another remote tab hides the container (`View.GONE`) WITHOUT
 * destroying the WebView, so live screen mirroring, WebSocket remote control, and file transfers
 * stay completely uninterrupted across tab switches!
 */
class RemoteWebTabPool(
    private val scope: CoroutineScope,
    private val onLaunchFileChooser: (Intent, ValueCallback<Array<Uri>>) -> Unit,
    private val onScreenModalChanged: (tabId: String, active: Boolean) -> Unit,
    private val onFullscreenChanged: (tabId: String, fullscreen: Boolean) -> Unit,
    private val onDownloadSaved: (destDirPath: String, message: String) -> Unit,
    private val onToast: (String) -> Unit
) {
    private var hostLayout: FrameLayout? = null
    private val webViews = LinkedHashMap<String, WebView>()
    private val loadedUrls = HashMap<String, String>()
    private var currentPalette: FolioPalette? = null
    val loadStates = mutableStateMapOf<String, RemoteTabLoadState>()

    fun applyTheme(palette: FolioPalette) {
        if (currentPalette == palette) return
        currentPalette = palette
        webViews.values.forEach { wv -> injectPaletteIntoWebView(wv, palette) }
    }

    private fun injectPaletteIntoWebView(wv: WebView, palette: FolioPalette) {
        val isDark = palette.canvas.luminance() < 0.2f
        val isOled = isDark && palette.canvas == Color.Black
        val mode = when {
            isOled -> "oled"
            isDark -> "dark"
            else -> "light"
        }
        wv.setBackgroundColor(palette.canvas.toArgb())
        val bg = palette.canvas.toCssHex()
        val surface = palette.surfaceElevated.toCssHex()
        val subtle = palette.surfaceSubtle.toCssHex()
        val hover = if (isDark) palette.surfaceSubtle.toCssHex() else palette.canvas.toCssHex()
        val text = palette.textPrimary.toCssHex()
        val text2 = palette.textSecondary.toCssHex()
        val muted = palette.textMuted.toCssHex()
        val border = palette.hairline.toCssHex()
        val accent = palette.accent.toCssHex()
        val accentSoft = palette.accentSoft.toCssHex()
        val danger = palette.danger.toCssHex()
        val success = palette.success.toCssHex()
        val warn = palette.warning.toCssHex()
        val scheme = if (isDark) "dark" else "light"
        val shadow = if (isDark) "0 12px 32px rgba(0,0,0,0.45)" else "0 8px 28px rgba(15,23,42,0.07)"
        val cardShadow = if (isDark) "0 2px 12px rgba(0,0,0,0.3)" else "0 2px 10px rgba(15,23,42,0.05)"
        val js = """
            (function(){
              var r = document.documentElement;
              if (!r) return;
              r.setAttribute('data-theme', '$mode');
              r.style.colorScheme = '$scheme';
              var s = r.style;
              s.setProperty('--bg', '$bg');
              s.setProperty('--surface', '$surface');
              s.setProperty('--surface-hover', '$hover');
              s.setProperty('--subtle', '$subtle');
              s.setProperty('--text', '$text');
              s.setProperty('--text-2', '$text2');
              s.setProperty('--muted', '$muted');
              s.setProperty('--border', '$border');
              s.setProperty('--accent', '$accent');
              s.setProperty('--accent-soft', '$accentSoft');
              s.setProperty('--accent-ring', '$accent');
              s.setProperty('--danger', '$danger');
              s.setProperty('--success', '$success');
              s.setProperty('--warn', '$warn');
              s.setProperty('--shadow', '$shadow');
              s.setProperty('--card-shadow', '$cardShadow');
            })();
        """.trimIndent()
        runCatching { wv.evaluateJavascript(js, null) }
    }

    private fun Color.toCssHex(): String {
        val argb = this.toArgb()
        return String.format("#%06X", argb and 0xFFFFFF)
    }

    fun attachHost(frameLayout: FrameLayout) {
        if (hostLayout === frameLayout) return
        hostLayout = frameLayout
        webViews.values.forEach { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            frameLayout.addView(
                wv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    fun syncTabs(
        context: Context,
        remoteTabs: List<BrowserTab>,
        activeRemoteTabId: String?
    ) {
        val host = hostLayout ?: return
        val aliveIds = remoteTabs.mapTo(HashSet()) { it.id }

        // Destroy any closed remote tab WebViews immediately so server streams close cleanly
        val removed = webViews.keys.filter { it !in aliveIds }
        for (id in removed) {
            destroyWebView(id)
        }

        // Create WebView for any newly added remote tabs
        for (tab in remoteTabs) {
            val url = tab.remoteUrl ?: continue
            val existing = webViews[tab.id]
            if (existing == null) {
                val wv = createConfiguredWebView(context, tab.id, url)
                webViews[tab.id] = wv
                loadedUrls[tab.id] = url
                host.addView(
                    wv,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            } else if (loadedUrls[tab.id] != url) {
                loadedUrls[tab.id] = url
                existing.loadUrl(url)
            }
        }

        // Toggle visibility cleanly without detaching live WebViews
        val showHost = activeRemoteTabId != null && webViews.containsKey(activeRemoteTabId)
        host.visibility = if (showHost) View.VISIBLE else View.GONE
        for ((id, wv) in webViews) {
            wv.visibility = if (showHost && id == activeRemoteTabId) View.VISIBLE else View.GONE
        }
    }

    fun reload(tabId: String) {
        val wv = webViews[tabId] ?: return
        loadStates[tabId] = RemoteTabLoadState(progress = 15, isLoading = true, errorMessage = null)
        val fallbackUrl = loadedUrls[tabId]
        if (wv.url.isNullOrBlank() || wv.url == "about:blank") {
            if (!fallbackUrl.isNullOrBlank()) wv.loadUrl(fallbackUrl)
        } else {
            wv.reload()
        }
    }

    fun exitFullscreen(tabId: String) {
        onFullscreenChanged(tabId, false)
        val wv = webViews[tabId] ?: return
        wv.evaluateJavascript(
            "(function(){ if (typeof window.__folioExitScreenFullscreen === 'function') window.__folioExitScreenFullscreen(); })()",
            null
        )
    }

    fun handleBack(tabId: String, onUnhandled: () -> Unit) {
        val wv = webViews[tabId]
        if (wv == null) {
            onUnhandled()
            return
        }
        wv.evaluateJavascript(
            "(function(){ return (typeof window.__folioHandleBack === 'function') ? !!window.__folioHandleBack() : false; })()"
        ) { raw ->
            if (raw?.trim() == "true") {
                return@evaluateJavascript
            }
            if (wv.canGoBack()) {
                wv.goBack()
            } else {
                onUnhandled()
            }
        }
    }

    fun destroyAll() {
        val ids = webViews.keys.toList()
        ids.forEach { destroyWebView(it) }
        hostLayout = null
    }

    private fun destroyWebView(tabId: String) {
        onFullscreenChanged(tabId, false)
        loadStates.remove(tabId)
        loadedUrls.remove(tabId)
        val wv = webViews.remove(tabId) ?: return
        runCatching {
            wv.stopLoading()
            wv.loadUrl("about:blank")
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.removeJavascriptInterface("FolioBridge")
            wv.destroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(context: Context, tabId: String, initialUrl: String): WebView {
        loadStates[tabId] = RemoteTabLoadState(progress = 10, isLoading = true, errorMessage = null)
        val wv = WebView(context)
        currentPalette?.let { wv.setBackgroundColor(it.canvas.toArgb()) }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = "$userAgentString FolioAndroidClient/${BuildConfig.VERSION_NAME}"
        }

        wv.addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onScreenModalChanged(active: Boolean) {
                    scope.launch(Dispatchers.Main) {
                        onScreenModalChanged(tabId, active)
                        if (!active) onFullscreenChanged(tabId, false)
                    }
                }

                @JavascriptInterface
                fun setFullscreen(enabled: Boolean) {
                    scope.launch(Dispatchers.Main) {
                        onFullscreenChanged(tabId, enabled)
                    }
                }

                @JavascriptInterface
                fun saveBase64File(fileName: String, mimeType: String?, base64Data: String) {
                    scope.launch(Dispatchers.IO) {
                        val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank {
                            "Folio_截屏_${System.currentTimeMillis()}.png"
                        }
                        val dlDir = resolveDownloadDir()
                        val existing = dlDir.list()?.toSet().orEmpty()
                        val finalName = if (safeName in existing) {
                            PathRouter.generateNonConflictingName(existing, safeName, false)
                        } else safeName
                        val target = File(dlDir, finalName)
                        val result = runCatching {
                            val cleanB64 = base64Data.substringAfter("base64,", base64Data)
                            val bytes = Base64.decode(cleanB64, Base64.DEFAULT)
                            FileOutputStream(target).use { it.write(bytes) }
                            target
                        }
                        withContext(Dispatchers.Main) {
                            result.fold(
                                onSuccess = {
                                    onDownloadSaved(dlDir.absolutePath, "已保存到 Download：${it.name}")
                                },
                                onFailure = {
                                    onToast("保存截屏失败：${it.message}")
                                }
                            )
                        }
                    }
                }
            },
            "FolioBridge"
        )

        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                loadStates[tabId] = RemoteTabLoadState(progress = 18, isLoading = true, errorMessage = null)
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                if (view != null) {
                    currentPalette?.let { injectPaletteIntoWebView(view, it) }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (view != null) {
                    currentPalette?.let { injectPaletteIntoWebView(view, it) }
                }
                val cur = loadStates[tabId]
                if (cur?.errorMessage == null) {
                    loadStates[tabId] = RemoteTabLoadState(progress = 100, isLoading = false, errorMessage = null)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val desc = error?.description?.toString().orEmpty()
                    loadStates[tabId] = RemoteTabLoadState(
                        progress = 100,
                        isLoading = false,
                        errorMessage = if (desc.isNotBlank()) "无法连接目标设备（$desc）" else "无法连接目标设备，请确认两台设备在同一 Wi-Fi 且对方快传服务已开启"
                    )
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                val cur = loadStates[tabId]
                if (cur?.errorMessage == null) {
                    loadStates[tabId] = RemoteTabLoadState(
                        progress = newProgress,
                        isLoading = newProgress in 1..99,
                        errorMessage = null
                    )
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null) return false
                val intent = runCatching {
                    fileChooserParams?.createIntent()?.apply {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }.getOrNull() ?: Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                onLaunchFileChooser(intent, filePathCallback)
                return true
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (url.startsWith("blob:", ignoreCase = true) || url.startsWith("data:", ignoreCase = true)) {
                return@setDownloadListener
            }
            val cookie = CookieManager.getInstance().getCookie(url).orEmpty()
            val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .ifBlank { "Folio_download_${System.currentTimeMillis()}" }
            onToast("开始下载：$guessed")
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val dlDir = resolveDownloadDir()
                    val existing = dlDir.list()?.toSet().orEmpty()
                    val finalName = if (guessed in existing) {
                        PathRouter.generateNonConflictingName(existing, guessed, false)
                    } else guessed
                    val dst = File(dlDir, finalName)
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        instanceFollowRedirects = true
                        if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                        if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                    }
                    try {
                        val code = conn.responseCode
                        if (code !in 200..299) throw IllegalStateException("HTTP $code")
                        conn.inputStream.use { input ->
                            FileOutputStream(dst).use { out ->
                                input.copyTo(out, 64 * 1024)
                            }
                        }
                        dlDir.absolutePath to dst.name
                    } finally {
                        conn.disconnect()
                    }
                }
                withContext(Dispatchers.Main) {
                    res.fold(
                        onSuccess = { (dir, name) ->
                            onDownloadSaved(dir, "已下载到 Download：$name")
                        },
                        onFailure = { e ->
                            onToast("下载失败：${e.message}")
                        }
                    )
                }
            }
        }

        wv.loadUrl(initialUrl)
        return wv
    }

    private fun resolveDownloadDir(): File {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }
}

@Composable
fun rememberRemoteWebTabPool(
    onLaunchFileChooser: (Intent, ValueCallback<Array<Uri>>) -> Unit,
    onScreenModalChanged: (tabId: String, active: Boolean) -> Unit,
    onFullscreenChanged: (tabId: String, fullscreen: Boolean) -> Unit,
    onDownloadSaved: (destDirPath: String, message: String) -> Unit,
    onToast: (String) -> Unit
): RemoteWebTabPool {
    val scope = rememberCoroutineScope()
    val pool = remember {
        RemoteWebTabPool(
            scope = scope,
            onLaunchFileChooser = onLaunchFileChooser,
            onScreenModalChanged = onScreenModalChanged,
            onFullscreenChanged = onFullscreenChanged,
            onDownloadSaved = onDownloadSaved,
            onToast = onToast
        )
    }
    DisposableEffect(pool) {
        onDispose {
            pool.destroyAll()
        }
    }
    return pool
}

/**
 * Always-mounted keep-alive container for remote LAN web tabs.
 * When [activeRemoteTab] is null, the underlying FrameLayout is `View.GONE` (zero touch interception
 * and zero redraw overhead) while keeping live screen-mirror & remote-control sessions alive.
 */
@Composable
fun RemoteWebTabHostLayer(
    pool: RemoteWebTabPool,
    remoteTabs: List<BrowserTab>,
    activeRemoteTab: BrowserTab?,
    onRescanQr: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val activeId = activeRemoteTab?.id
    val loadState = activeId?.let { pool.loadStates[it] }
    pool.applyTheme(palette)

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    visibility = View.GONE
                    pool.attachHost(this)
                    pool.syncTabs(ctx, remoteTabs, activeId)
                }
            },
            update = { frame ->
                pool.attachHost(frame)
                pool.syncTabs(frame.context, remoteTabs, activeId)
            }
        )

        if (activeRemoteTab != null && loadState?.isLoading == true) {
            LinearProgressIndicator(
                progress = { (loadState.progress / 100f).coerceIn(0.05f, 1f) },
                color = palette.accent,
                trackColor = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .align(Alignment.TopCenter)
            )
        }

        val err = if (activeRemoteTab != null) loadState?.errorMessage else null
        if (activeRemoteTab != null && !err.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.canvas),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 380.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(palette.surfaceElevated)
                        .border(0.6.dp, palette.hairline, RoundedCornerShape(22.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.danger.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiOff,
                            contentDescription = null,
                            tint = palette.danger,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Text(
                        text = "未能连接到远程设备",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = activeRemoteTab.remoteHostLabel ?: activeRemoteTab.remoteUrl.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRescanQr,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("重新扫码")
                        }
                        Button(
                            onClick = { pool.reload(activeRemoteTab.id) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("重试连接", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
