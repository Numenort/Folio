package com.folio.files.lan

import androidx.compose.runtime.Immutable
import com.folio.files.engine.NaturalSortComparator
import com.folio.files.engine.PathRouter
import com.folio.files.engine.TrashManager
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import com.folio.files.util.SimpleJson
import com.folio.files.util.SimpleJson.str
import com.folio.files.util.SimpleJson.strList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class LanTransferDirection {
    UPLOAD,
    DOWNLOAD,
    ACTION
}

@Immutable
data class LanTransferLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val direction: LanTransferDirection,
    val title: String,
    val detail: String,
    val clientIp: String
)

@Immutable
data class LanConnectedClient(
    val id: String,
    val ip: String,
    val deviceLabel: String,
    val viaWebDav: Boolean = false,
    val connectedAtMs: Long = System.currentTimeMillis(),
    val lastSeenAtMs: Long = System.currentTimeMillis()
)

@Immutable
data class LanServerState(
    val isRunning: Boolean = false,
    val port: Int = 8899,
    val urls: List<String> = emptyList(),
    val qrAuthUrl: String = "",
    val webDavEnabled: Boolean = true,
    val webDavUrl: String = "",
    val webDavUsername: String = "folio",
    val sharedRootPath: String = "",
    val sharedRootLabel: String = "内部存储",
    val pinEnabled: Boolean = true,
    val pinCode: String = "",
    val readOnly: Boolean = false,
    val idleTimeoutMinutes: Int = 15,
    val activeTransfers: Int = 0,
    val bytesSent: Long = 0L,
    val bytesReceived: Long = 0L,
    val clipboardText: String = "",
    val connectedClients: List<LanConnectedClient> = emptyList(),
    val recentLogs: List<LanTransferLogEntry> = emptyList(),
    val autoStoppedMessage: String? = null,
    val error: String? = null
)

/**
 * Pure-JDK, zero-dependency embedded HTTP/1.1 + WebDAV LAN file-transfer server compatible with
 * macOS (Safari / Chrome / Finder Cmd+K) and Windows (Edge / Chrome / Explorer Map Network Drive).
 *
 * Highlights:
 * - Constant ~256 KB memory streaming uploads (3x concurrent from Web UI, rename/overwrite/skip conflicts)
 * - Built-in RFC 4918 WebDAV at `/dav` for native Finder / Explorer disk mounting
 * - HTTP Range (206 Partial Content) resumable downloads & inline media playback
 * - RFC 5987 UTF-8 Content-Disposition (no garbled Chinese filenames)
 * - Streaming chunked ZIP batch downloads (ZERO temp disk space on phone)
 * - Per-device session cookies + one-time QR auto-login + kick client + idle auto-stop watchdog
 * - Recursive global search, quick shortcuts, move/copy, online text save, thumbnails & media info
 */
class LanWebServer(
    private val deviceName: String,
    private val webHtmlProvider: () -> ByteArray,
    private val allowedTrashRootsProvider: () -> List<String>,
    private val onFilesChanged: (String) -> Unit = {},
    private val thumbnailProvider: ((File, Int) -> ByteArray?)? = null,
    private val mediaInfoProvider: ((File) -> Map<String, Any?>?)? = null,
    private val screenMirror: LanScreenMirrorEngine? = null,
    private val remoteControl: LanRemoteControlEngine? = null,
    private val onRequestRemoteControlAuth: (() -> Pair<Boolean, String>)? = null,
    private val onAutoIdleStopped: () -> Unit = {}
) {
    private val _state = MutableStateFlow(LanServerState(pinCode = generatePin()))
    val state: StateFlow<LanServerState> = _state.asStateFlow()

    private val running = AtomicBoolean(false)
    private val activeTransfers = AtomicInteger(0)
    private val bytesSent = AtomicLong(0L)
    private val bytesReceived = AtomicLong(0L)
    private val lastActivityMs = AtomicLong(System.currentTimeMillis())

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null

    @Volatile
    private var idleWatchdogThread: Thread? = null

    @Volatile
    private var workerPool: ExecutorService? = null

    @Volatile
    private var rootDir: File = File("/storage/emulated/0")

    @Volatile
    private var qrOneTimeToken: String = randomToken(18)

    private val activeSessions = ConcurrentHashMap<String, LanConnectedClient>()
    private val activeClients = ConcurrentHashMap<String, LanConnectedClient>()
    private val kickedIps = ConcurrentHashMap<String, Long>()

    private val webDavHandler = LanWebDavHandler(
        rootDirProvider = { rootDir },
        isReadOnly = { _state.value.readOnly },
        isRunning = { running.get() },
        allowedTrashRootsProvider = allowedTrashRootsProvider,
        onFilesChanged = onFilesChanged,
        onBeginTransfer = ::beginTransfer,
        onEndTransfer = ::endTransfer,
        onSentBytes = ::addSentBytes,
        onReceivedBytes = ::addReceivedBytes,
        onLog = ::addLog,
        copyChunkedInput = ::copyChunkedInput
    )

    fun start(
        sharedRootPath: String,
        sharedRootLabel: String,
        pinEnabled: Boolean = _state.value.pinEnabled,
        readOnly: Boolean = _state.value.readOnly,
        webDavEnabled: Boolean = _state.value.webDavEnabled,
        idleTimeoutMinutes: Int = _state.value.idleTimeoutMinutes,
        bindHost: String? = null,
        preferredPort: Int = 8899
    ): Result<LanServerState> {
        if (running.get()) {
            updateSettings(sharedRootPath, sharedRootLabel, pinEnabled, readOnly, webDavEnabled, idleTimeoutMinutes)
            return Result.success(_state.value)
        }
        return runCatching {
            val targetRoot = File(PathRouter.normalize(sharedRootPath))
            require(targetRoot.exists() && targetRoot.isDirectory) { "共享目录不存在或不可访问" }
            rootDir = targetRoot.canonicalFile
            activeSessions.clear()
            activeClients.clear()
            kickedIps.clear()
            qrOneTimeToken = randomToken(18)
            val pin = _state.value.pinCode.ifBlank { generatePin() }

            val ss = bindServerSocket(bindHost, preferredPort)
            serverSocket = ss
            running.set(true)
            bytesSent.set(0L)
            bytesReceived.set(0L)
            activeTransfers.set(0)
            lastActivityMs.set(System.currentTimeMillis())

            val actualPort = ss.localPort
            val ips = if (bindHost != null && bindHost != "0.0.0.0") {
                listOf(bindHost)
            } else {
                LanNetworkUtils.discoverLanIpv4Addresses()
            }
            val urls = ips.map { "http://$it:$actualPort" }
            val primaryBase = urls.firstOrNull().orEmpty()

            val pool = Executors.newCachedThreadPool { r ->
                Thread(r, "FolioLanWorker").apply { isDaemon = true }
            }
            workerPool = pool

            val thread = Thread({ acceptLoop(ss, pool) }, "FolioLanAccept").apply {
                isDaemon = true
                start()
            }
            acceptThread = thread

            val watchdog = Thread({ idleWatchdogLoop() }, "FolioLanIdleWatchdog").apply {
                isDaemon = true
                start()
            }
            idleWatchdogThread = watchdog

            val newState = _state.value.copy(
                isRunning = true,
                port = actualPort,
                urls = urls,
                qrAuthUrl = buildQrUrl(primaryBase, pinEnabled),
                webDavEnabled = webDavEnabled,
                webDavUrl = if (primaryBase.isNotEmpty()) "$primaryBase/dav" else "",
                sharedRootPath = rootDir.absolutePath,
                sharedRootLabel = sharedRootLabel,
                pinEnabled = pinEnabled,
                pinCode = pin,
                readOnly = readOnly,
                idleTimeoutMinutes = idleTimeoutMinutes.coerceAtLeast(0),
                activeTransfers = 0,
                bytesSent = 0L,
                bytesReceived = 0L,
                connectedClients = emptyList(),
                autoStoppedMessage = null,
                error = if (urls.isEmpty()) "未检测到局域网 Wi-Fi 或热点 IP，请连接 Wi-Fi 后刷新" else null
            )
            _state.value = newState
            newState
        }.onFailure { err ->
            stop()
            _state.update { it.copy(isRunning = false, error = err.message ?: "启动局域网快传失败") }
        }
    }

    fun stop(autoStoppedReason: String? = null) {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { workerPool?.shutdownNow() }
        workerPool = null
        acceptThread = null
        runCatching { idleWatchdogThread?.interrupt() }
        idleWatchdogThread = null
        activeSessions.clear()
        activeClients.clear()
        kickedIps.clear()
        qrOneTimeToken = randomToken(18)
        _state.update {
            it.copy(
                isRunning = false,
                activeTransfers = 0,
                connectedClients = emptyList(),
                autoStoppedMessage = autoStoppedReason,
                error = null
            )
        }
    }

    fun refreshAddresses() {
        if (!running.get()) return
        val port = serverSocket?.localPort ?: _state.value.port
        val ips = LanNetworkUtils.discoverLanIpv4Addresses()
        val urls = ips.map { ip -> "http://$ip:$port" }
        val primaryBase = urls.firstOrNull().orEmpty()
        _state.update {
            it.copy(
                urls = urls,
                qrAuthUrl = buildQrUrl(primaryBase, it.pinEnabled),
                webDavUrl = if (primaryBase.isNotEmpty()) "$primaryBase/dav" else "",
                error = if (ips.isEmpty()) "未检测到局域网 Wi-Fi 或热点 IP，请连接同一 Wi-Fi 或开启热点" else null
            )
        }
    }

    fun updateSettings(
        sharedRootPath: String? = null,
        sharedRootLabel: String? = null,
        pinEnabled: Boolean? = null,
        readOnly: Boolean? = null,
        webDavEnabled: Boolean? = null,
        idleTimeoutMinutes: Int? = null
    ) {
        if (sharedRootPath != null) {
            val f = File(PathRouter.normalize(sharedRootPath))
            if (f.exists() && f.isDirectory) {
                rootDir = f.canonicalFile
            }
        }
        lastActivityMs.set(System.currentTimeMillis())
        _state.update { cur ->
            val nextPinEnabled = pinEnabled ?: cur.pinEnabled
            val primaryBase = cur.urls.firstOrNull().orEmpty()
            cur.copy(
                sharedRootPath = sharedRootPath?.let { rootDir.absolutePath } ?: cur.sharedRootPath,
                sharedRootLabel = sharedRootLabel ?: cur.sharedRootLabel,
                pinEnabled = nextPinEnabled,
                readOnly = readOnly ?: cur.readOnly,
                webDavEnabled = webDavEnabled ?: cur.webDavEnabled,
                idleTimeoutMinutes = idleTimeoutMinutes?.coerceAtLeast(0) ?: cur.idleTimeoutMinutes,
                qrAuthUrl = buildQrUrl(primaryBase, nextPinEnabled)
            )
        }
    }

    fun regeneratePin(): String {
        val next = generatePin()
        activeSessions.clear()
        activeClients.clear()
        qrOneTimeToken = randomToken(18)
        _state.update { cur ->
            val primaryBase = cur.urls.firstOrNull().orEmpty()
            cur.copy(
                pinCode = next,
                connectedClients = emptyList(),
                qrAuthUrl = buildQrUrl(primaryBase, cur.pinEnabled)
            )
        }
        return next
    }

    fun regenerateQrToken(): String {
        qrOneTimeToken = randomToken(18)
        val url = buildQrUrl(_state.value.urls.firstOrNull().orEmpty(), _state.value.pinEnabled)
        _state.update { it.copy(qrAuthUrl = url) }
        return url
    }

    /**
     * Immediately disconnects a connected desktop/mobile client by revoking its session
     * and blocking that IP's existing credentials until re-authorized.
     */
    fun kickClient(clientId: String): Boolean {
        val removed = activeClients.remove(clientId)
        activeSessions.remove(clientId)
        if (removed != null) {
            // Also revoke any other sessions belonging to the same client IP & block for 2 minutes unless re-authed via PIN/QR
            activeSessions.entries.removeIf { it.value.ip == removed.ip }
            activeClients.entries.removeIf { it.value.ip == removed.ip }
            kickedIps[removed.ip] = System.currentTimeMillis() + 120_000L
            emitConnectedClients()
            addLog(LanTransferDirection.ACTION, "已断开设备连接", "${removed.deviceLabel} (${removed.ip})", removed.ip)
            return true
        }
        return false
    }

    fun setClipboardText(text: String) {
        lastActivityMs.set(System.currentTimeMillis())
        _state.update { it.copy(clipboardText = text) }
    }

    private fun buildQrUrl(primaryBase: String, pinEnabled: Boolean): String {
        if (primaryBase.isEmpty()) return ""
        return if (pinEnabled) "$primaryBase/?qr=$qrOneTimeToken" else primaryBase
    }

    private fun idleWatchdogLoop() {
        while (running.get()) {
            try {
                Thread.sleep(15_000L)
            } catch (_: InterruptedException) {
                break
            }
            if (!running.get()) break
            val timeoutMin = _state.value.idleTimeoutMinutes
            if (timeoutMin <= 0) continue
            if (activeTransfers.get() > 0) {
                lastActivityMs.set(System.currentTimeMillis())
                continue
            }
            val idleMs = System.currentTimeMillis() - lastActivityMs.get()
            if (idleMs >= timeoutMin * 60_000L) {
                val msg = "连续 $timeoutMin 分钟无访问，已自动关闭局域网服务以省电"
                addLog(LanTransferDirection.ACTION, "空闲自动停止", msg, "local")
                stop(autoStoppedReason = msg)
                runCatching { onAutoIdleStopped() }
                break
            }
        }
    }

    private fun bindServerSocket(bindHost: String?, preferredPort: Int): ServerSocket {
        val bindAddr = bindHost?.let { InetAddress.getByName(it) }
        if (preferredPort == 0) {
            return ServerSocket(0, 64, bindAddr).apply { reuseAddress = true }
        }
        for (p in preferredPort..(preferredPort + 20)) {
            try {
                return ServerSocket(p, 64, bindAddr).apply { reuseAddress = true }
            } catch (_: IOException) {
                // Try next port
            }
        }
        return ServerSocket(0, 64, bindAddr).apply { reuseAddress = true }
    }

    private fun acceptLoop(ss: ServerSocket, pool: ExecutorService) {
        while (running.get() && !ss.isClosed) {
            try {
                val client = ss.accept()
                pool.execute { handleClient(client) }
            } catch (_: SocketException) {
                break
            } catch (_: IOException) {
                if (!running.get()) break
            }
        }
    }

    private fun handleClient(socket: Socket) {
        val clientIp = socket.inetAddress?.hostAddress ?: "unknown"
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 30_000
            lastActivityMs.set(System.currentTimeMillis())
            val input = BufferedInputStream(socket.getInputStream(), 256 * 1024)
            val output = BufferedOutputStream(socket.getOutputStream(), 256 * 1024)

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) {
                sendJson(output, 400, "Bad Request", mapOf("error" to "无效请求"))
                return
            }
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val qIdx = rawTarget.indexOf('?')
            val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val queryStr = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else null
            val query = LanNetworkUtils.parseQueryParams(queryStr)

            val headers = LinkedHashMap<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase()
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }

            if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                output.flush()
            }

            val userAgent = headers["user-agent"].orEmpty()

            // --- Route 1: WebDAV mounted at /dav and /dav/... ---
            if (path == "/dav" || path.startsWith("/dav/")) {
                if (!_state.value.webDavEnabled) {
                    sendEmpty(output, 404, "Not Found")
                    return
                }
                if (method != "OPTIONS" && !isWebDavAuthorized(headers, clientIp, userAgent)) {
                    sendWebDavUnauthorized(output)
                    return
                }
                if (method == "PUT" || method == "GET") socket.soTimeout = 180_000
                webDavHandler.handle(method, path, headers, input, output, clientIp)
                return
            }

            if (method == "OPTIONS") {
                sendEmpty(output, 204, "No Content")
                return
            }

            // --- Route 2: Public Web Routes + One-Time QR Auto-Login ---
            when {
                (method == "GET" || method == "HEAD") && (path == "/" || path == "/index.html") -> {
                    val qrParam = query["qr"]
                    if (!qrParam.isNullOrBlank() && qrParam == qrOneTimeToken) {
                        kickedIps.remove(clientIp)
                        val sid = mintSession(clientIp, userAgent, viaWebDav = false)
                        // Rotate one-time QR token immediately so each scan is single-use
                        qrOneTimeToken = randomToken(18)
                        _state.update { cur ->
                            cur.copy(qrAuthUrl = buildQrUrl(cur.urls.firstOrNull().orEmpty(), cur.pinEnabled))
                        }
                        addLog(LanTransferDirection.ACTION, "扫码免密登录", parseUserAgentLabel(userAgent, false), clientIp)
                        val cookie = "folio_sid=$sid; Path=/; HttpOnly; SameSite=Lax"
                        val redirect = buildString {
                            append("HTTP/1.1 302 Found\r\n")
                            append("Location: /\r\n")
                            append("Set-Cookie: ").append(cookie).append("\r\n")
                            append("Cache-Control: no-store\r\n")
                            append("Content-Length: 0\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        output.write(redirect.toByteArray(StandardCharsets.ISO_8859_1))
                        output.flush()
                        return
                    }
                    val html = webHtmlProvider()
                    sendBytes(output, 200, "OK", "text/html; charset=utf-8", html, headOnly = method == "HEAD")
                    return
                }
                method == "GET" && path == "/api/info" -> {
                    val authed = isAuthorized(headers, query, clientIp, userAgent)
                    val st = _state.value
                    val obj = LinkedHashMap<String, Any?>().apply {
                        put("deviceName", deviceName)
                        put("sharedRootLabel", st.sharedRootLabel)
                        put("pinRequired", st.pinEnabled)
                        put("authenticated", authed)
                        put("readOnly", st.readOnly)
                        put("webDavEnabled", st.webDavEnabled)
                        put("webDavUrl", st.webDavUrl)
                        put("webDavUsername", st.webDavUsername)
                        put("idleTimeoutMinutes", st.idleTimeoutMinutes)
                        put("freeBytes", runCatching { rootDir.usableSpace }.getOrDefault(0L))
                        put("totalBytes", runCatching { rootDir.totalSpace }.getOrDefault(0L))
                        put("screenSharing", screenMirror?.isSharing == true)
                        if (authed) {
                            put("clipboardText", st.clipboardText)
                        }
                    }
                    sendJson(output, 200, "OK", obj)
                    return
                }
                method == "POST" && path == "/api/auth" -> {
                    val body = readSmallBody(input, headers, maxBytes = 8 * 1024)
                    val submittedPin = runCatching { SimpleJson.parseObject(body)?.str("pin")?.trim().orEmpty() }.getOrDefault("")
                    val st = _state.value
                    if (!st.pinEnabled || submittedPin == st.pinCode) {
                        kickedIps.remove(clientIp)
                        val sid = mintSession(clientIp, userAgent, viaWebDav = false)
                        val cookie = "folio_sid=$sid; Path=/; HttpOnly; SameSite=Lax"
                        sendJson(
                            output,
                            200,
                            "OK",
                            mapOf("ok" to true),
                            extraHeaders = mapOf("Set-Cookie" to cookie)
                        )
                        addLog(LanTransferDirection.ACTION, "新设备已连接", parseUserAgentLabel(userAgent, false), clientIp)
                    } else {
                        sendJson(output, 401, "Unauthorized", mapOf("error" to "PIN 码错误，请检查手机屏幕"))
                    }
                    return
                }
            }

            // --- Auth Guard for all /api/* endpoints ---
            if (!isAuthorized(headers, query, clientIp, userAgent)) {
                sendJson(output, 401, "Unauthorized", mapOf("error" to "需要 PIN 授权或会话已被手机端断开"))
                return
            }

            when {
                method == "GET" && path == "/api/list" -> handleList(output, query)
                method == "GET" && path == "/api/shortcuts" -> handleShortcuts(output)
                method == "GET" && path == "/api/search" -> handleSearch(output, query)
                method == "GET" && path == "/api/media-info" -> handleMediaInfo(output, query)
                (method == "GET" || method == "HEAD") && path == "/api/thumb" -> {
                    handleThumbnail(output, query, headOnly = method == "HEAD")
                }
                (method == "GET" || method == "HEAD") && path == "/api/download" -> {
                    socket.soTimeout = 120_000
                    handleDownload(output, query, headers, clientIp, headOnly = method == "HEAD")
                }
                method == "POST" && path == "/api/download-zip" -> {
                    socket.soTimeout = 120_000
                    handleDownloadZip(input, output, headers, clientIp)
                }
                method == "POST" && path == "/api/check-conflicts" -> handleCheckConflicts(input, output, headers)
                method == "POST" && path == "/api/upload" -> {
                    socket.soTimeout = 180_000
                    handleUpload(input, output, query, headers, clientIp)
                }
                method == "POST" && path == "/api/mkdir" -> handleMkdir(input, output, headers, clientIp)
                method == "POST" && path == "/api/rename" -> handleRename(input, output, headers, clientIp)
                method == "POST" && path == "/api/move" -> handleMoveOrCopyApi(input, output, headers, clientIp, isMove = true)
                method == "POST" && path == "/api/copy" -> handleMoveOrCopyApi(input, output, headers, clientIp, isMove = false)
                method == "POST" && path == "/api/save-text" -> handleSaveText(input, output, headers, clientIp)
                method == "POST" && path == "/api/trash" -> handleTrash(input, output, headers, clientIp)
                method == "GET" && path == "/api/screen/stats" -> handleScreenStats(output)
                method == "POST" && path == "/api/screen/config" -> handleScreenConfig(input, output, headers)
                method == "POST" && path == "/api/screen/control" -> handleScreenControl(input, output, headers)
                method == "POST" && path == "/api/screen/request-control-auth" -> handleRequestRemoteControlAuth(output, clientIp)
                method == "GET" && path == "/api/screen/ws" -> handleScreenControlWebSocket(socket, input, output, headers)
                method == "GET" && path == "/api/screen/snapshot" -> handleScreenSnapshot(output)
                method == "GET" && path == "/api/screen/h264" -> handleScreenH264Stream(socket, output, clientIp)
                method == "GET" && path == "/api/screen/stream" -> handleScreenStream(socket, output, clientIp)
                method == "GET" && path == "/api/clipboard" -> {
                    sendJson(output, 200, "OK", mapOf("text" to _state.value.clipboardText))
                }
                method == "POST" && path == "/api/clipboard" -> {
                    val body = readSmallBody(input, headers, maxBytes = 256 * 1024)
                    val text = runCatching { SimpleJson.parseObject(body)?.str("text").orEmpty() }.getOrDefault("")
                    _state.update { it.copy(clipboardText = text) }
                    addLog(
                        LanTransferDirection.ACTION,
                        "收到剪贴板文本",
                        text.take(40).ifBlank { "(已清空)" },
                        clientIp
                    )
                    sendJson(output, 200, "OK", mapOf("ok" to true, "text" to text))
                }
                else -> sendJson(output, 404, "Not Found", mapOf("error" to "接口不存在"))
            }
        } catch (_: Exception) {
            // Client closed connection abruptly or socket shut down
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun handleScreenStats(output: OutputStream) {
        val mirror = screenMirror
        val map = LinkedHashMap<String, Any?>()
        if (mirror == null) {
            map["isSharing"] = false
        } else {
            map.putAll(mirror.toStatsMap())
        }
        val rc = remoteControl
        if (rc != null) {
            map.putAll(rc.statusMap())
            if (_state.value.readOnly) {
                map["controlReady"] = false
            }
        } else {
            map["controlEnabled"] = false
            map["controlBackend"] = "none"
            map["controlReady"] = false
        }
        sendJson(output, 200, "OK", map)
    }

    private fun handleRequestRemoteControlAuth(output: OutputStream, clientIp: String) {
        if (_state.value.readOnly) {
            sendJson(output, 403, "Forbidden", mapOf("ok" to false, "error" to "手机端当前为只读模式，已禁用远程操控"))
            return
        }
        val rc = remoteControl
        if (rc != null && !rc.enabled) {
            sendJson(output, 403, "Forbidden", mapOf("ok" to false, "error" to "手机端已关闭「允许远程操控本机」开关"))
            return
        }
        val trigger = onRequestRemoteControlAuth
        if (trigger == null) {
            sendJson(output, 501, "Not Implemented", mapOf("ok" to false, "error" to "当前设备不支持一键拉起授权页"))
            return
        }
        val (ok, msg) = runCatching { trigger() }.getOrElse { false to "拉起授权失败：${it.message}" }
        addLog(LanTransferDirection.ACTION, "远程请求操控授权", msg, clientIp)
        sendJson(output, if (ok) 200 else 500, if (ok) "OK" else "Error", mapOf("ok" to ok, "message" to msg))
    }

    private fun handleScreenControl(input: InputStream, output: OutputStream, headers: Map<String, String>) {
        if (_state.value.readOnly) {
            sendJson(output, 403, "Forbidden", mapOf("ok" to false, "error" to "只读模式下已禁止电脑远程操控手机"))
            return
        }
        val rc = remoteControl
        if (rc == null) {
            sendJson(output, 404, "Not Found", mapOf("ok" to false, "error" to "当前设备未启用远程操控模块"))
            return
        }
        if (!rc.enabled) {
            sendJson(output, 403, "Forbidden", mapOf("ok" to false, "error" to "手机端已关闭「允许电脑操控手机」"))
            return
        }
        if (screenMirror?.isSharing != true) {
            sendJson(output, 503, "Service Unavailable", mapOf("ok" to false, "error" to "请先在手机端开启实时屏幕共享"))
            return
        }
        val body = readSmallBody(input, headers, maxBytes = 16 * 1024)
        val obj = runCatching { SimpleJson.parseObject(body) }.getOrNull().orEmpty()
        val (ok, msg) = rc.executeCommand(obj)
        lastActivityMs.set(System.currentTimeMillis())
        if (ok) {
            sendJson(output, 200, "OK", mapOf("ok" to true, "backend" to rc.activeBackend().id))
        } else {
            sendJson(output, 503, "Service Unavailable", mapOf("ok" to false, "error" to msg, "backend" to rc.activeBackend().id))
        }
    }

    /**
     * Pure-JDK RFC 6455 WebSocket endpoint (`ws://.../api/screen/ws`) for zero-handshake,
     * sub-3ms 60–120Hz real-time remote touch & key control over a single `TCP_NODELAY` socket.
     */
    private fun handleScreenControlWebSocket(
        socket: Socket,
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>
    ) {
        val wsKey = headers["sec-websocket-key"]?.trim()
        if (wsKey.isNullOrEmpty()) {
            sendJson(output, 400, "Bad Request", mapOf("error" to "缺少 Sec-WebSocket-Key"))
            return
        }
        val rc = remoteControl
        if (rc == null) {
            sendJson(output, 404, "Not Found", mapOf("error" to "当前设备未启用远程操控模块"))
            return
        }

        runCatching {
            socket.tcpNoDelay = true
            socket.soTimeout = 0
        }

        val accept = computeWebSocketAcceptKey(wsKey)
        val handshake = (
            "HTTP/1.1 101 Switching Protocols\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Accept: $accept\r\n\r\n"
            ).toByteArray(StandardCharsets.ISO_8859_1)
        output.write(handshake)
        output.flush()

        fun sendWsFrame(opcode: Int, payload: ByteArray) {
            val len = payload.size
            val hdr = when {
                len < 126 -> byteArrayOf((0x80 or opcode).toByte(), len.toByte())
                len <= 65535 -> byteArrayOf(
                    (0x80 or opcode).toByte(),
                    126.toByte(),
                    ((len ushr 8) and 0xFF).toByte(),
                    (len and 0xFF).toByte()
                )
                else -> return
            }
            synchronized(output) {
                output.write(hdr)
                if (len > 0) output.write(payload)
                output.flush()
            }
        }

        fun sendWsError(message: String) {
            val json = SimpleJson.encode(mapOf("ok" to false, "error" to message))
            runCatching { sendWsFrame(0x1, json.toByteArray(StandardCharsets.UTF_8)) }
        }

        fun readFully(buf: ByteArray, off: Int, len: Int): Boolean {
            var readTotal = 0
            while (readTotal < len) {
                val n = input.read(buf, off + readTotal, len - readTotal)
                if (n <= 0) return false
                readTotal += n
            }
            return true
        }

        val hdrBuf = ByteArray(2)
        val maskKey = ByteArray(4)
        val extLenBuf = ByteArray(8)

        try {
            while (running.get() && !socket.isClosed) {
                if (!readFully(hdrBuf, 0, 2)) break
                val b0 = hdrBuf[0].toInt() and 0xFF
                val b1 = hdrBuf[1].toInt() and 0xFF
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var payloadLen = (b1 and 0x7F).toLong()
                if (payloadLen == 126L) {
                    if (!readFully(extLenBuf, 0, 2)) break
                    payloadLen = (((extLenBuf[0].toInt() and 0xFF) shl 8) or (extLenBuf[1].toInt() and 0xFF)).toLong()
                } else if (payloadLen == 127L) {
                    if (!readFully(extLenBuf, 0, 8)) break
                    var v = 0L
                    for (i in 0 until 8) v = (v shl 8) or (extLenBuf[i].toInt() and 0xFF).toLong()
                    payloadLen = v
                }
                if (payloadLen < 0L || payloadLen > 64 * 1024L) break
                if (masked && !readFully(maskKey, 0, 4)) break
                val payload = ByteArray(payloadLen.toInt())
                if (payload.isNotEmpty() && !readFully(payload, 0, payload.size)) break
                if (masked) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor maskKey[i and 3].toInt()).toByte()
                    }
                }

                when (opcode) {
                    0x8 -> { // Close
                        runCatching { sendWsFrame(0x8, ByteArray(0)) }
                        break
                    }
                    0x9 -> { // Ping -> Pong
                        runCatching { sendWsFrame(0xA, payload) }
                    }
                    0x1 -> { // Text command
                        val msg = String(payload, StandardCharsets.UTF_8).trim()
                        if (msg.isEmpty()) continue
                        if (_state.value.readOnly) {
                            sendWsError("只读模式下已禁止电脑远程操控手机")
                            continue
                        }
                        if (!rc.enabled) {
                            sendWsError("手机端已关闭「允许电脑操控手机」")
                            continue
                        }
                        if (screenMirror?.isSharing != true) {
                            sendWsError("请先在手机端开启实时屏幕共享")
                            continue
                        }
                        lastActivityMs.set(System.currentTimeMillis())

                        // Ultra-fast compact touch path: "d 0.5123 0.6412" / "m ..." / "u ..." / "c ..."
                        val firstCh = msg[0]
                        if (msg.length >= 5 && msg[1] == ' ' && (firstCh == 'd' || firstCh == 'm' || firstCh == 'u' || firstCh == 'c')) {
                            val sp2 = msg.indexOf(' ', 2)
                            if (sp2 > 2) {
                                val nx = msg.substring(2, sp2).toDoubleOrNull()
                                val ny = msg.substring(sp2 + 1).toDoubleOrNull()
                                if (nx != null && ny != null) {
                                    val (ok, err) = rc.executeFastTouch(firstCh, nx, ny)
                                    if (!ok && firstCh == 'd') sendWsError(err)
                                    continue
                                }
                            }
                        }

                        // Standard JSON command path (tap / swipe / long_press / key / text)
                        val obj = runCatching { SimpleJson.parseObject(msg) }.getOrNull()
                        if (obj != null) {
                            val (ok, err) = rc.executeCommand(obj)
                            if (!ok) sendWsError(err)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // WebSocket client closed cleanly
        }
    }

    private fun handleScreenConfig(input: InputStream, output: OutputStream, headers: Map<String, String>) {
        val mirror = screenMirror
        if (mirror == null) {
            sendJson(output, 404, "Not Found", mapOf("error" to "设备不支持实时屏幕共享"))
            return
        }
        val body = readSmallBody(input, headers, maxBytes = 16 * 1024)
        val obj = runCatching { SimpleJson.parseObject(body) }.getOrNull().orEmpty()
        val resId = obj["resolution"]?.toString()?.takeIf { it.isNotBlank() }
        val fps = (obj["fps"] as? Number)?.toInt() ?: obj["fps"]?.toString()?.toIntOrNull()
        val quality = (obj["quality"] as? Number)?.toInt() ?: obj["quality"]?.toString()?.toIntOrNull()
        val bitrateMbps = (obj["bitrateMbps"] as? Number)?.toInt() ?: obj["bitrateMbps"]?.toString()?.toIntOrNull()
        val codecId = obj["codec"]?.toString()?.takeIf { it.isNotBlank() }
        mirror.updateConfig(
            resolutionId = resId,
            fps = fps,
            quality = quality,
            bitrateMbps = bitrateMbps,
            codecId = codecId
        )
        lastActivityMs.set(System.currentTimeMillis())
        sendJson(output, 200, "OK", mirror.toStatsMap())
    }

    private fun handleScreenH264Stream(socket: Socket, output: OutputStream, clientIp: String) {
        val mirror = screenMirror
        if (mirror == null || !mirror.isSharing) {
            sendJson(output, 503, "Service Unavailable", mapOf("error" to "手机尚未开启实时屏幕共享"))
            return
        }
        if (mirror.stats.value.codecMode != ScreenStreamCodecMode.H264) {
            sendJson(output, 409, "Conflict", mapOf("error" to "当前处于 MJPEG 模式"))
            return
        }

        mirror.requestKeyFrame()
        val initHdr = mirror.waitForH264InitHeader(timeoutMs = 2500L)
        if (initHdr == null) {
            sendJson(output, 503, "Service Unavailable", mapOf("error" to "H.264 硬件编码器初始化中，请稍候重试"))
            return
        }

        runCatching {
            socket.tcpNoDelay = true
            socket.sendBufferSize = 256 * 1024
            socket.soTimeout = 0
        }

        val httpHdr = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: video/mp4\r\n")
            append("Transfer-Encoding: chunked\r\n")
            append("Cache-Control: no-store, no-cache, must-revalidate\r\n")
            append("X-Folio-Codec: ").append(initHdr.codecString).append("\r\n")
            append("X-Folio-Generation: ").append(initHdr.generation).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.ISO_8859_1)

        fun writeChunk(bytes: ByteArray) {
            if (bytes.isEmpty()) return
            val prefix = (Integer.toHexString(bytes.size) + "\r\n").toByteArray(StandardCharsets.ISO_8859_1)
            output.write(prefix)
            output.write(bytes)
            output.write("\r\n".toByteArray(StandardCharsets.ISO_8859_1))
            output.flush()
            val totalWritten = (prefix.size + bytes.size + 2).toLong()
            mirror.recordSentBytes(totalWritten)
            addSentBytes(totalWritten)
            lastActivityMs.set(System.currentTimeMillis())
        }

        val targetGen = initHdr.generation
        mirror.onViewerConnected()
        beginTransfer()
        addLog(LanTransferDirection.ACTION, "开始查看实时屏幕", "H.264 硬件极速流 (${initHdr.width}×${initHdr.height})", clientIp)

        try {
            output.write(httpHdr)
            writeChunk(initHdr.initSegmentBytes)

            // Trigger immediate IDR keyframe so viewer decodes on the very first fragment (< 40ms!)
            mirror.requestKeyFrame()
            var lastSeq = -1L
            var fragSeq = 1
            var baseDecodeTime90k = 0L
            var prevPtsUs = -1L
            var needKeyFrame = true
            val defaultDur90k = (StreamingFmp4Muxer.TIMESCALE / mirror.stats.value.targetFps.coerceIn(10, 60)).coerceAtLeast(1500)

            while (running.get() && mirror.isSharing && mirror.stats.value.codecMode == ScreenStreamCodecMode.H264) {
                val chunk = mirror.waitForNextH264Chunk(
                    expectedGeneration = targetGen,
                    lastSeq = lastSeq,
                    requireKeyFrame = needKeyFrame,
                    timeoutMs = 1500L
                )
                if (chunk == null) {
                    if (mirror.stats.value.streamGeneration != targetGen) break
                    if (needKeyFrame) mirror.requestKeyFrame()
                    continue
                }
                needKeyFrame = false
                lastSeq = chunk.seq

                // Keep single-frame fMP4 duration tightly bounded (<= 33ms) so static keepalive frames
                // NEVER build up a 100–200ms MSE buffer queue when interactive touch resumes!
                val maxDur90k = maxOf(defaultDur90k, 3_000)
                val dur90k = if (prevPtsUs >= 0L && chunk.ptsUs > prevPtsUs) {
                    (((chunk.ptsUs - prevPtsUs) * StreamingFmp4Muxer.TIMESCALE) / 1_000_000L)
                        .toInt()
                        .coerceIn(750, maxDur90k)
                } else {
                    defaultDur90k
                }
                prevPtsUs = chunk.ptsUs

                val frag = StreamingFmp4Muxer.buildFrameFragment(
                    sequenceNumber = fragSeq++,
                    baseDecodeTime90k = baseDecodeTime90k,
                    duration90k = dur90k,
                    avccPayload = chunk.avccPayload,
                    isKeyFrame = chunk.isKeyFrame
                )
                baseDecodeTime90k += dur90k
                writeChunk(frag)
            }
            output.write("0\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
            output.flush()
        } catch (_: Exception) {
            // Viewer closed or disconnected cleanly
        } finally {
            endTransfer()
            mirror.onViewerDisconnected()
        }
    }

    private fun handleScreenSnapshot(output: OutputStream) {
        val mirror = screenMirror
        val frame = mirror?.getLatestFrame()
        if (mirror == null || !mirror.isSharing || frame == null) {
            sendJson(output, 503, "Service Unavailable", mapOf("error" to "手机尚未开启实时屏幕共享"))
            return
        }
        sendBytes(
            output = output,
            code = 200,
            reason = "OK",
            contentType = "image/jpeg",
            data = frame.jpegBytes,
            extraHeaders = mapOf(
                "Cache-Control" to "no-store",
                "Content-Disposition" to "inline; filename=\"folio_screen.jpg\""
            )
        )
    }

    private fun handleScreenStream(socket: Socket, output: OutputStream, clientIp: String) {
        val mirror = screenMirror
        if (mirror == null || !mirror.isSharing) {
            sendJson(output, 503, "Service Unavailable", mapOf("error" to "手机尚未开启实时屏幕共享"))
            return
        }
        if (mirror.stats.value.codecMode != ScreenStreamCodecMode.MJPEG) {
            sendJson(output, 409, "Conflict", mapOf("error" to "当前处于 H.264 模式"))
            return
        }
        runCatching {
            socket.tcpNoDelay = true
            socket.sendBufferSize = 512 * 1024
            socket.soTimeout = 0
        }
        val boundary = "folioframe"
        val streamHeader = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: multipart/x-mixed-replace; boundary=").append(boundary).append("\r\n")
            append("Cache-Control: no-store, no-cache, must-revalidate\r\n")
            append("Pragma: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.ISO_8859_1)

        mirror.onViewerConnected()
        beginTransfer()
        addLog(LanTransferDirection.ACTION, "开始查看实时屏幕", "MJPEG 高清画面流", clientIp)
        try {
            output.write(streamHeader)
            output.flush()
            var lastSeq = -1L
            while (running.get() && mirror.isSharing && mirror.stats.value.codecMode == ScreenStreamCodecMode.MJPEG) {
                val frame = mirror.waitForNextFrame(lastSeq, timeoutMs = 1000L)
                if (!running.get() || !mirror.isSharing || mirror.stats.value.codecMode != ScreenStreamCodecMode.MJPEG) {
                    break
                }
                if (frame == null) continue
                lastSeq = frame.seq
                val partHdr = (
                    "--$boundary\r\n" +
                        "Content-Type: image/jpeg\r\n" +
                        "Content-Length: ${frame.jpegBytes.size}\r\n\r\n"
                    ).toByteArray(StandardCharsets.ISO_8859_1)
                output.write(partHdr)
                output.write(frame.jpegBytes)
                output.write("\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                output.flush()

                val totalWritten = (partHdr.size + frame.jpegBytes.size + 2).toLong()
                mirror.recordSentBytes(totalWritten)
                addSentBytes(totalWritten)
                lastActivityMs.set(System.currentTimeMillis())
            }
        } catch (_: Exception) {
            // Viewer closed tab or disconnected cleanly
        } finally {
            endTransfer()
            mirror.onViewerDisconnected()
        }
    }

    private fun isIpBlocked(ip: String): Boolean {
        val until = kickedIps[ip] ?: return false
        if (System.currentTimeMillis() > until) {
            kickedIps.remove(ip)
            return false
        }
        return true
    }

    private fun isAuthorized(
        headers: Map<String, String>,
        query: Map<String, String>,
        clientIp: String,
        userAgent: String
    ): Boolean {
        val st = _state.value
        val cookieSid = extractCookieSid(headers["cookie"])
        if (cookieSid != null) {
            val session = activeSessions[cookieSid]
            if (session != null) {
                touchClient(session.id, clientIp, userAgent, viaWebDav = false)
                return true
            }
        }
        val pinHeader = headers["x-folio-pin"]
        if (pinHeader != null && (!st.pinEnabled || pinHeader == st.pinCode)) {
            kickedIps.remove(clientIp)
            touchClient("pin-$clientIp", clientIp, userAgent, viaWebDav = false)
            return true
        }
        if (!st.pinEnabled) {
            if (isIpBlocked(clientIp)) return false
            touchClient("open-$clientIp", clientIp, userAgent, viaWebDav = false)
            return true
        }
        val tokenQuery = query["token"]
        if (tokenQuery != null && activeSessions.containsKey(tokenQuery)) {
            touchClient(tokenQuery, clientIp, userAgent, viaWebDav = false)
            return true
        }
        return false
    }

    private fun isWebDavAuthorized(
        headers: Map<String, String>,
        clientIp: String,
        userAgent: String
    ): Boolean {
        if (isIpBlocked(clientIp)) return false
        val st = _state.value
        if (!st.pinEnabled) {
            touchClient("dav-$clientIp", clientIp, userAgent, viaWebDav = true)
            return true
        }
        val auth = headers["authorization"] ?: return false
        if (!auth.startsWith("Basic ", ignoreCase = true)) return false
        val decoded = runCatching {
            String(Base64.getDecoder().decode(auth.substring(6).trim()), StandardCharsets.UTF_8)
        }.getOrNull() ?: return false
        val colon = decoded.indexOf(':')
        if (colon < 0) return false
        val pass = decoded.substring(colon + 1)
        if (pass == st.pinCode) {
            touchClient("dav-$clientIp", clientIp, userAgent, viaWebDav = true)
            return true
        }
        return false
    }

    private fun sendWebDavUnauthorized(output: OutputStream) {
        val hdr = buildString {
            append("HTTP/1.1 401 Unauthorized\r\n")
            append("WWW-Authenticate: Basic realm=\"Folio LAN WebDAV\"\r\n")
            append("Content-Length: 0\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(hdr.toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()
    }

    private fun extractCookieSid(cookieHeader: String?): String? {
        if (cookieHeader.isNullOrBlank()) return null
        for (part in cookieHeader.split(';')) {
            val trimmed = part.trim()
            if (trimmed.startsWith("folio_sid=")) {
                return trimmed.removePrefix("folio_sid=").trim()
            }
        }
        return null
    }

    private fun mintSession(ip: String, userAgent: String, viaWebDav: Boolean): String {
        val sid = randomToken(24)
        val now = System.currentTimeMillis()
        val client = LanConnectedClient(
            id = sid,
            ip = ip,
            deviceLabel = parseUserAgentLabel(userAgent, viaWebDav),
            viaWebDav = viaWebDav,
            connectedAtMs = now,
            lastSeenAtMs = now
        )
        activeSessions[sid] = client
        activeClients[sid] = client
        emitConnectedClients()
        return sid
    }

    private var lastClientEmitMs = 0L

    private fun touchClient(id: String, ip: String, userAgent: String, viaWebDav: Boolean) {
        val now = System.currentTimeMillis()
        val existing = activeClients[id]
        val updated = if (existing != null) {
            existing.copy(lastSeenAtMs = now)
        } else {
            LanConnectedClient(
                id = id,
                ip = ip,
                deviceLabel = parseUserAgentLabel(userAgent, viaWebDav),
                viaWebDav = viaWebDav,
                connectedAtMs = now,
                lastSeenAtMs = now
            )
        }
        activeClients[id] = updated
        if (existing == null || now - lastClientEmitMs >= 3_000L) {
            lastClientEmitMs = now
            emitConnectedClients()
        }
    }

    private fun emitConnectedClients() {
        val list = activeClients.values.sortedByDescending { it.lastSeenAtMs }
        _state.update { it.copy(connectedClients = list) }
    }

    private fun handleList(output: OutputStream, query: Map<String, String>) {
        val relPath = query["path"].orEmpty()
        val targetDir = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (targetDir == null) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "路径超出共享目录范围"))
            return
        }
        if (!targetDir.exists() || !targetDir.isDirectory) {
            sendJson(output, 404, "Not Found", mapOf("error" to "目录不存在"))
            return
        }

        val showHidden = query["hidden"] == "1"
        val rawFiles = targetDir.listFiles().orEmpty().filter { f ->
            val name = f.name
            if (name == TrashManager.TRASH_DIR_NAME || name == ".nomedia") return@filter false
            if (!showHidden && name.startsWith(".")) return@filter false
            true
        }

        val sorted = rawFiles.sortedWith(
            compareByDescending<File> { it.isDirectory }
                .thenComparator { a, b -> NaturalSortComparator.compareNatural(a.name, b.name) }
        )

        val currentRel = relativeFromRoot(targetDir)
        val items = sorted.map { f -> fileToJsonMap(f, currentRel) }

        sendJson(
            output,
            200,
            "OK",
            mapOf(
                "path" to currentRel,
                "rootLabel" to _state.value.sharedRootLabel,
                "readOnly" to _state.value.readOnly,
                "items" to items
            )
        )
    }

    private fun handleShortcuts(output: OutputStream) {
        val candidates = listOf(
            Triple("", _state.value.sharedRootLabel, "home"),
            Triple("DCIM", "相册 (DCIM)", "photo"),
            Triple("DCIM/Camera", "相机照片", "camera"),
            Triple("Pictures", "图片", "photo"),
            Triple("Pictures/Screenshots", "屏幕截图", "photo"),
            Triple("Download", "下载", "download"),
            Triple("Download/WeiXin", "微信文件", "chat"),
            Triple("Documents", "文档", "doc"),
            Triple("Movies", "视频", "video"),
            Triple("Music", "音乐", "music")
        )
        val result = ArrayList<Map<String, Any?>>()
        for ((rel, label, icon) in candidates) {
            val f = if (rel.isEmpty()) rootDir else LanNetworkUtils.resolveSafeChild(rootDir, rel)
            if (f != null && f.exists() && f.isDirectory) {
                result.add(mapOf("path" to rel, "label" to label, "icon" to icon))
            }
        }
        sendJson(output, 200, "OK", mapOf("shortcuts" to result))
    }

    private fun handleSearch(output: OutputStream, query: Map<String, String>) {
        val keyword = query["q"]?.trim().orEmpty()
        if (keyword.isEmpty()) {
            sendJson(output, 200, "OK", mapOf("items" to emptyList<Any>(), "truncated" to false))
            return
        }
        val baseRel = query["dir"].orEmpty()
        val baseDir = LanNetworkUtils.resolveSafeChild(rootDir, baseRel)
        if (baseDir == null || !baseDir.exists() || !baseDir.isDirectory) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "搜索目录无效"))
            return
        }
        val limit = query["limit"]?.toIntOrNull()?.coerceIn(1, 300) ?: 150
        val needle = keyword.lowercase()
        val showHidden = query["hidden"] == "1"

        val results = ArrayList<Map<String, Any?>>(minOf(limit, 64))
        val queue = ArrayDeque<File>()
        queue.addLast(baseDir)
        var scanned = 0
        var truncated = false
        val maxScan = 25_000

        while (queue.isNotEmpty() && running.get()) {
            val dir = queue.removeFirst()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                scanned++
                if (scanned > maxScan) {
                    truncated = true
                    break
                }
                val name = child.name
                if (name == TrashManager.TRASH_DIR_NAME || name == ".nomedia") continue
                if (!showHidden && name.startsWith(".")) continue
                val parentRel = relativeFromRoot(dir)
                if (name.lowercase().contains(needle)) {
                    results.add(fileToJsonMap(child, parentRel))
                    if (results.size >= limit) {
                        truncated = true
                        break
                    }
                }
                if (child.isDirectory) {
                    queue.addLast(child)
                }
            }
            if (truncated) break
        }

        sendJson(
            output,
            200,
            "OK",
            mapOf(
                "query" to keyword,
                "items" to results,
                "truncated" to truncated
            )
        )
    }

    private fun handleMediaInfo(output: OutputStream, query: Map<String, String>) {
        val relPath = query["path"].orEmpty()
        val file = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (file == null) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "禁止访问越界路径"))
            return
        }
        if (!file.exists() || !file.isFile) {
            sendJson(output, 404, "Not Found", mapOf("error" to "文件不存在"))
            return
        }
        val extra = runCatching { mediaInfoProvider?.invoke(file) }.getOrNull().orEmpty()
        val merged = LinkedHashMap<String, Any?>().apply {
            put("name", file.name)
            put("path", relativeFromRoot(file))
            put("size", file.length().coerceAtLeast(0L))
            put("mtime", file.lastModified())
            put("mime", LanNetworkUtils.mimeTypeFor(file.name))
            putAll(extra)
        }
        sendJson(output, 200, "OK", merged)
    }

    private fun handleThumbnail(
        output: OutputStream,
        query: Map<String, String>,
        headOnly: Boolean
    ) {
        val provider = thumbnailProvider
        if (provider == null) {
            sendEmpty(output, 404, "Not Found")
            return
        }
        val relPath = query["path"].orEmpty()
        val file = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (file == null) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "禁止访问越界路径"))
            return
        }
        if (!file.exists() || !file.isFile) {
            sendEmpty(output, 404, "Not Found")
            return
        }
        val maxDim = query["size"]?.toIntOrNull()?.coerceIn(64, 480) ?: 240
        val bytes = runCatching { provider(file, maxDim) }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            sendEmpty(output, 404, "Not Found")
            return
        }
        val sb = StringBuilder(256)
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: image/jpeg\r\n")
        sb.append("Content-Length: ").append(bytes.size).append("\r\n")
        sb.append("Cache-Control: private, max-age=600\r\n")
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        if (!headOnly) {
            output.write(bytes)
        }
        output.flush()
    }

    private fun handleCheckConflicts(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>
    ) {
        val body = readSmallBody(input, headers, maxBytes = 256 * 1024)
        val json = runCatching { SimpleJson.parseObject(body) }.getOrNull()
        val dirRel = json?.str("dir").orEmpty()
        val relPaths = json?.strList("relPaths").orEmpty()
        val existing = ArrayList<String>()
        for (rawRel in relPaths) {
            val clean = LanNetworkUtils.sanitizeRelativePath(rawRel) ?: continue
            val combined = if (dirRel.isBlank()) clean else "${dirRel.trim('/')}/$clean"
            val target = LanNetworkUtils.resolveSafeChild(rootDir, combined)
            if (target != null && target.exists()) {
                existing.add(rawRel)
            }
        }
        sendJson(output, 200, "OK", mapOf("existing" to existing))
    }

    private fun handleDownload(
        output: OutputStream,
        query: Map<String, String>,
        headers: Map<String, String>,
        clientIp: String,
        headOnly: Boolean
    ) {
        val relPath = query["path"].orEmpty()
        val file = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (file == null) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "禁止访问越界路径"))
            return
        }
        if (!file.exists() || !file.isFile) {
            sendJson(output, 404, "Not Found", mapOf("error" to "文件不存在"))
            return
        }

        val inline = query["inline"] == "1"
        val fileLen = file.length().coerceAtLeast(0L)
        val mime = LanNetworkUtils.mimeTypeFor(file.name)
        val disposition = LanNetworkUtils.buildContentDisposition(file.name, inline)

        val rangeHeader = headers["range"]
        var start = 0L
        var end = (fileLen - 1L).coerceAtLeast(0L)
        var partial = false

        if (rangeHeader != null && rangeHeader.startsWith("bytes=", ignoreCase = true) && fileLen > 0L) {
            val spec = rangeHeader.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val startStr = spec.substring(0, dash).trim()
                val endStr = spec.substring(dash + 1).trim()
                if (startStr.isEmpty() && endStr.isNotEmpty()) {
                    val suffix = endStr.toLongOrNull() ?: 0L
                    start = (fileLen - suffix).coerceAtLeast(0L)
                    end = fileLen - 1L
                    partial = true
                } else {
                    val parsedStart = startStr.toLongOrNull()
                    if (parsedStart != null) {
                        start = parsedStart
                        end = endStr.toLongOrNull()?.coerceAtMost(fileLen - 1L) ?: (fileLen - 1L)
                        partial = true
                    }
                }
            }
            if (partial && (start < 0L || start >= fileLen || start > end)) {
                val hdr = buildString {
                    append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                    append("Content-Range: bytes */$fileLen\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(hdr.toByteArray(StandardCharsets.ISO_8859_1))
                output.flush()
                return
            }
        }

        val contentLength = if (fileLen == 0L) 0L else (end - start + 1L)
        val headerText = buildString {
            append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Content-Disposition: $disposition\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (partial) {
                append("Content-Range: bytes $start-$end/$fileLen\r\n")
            }
            append("Content-Length: $contentLength\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headerText.toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()
        if (headOnly || contentLength == 0L) return

        beginTransfer()
        var streamed = 0L
        try {
            val buf = ByteArray(256 * 1024)
            RandomAccessFile(file, "r").use { raf ->
                if (start > 0L) raf.seek(start)
                var remaining = contentLength
                while (remaining > 0L && running.get()) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    remaining -= n
                    streamed += n
                    addSentBytes(n.toLong())
                }
            }
            output.flush()
            if (!inline && (!partial || start == 0L)) {
                addLog(LanTransferDirection.DOWNLOAD, "下载 ${file.name}", formatSizeSimple(streamed), clientIp)
            }
        } finally {
            endTransfer()
        }
    }

    private fun handleDownloadZip(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        clientIp: String
    ) {
        val body = readSmallBody(input, headers, maxBytes = 256 * 1024)
        val paths = ArrayList<File>()
        val requested = runCatching { SimpleJson.parseObject(body)?.strList("paths").orEmpty() }.getOrDefault(emptyList())
        for (rel in requested) {
            val resolved = LanNetworkUtils.resolveSafeChild(rootDir, rel)
            if (resolved != null && resolved.exists()) {
                paths.add(resolved)
            }
        }
        if (paths.isEmpty()) {
            sendJson(output, 400, "Bad Request", mapOf("error" to "未选择有效文件"))
            return
        }

        val archiveName = if (paths.size == 1) "${paths.first().name}.zip" else "Folio_打包_${paths.size}项.zip"
        val disposition = LanNetworkUtils.buildContentDisposition(archiveName, inline = false)
        val headerText = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/zip\r\n")
            append("Content-Disposition: $disposition\r\n")
            append("Transfer-Encoding: chunked\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headerText.toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()

        beginTransfer()
        val buf = ByteArray(128 * 1024)
        var packedFiles = 0
        try {
            val chunkedOut = ChunkedTransferOutputStream(output) { delta -> addSentBytes(delta) }
            ZipOutputStream(BufferedOutputStream(chunkedOut, 128 * 1024), StandardCharsets.UTF_8).use { zos ->
                zos.setLevel(Deflater.BEST_SPEED)

                fun packRec(file: File, entryName: String) {
                    if (!running.get()) return
                    if (file.name == TrashManager.TRASH_DIR_NAME) return
                    if (file.isDirectory) {
                        val dirEntry = entryName.trimEnd('/') + "/"
                        val children = file.listFiles().orEmpty()
                        if (children.isEmpty()) {
                            zos.putNextEntry(ZipEntry(dirEntry).apply { time = file.lastModified() })
                            zos.closeEntry()
                        } else {
                            for (c in children) {
                                packRec(c, "$dirEntry${c.name}")
                            }
                        }
                    } else if (file.isFile) {
                        zos.putNextEntry(ZipEntry(entryName).apply { time = file.lastModified() })
                        FileInputStream(file).use { fis ->
                            while (running.get()) {
                                val n = fis.read(buf)
                                if (n <= 0) break
                                zos.write(buf, 0, n)
                            }
                        }
                        zos.closeEntry()
                        packedFiles++
                    }
                }

                for (p in paths) {
                    packRec(p, p.name)
                }
            }
            chunkedOut.finish()
            output.flush()
            addLog(LanTransferDirection.DOWNLOAD, "打包下载 $archiveName", "$packedFiles 个文件", clientIp)
        } finally {
            endTransfer()
        }
    }

    /**
     * Streaming raw-body upload endpoint:
     * `POST /api/upload?dir=<subDir>&relPath=<fileOrNestedPath>&conflict=rename|overwrite|skip`
     */
    private fun handleUpload(
        input: InputStream,
        output: OutputStream,
        query: Map<String, String>,
        headers: Map<String, String>,
        clientIp: String
    ) {
        if (_state.value.readOnly) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "当前为只读模式，请在手机端开启上传权限"))
            return
        }

        val dirRel = query["dir"].orEmpty()
        val rawRelPath = query["relPath"] ?: query["name"] ?: ""
        val cleanRelPath = LanNetworkUtils.sanitizeRelativePath(rawRelPath)
        if (cleanRelPath.isNullOrBlank()) {
            sendJson(output, 400, "Bad Request", mapOf("error" to "上传文件名无效"))
            return
        }

        val destBaseDir = LanNetworkUtils.resolveSafeChild(rootDir, dirRel)
        if (destBaseDir == null || !destBaseDir.exists() || !destBaseDir.isDirectory) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "目标目录无效或越界"))
            return
        }

        val combinedRel = if (dirRel.isBlank()) cleanRelPath else "${dirRel.trim('/')}/$cleanRelPath"
        val resolvedTarget = LanNetworkUtils.resolveSafeChild(rootDir, combinedRel)
        if (resolvedTarget == null) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "上传路径超出共享范围"))
            return
        }

        val conflict = when {
            query["conflict"] != null -> query["conflict"]!!.lowercase()
            query["overwrite"] == "1" -> "overwrite"
            else -> "rename"
        }

        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
        val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
        if (contentLength < 0L && !isChunked) {
            sendJson(output, 411, "Length Required", mapOf("error" to "缺少 Content-Length"))
            return
        }

        if (conflict == "skip" && resolvedTarget.exists()) {
            // Drain incoming body gracefully if small so client gets clean JSON response
            if (!isChunked && contentLength in 1..(1024 * 1024)) {
                val skipBuf = ByteArray(16 * 1024)
                var rem = contentLength
                while (rem > 0) {
                    val n = input.read(skipBuf, 0, minOf(skipBuf.size.toLong(), rem).toInt())
                    if (n <= 0) break
                    rem -= n
                }
            }
            sendJson(
                output,
                200,
                "OK",
                mapOf(
                    "ok" to true,
                    "skipped" to true,
                    "name" to resolvedTarget.name,
                    "path" to relativeFromRoot(resolvedTarget)
                )
            )
            return
        }

        val targetParent = resolvedTarget.parentFile ?: destBaseDir
        targetParent.mkdirs()

        val overwrite = conflict == "overwrite"
        val finalName = if (!overwrite && resolvedTarget.exists()) {
            val existing = targetParent.list()?.toSet().orEmpty()
            PathRouter.generateNonConflictingName(existing, resolvedTarget.name, isDirectory = false)
        } else {
            resolvedTarget.name
        }
        val finalFile = File(targetParent, finalName)
        val tempFile = File(targetParent, ".folio_up_${UUID.randomUUID().toString().take(8)}_$finalName.part")

        beginTransfer()
        var written = 0L
        var completed = false
        try {
            val buf = ByteArray(256 * 1024)
            BufferedOutputStream(FileOutputStream(tempFile), 256 * 1024).use { fos ->
                if (isChunked) {
                    written = copyChunkedInput(input, fos, buf) { delta -> addReceivedBytes(delta) }
                } else {
                    var remaining = contentLength
                    while (remaining > 0L && running.get()) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                        remaining -= n
                        written += n
                        addReceivedBytes(n.toLong())
                    }
                    if (remaining != 0L) {
                        throw IOException("客户端中断了上传连接")
                    }
                }
                fos.flush()
            }

            if (finalFile.exists() && overwrite) {
                finalFile.delete()
            }
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            completed = true
            onFilesChanged(targetParent.absolutePath)
            addLog(LanTransferDirection.UPLOAD, "上传 ${finalFile.name}", formatSizeSimple(written), clientIp)
            sendJson(
                output,
                200,
                "OK",
                mapOf(
                    "ok" to true,
                    "skipped" to false,
                    "name" to finalFile.name,
                    "path" to relativeFromRoot(finalFile),
                    "size" to written
                )
            )
        } catch (e: Exception) {
            sendJson(output, 500, "Internal Server Error", mapOf("error" to (e.message ?: "上传失败")))
        } finally {
            if (!completed) {
                runCatching { tempFile.delete() }
            }
            endTransfer()
        }
    }

    private fun handleMkdir(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        clientIp: String
    ) {
        if (_state.value.readOnly) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "当前为只读模式"))
            return
        }
        val body = readSmallBody(input, headers, maxBytes = 16 * 1024)
        val json = runCatching { SimpleJson.parseObject(body) }.getOrNull()
        val dirRel = json?.str("dir").orEmpty()
        val rawName = json?.str("name").orEmpty()
        val safeName = LanNetworkUtils.sanitizeFileNameSegment(rawName)
        if (safeName.isBlank() || safeName == "." || safeName == "..") {
            sendJson(output, 400, "Bad Request", mapOf("error" to "文件夹名称无效"))
            return
        }
        val parent = LanNetworkUtils.resolveSafeChild(rootDir, dirRel)
        if (parent == null || !parent.isDirectory) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "目标目录越界"))
            return
        }
        val newDir = File(parent, safeName)
        if (newDir.exists()) {
            sendJson(output, 409, "Conflict", mapOf("error" to "同名文件或文件夹已存在"))
            return
        }
        if (newDir.mkdirs()) {
            onFilesChanged(parent.absolutePath)
            addLog(LanTransferDirection.ACTION, "新建文件夹 $safeName", relativeFromRoot(parent).ifBlank { "/" }, clientIp)
            sendJson(output, 200, "OK", mapOf("ok" to true))
        } else {
            sendJson(output, 500, "Internal Server Error", mapOf("error" to "创建文件夹失败"))
        }
    }

    private fun handleRename(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        clientIp: String
    ) {
        if (_state.value.readOnly) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "当前为只读模式"))
            return
        }
        val body = readSmallBody(input, headers, maxBytes = 16 * 1024)
        val json = runCatching { SimpleJson.parseObject(body) }.getOrNull()
        val relPath = json?.str("path").orEmpty()
        val newName = LanNetworkUtils.sanitizeFileNameSegment(json?.str("newName").orEmpty())
        if (newName.isBlank() || newName == "." || newName == "..") {
            sendJson(output, 400, "Bad Request", mapOf("error" to "新名称无效"))
            return
        }
        val target = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (target == null || target == rootDir || !target.exists()) {
            sendJson(output, 404, "Not Found", mapOf("error" to "找不到目标项"))
            return
        }
        val parent = target.parentFile ?: return
        val dest = File(parent, newName)
        if (dest.exists()) {
            sendJson(output, 409, "Conflict", mapOf("error" to "目标名称已存在"))
            return
        }
        if (target.renameTo(dest)) {
            onFilesChanged(parent.absolutePath)
            addLog(LanTransferDirection.ACTION, "重命名", "${target.name} → $newName", clientIp)
            sendJson(output, 200, "OK", mapOf("ok" to true))
        } else {
            sendJson(output, 500, "Internal Server Error", mapOf("error" to "重命名失败"))
        }
    }

    private fun handleMoveOrCopyApi(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        clientIp: String,
        isMove: Boolean
    ) {
        if (_state.value.readOnly) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "当前为只读模式"))
            return
        }
        val body = readSmallBody(input, headers, maxBytes = 128 * 1024)
        val json = runCatching { SimpleJson.parseObject(body) }.getOrNull()
        val relPaths = json?.strList("paths").orEmpty()
        val destDirRel = json?.str("destDir").orEmpty()
        if (relPaths.isEmpty()) {
            sendJson(output, 400, "Bad Request", mapOf("error" to "未选择要操作的项目"))
            return
        }
        val destDir = LanNetworkUtils.resolveSafeChild(rootDir, destDirRel)
        if (destDir == null || !destDir.exists() || !destDir.isDirectory) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "目标文件夹无效或越界"))
            return
        }

        val destCanonical = destDir.canonicalPath
        var succeeded = 0
        var failed = 0
        val changedParents = HashSet<String>()
        changedParents.add(destDir.absolutePath)

        for (rel in relPaths) {
            val src = LanNetworkUtils.resolveSafeChild(rootDir, rel)
            if (src == null || src == rootDir || !src.exists()) {
                failed++
                continue
            }
            val srcCanonical = src.canonicalPath
            if (src.isDirectory && (destCanonical == srcCanonical || destCanonical.startsWith(srcCanonical + File.separator))) {
                failed++
                continue
            }
            if (isMove && src.parentFile?.canonicalPath == destCanonical) {
                // Already in destination directory
                continue
            }
            val existingNames = destDir.list()?.toSet().orEmpty()
            val finalName = if (src.name in existingNames) {
                PathRouter.generateNonConflictingName(existingNames, src.name, src.isDirectory)
            } else {
                src.name
            }
            val dst = File(destDir, finalName)
            val ok = if (isMove) {
                src.renameTo(dst) || (copyRecursiveLocal(src, dst) && (if (src.isDirectory) src.deleteRecursively() else src.delete()))
            } else {
                copyRecursiveLocal(src, dst)
            }
            if (ok) {
                succeeded++
                src.parent?.let { changedParents.add(it) }
            } else {
                failed++
            }
        }

        changedParents.forEach { onFilesChanged(it) }
        val verb = if (isMove) "移动" else "复制"
        if (succeeded > 0) {
            addLog(LanTransferDirection.ACTION, "网页端$verb $succeeded 项", "→ /${destDirRel.ifBlank { "" }}", clientIp)
        }
        sendJson(
            output,
            200,
            "OK",
            mapOf("ok" to (failed == 0 || succeeded > 0), "succeeded" to succeeded, "failed" to failed)
        )
    }

    private fun handleSaveText(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        clientIp: String
    ) {
        if (_state.value.readOnly) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "当前为只读模式，无法保存文本"))
            return
        }
        val body = readSmallBody(input, headers, maxBytes = 4 * 1024 * 1024)
        val json = runCatching { SimpleJson.parseObject(body) }.getOrNull()
        val relPath = json?.str("path").orEmpty()
        val content = json?.str("content") ?: run {
            sendJson(output, 400, "Bad Request", mapOf("error" to "缺少文本内容"))
            return
        }
        val target = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (target == null || target == rootDir || target.isDirectory) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "目标文件路径无效"))
            return
        }
        val parent = target.parentFile ?: run {
            sendJson(output, 400, "Bad Request", mapOf("error" to "父目录无效"))
            return
        }
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        val tmp = File(parent, ".folio_txt_${UUID.randomUUID().toString().take(8)}.tmp")
        try {
            tmp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
            onFilesChanged(parent.absolutePath)
            addLog(LanTransferDirection.UPLOAD, "在线编辑保存 ${target.name}", formatSizeSimple(bytes.size.toLong()), clientIp)
            sendJson(output, 200, "OK", mapOf("ok" to true, "size" to bytes.size, "mtime" to target.lastModified()))
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            sendJson(output, 500, "Internal Server Error", mapOf("error" to (e.message ?: "保存失败")))
        }
    }

    private fun handleTrash(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        clientIp: String
    ) {
        if (_state.value.readOnly) {
            sendJson(output, 403, "Forbidden", mapOf("error" to "当前为只读模式"))
            return
        }
        val body = readSmallBody(input, headers, maxBytes = 64 * 1024)
        val relPaths = runCatching { SimpleJson.parseObject(body)?.strList("paths").orEmpty() }.getOrDefault(emptyList())
        if (relPaths.isEmpty()) {
            sendJson(output, 400, "Bad Request", mapOf("error" to "未指定文件"))
            return
        }
        val nodes = ArrayList<FileNode>()
        for (rel in relPaths) {
            val f = LanNetworkUtils.resolveSafeChild(rootDir, rel) ?: continue
            if (f == rootDir || !f.exists()) continue
            nodes.add(
                FileNode(
                    path = f.absolutePath,
                    name = f.name,
                    parentPath = f.parent.orEmpty(),
                    isDirectory = f.isDirectory,
                    size = if (f.isDirectory) -1L else f.length(),
                    lastModified = f.lastModified(),
                    extension = PathRouter.extensionOf(f.name, f.isDirectory),
                    isHidden = f.name.startsWith("."),
                    backend = StorageBackend.LOCAL_POSIX
                )
            )
        }
        val roots = allowedTrashRootsProvider().ifEmpty { listOf(rootDir.absolutePath) }
        val res = runBlocking { TrashManager.moveToTrash(nodes, roots) }
        if (res.trashedCount > 0) {
            nodes.map { it.parentPath }.distinct().forEach { onFilesChanged(it) }
            addLog(LanTransferDirection.ACTION, "移入手机回收站", "${res.trashedCount} 项（可在手机端恢复）", clientIp)
            sendJson(output, 200, "OK", mapOf("ok" to true, "trashed" to res.trashedCount))
        } else {
            sendJson(output, 400, "Bad Request", mapOf("error" to (res.errorMessage ?: "移入回收站失败")))
        }
    }

    private fun fileToJsonMap(f: File, parentRel: String): Map<String, Any?> {
        val isDir = f.isDirectory
        val itemRel = if (parentRel.isEmpty()) f.name else "$parentRel/${f.name}"
        return mapOf(
            "name" to f.name,
            "path" to itemRel,
            "parent" to parentRel,
            "isDir" to isDir,
            "size" to if (isDir) -1L else f.length().coerceAtLeast(0L),
            "mtime" to f.lastModified(),
            "ext" to PathRouter.extensionOf(f.name, isDir),
            "mime" to if (isDir) "inode/directory" else LanNetworkUtils.mimeTypeFor(f.name)
        )
    }

    private fun copyRecursiveLocal(src: File, dst: File): Boolean {
        return runCatching {
            if (src.isDirectory) {
                dst.mkdirs()
                for (child in src.listFiles().orEmpty()) {
                    if (!copyRecursiveLocal(child, File(dst, child.name))) return false
                }
            } else {
                FileInputStream(src).use { fis ->
                    FileOutputStream(dst).use { fos ->
                        fis.copyTo(fos, 128 * 1024)
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun relativeFromRoot(file: File): String {
        val rootPath = rootDir.canonicalPath
        val filePath = file.canonicalPath
        if (filePath == rootPath) return ""
        return filePath.removePrefix(rootPath).trimStart(File.separatorChar).replace(File.separatorChar, '/')
    }

    private fun readAsciiLine(input: InputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString(StandardCharsets.ISO_8859_1.name())
            }
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.ISO_8859_1)
            }
            out.write(b)
            if (out.size() > 16 * 1024) throw IOException("Header line too long")
        }
    }

    private fun readSmallBody(input: InputStream, headers: Map<String, String>, maxBytes: Int): String {
        val len = headers["content-length"]?.toIntOrNull()?.coerceIn(0, maxBytes) ?: 0
        if (len == 0) return ""
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = input.read(buf, off, len - off)
            if (n <= 0) break
            off += n
        }
        return String(buf, 0, off, StandardCharsets.UTF_8)
    }

    private fun copyChunkedInput(
        input: InputStream,
        out: OutputStream,
        buf: ByteArray,
        onBytes: (Long) -> Unit
    ): Long {
        var total = 0L
        while (running.get()) {
            val sizeLine = readAsciiLine(input)?.substringBefore(';')?.trim() ?: break
            val chunkSize = sizeLine.toLongOrNull(16) ?: throw IOException("无效 chunk 大小")
            if (chunkSize == 0L) {
                readAsciiLine(input) // trailing CRLF
                break
            }
            var rem = chunkSize
            while (rem > 0L) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                if (n <= 0) throw IOException("Chunk 数据不完整")
                out.write(buf, 0, n)
                rem -= n
                total += n
                onBytes(n.toLong())
            }
            readAsciiLine(input) // CRLF after chunk
        }
        return total
    }

    private fun sendJson(
        output: OutputStream,
        code: Int,
        reason: String,
        body: Map<String, Any?>,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        sendBytes(
            output = output,
            code = code,
            reason = reason,
            contentType = "application/json; charset=utf-8",
            data = SimpleJson.encode(body).toByteArray(StandardCharsets.UTF_8),
            extraHeaders = extraHeaders
        )
    }

    private fun sendBytes(
        output: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        data: ByteArray,
        extraHeaders: Map<String, String> = emptyMap(),
        headOnly: Boolean = false
    ) {
        val sb = StringBuilder(256)
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(data.size).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        for ((k, v) in extraHeaders) {
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        if (!headOnly && data.isNotEmpty()) {
            output.write(data)
        }
        output.flush()
    }

    private fun sendEmpty(output: OutputStream, code: Int, reason: String) {
        val hdr = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(hdr.toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()
    }

    private fun beginTransfer() {
        lastActivityMs.set(System.currentTimeMillis())
        val count = activeTransfers.incrementAndGet()
        _state.update { it.copy(activeTransfers = count) }
    }

    private fun endTransfer() {
        lastActivityMs.set(System.currentTimeMillis())
        val count = activeTransfers.decrementAndGet().coerceAtLeast(0)
        _state.update {
            it.copy(
                activeTransfers = count,
                bytesSent = bytesSent.get(),
                bytesReceived = bytesReceived.get()
            )
        }
    }

    private var lastMetricsEmitMs = 0L

    private fun addSentBytes(delta: Long) {
        lastActivityMs.set(System.currentTimeMillis())
        val total = bytesSent.addAndGet(delta)
        val now = System.currentTimeMillis()
        if (now - lastMetricsEmitMs >= 250L) {
            lastMetricsEmitMs = now
            _state.update { it.copy(bytesSent = total) }
        }
    }

    private fun addReceivedBytes(delta: Long) {
        lastActivityMs.set(System.currentTimeMillis())
        val total = bytesReceived.addAndGet(delta)
        val now = System.currentTimeMillis()
        if (now - lastMetricsEmitMs >= 250L) {
            lastMetricsEmitMs = now
            _state.update { it.copy(bytesReceived = total) }
        }
    }

    private fun addLog(direction: LanTransferDirection, title: String, detail: String, clientIp: String) {
        val entry = LanTransferLogEntry(
            direction = direction,
            title = title,
            detail = detail,
            clientIp = clientIp
        )
        _state.update { cur ->
            cur.copy(recentLogs = (listOf(entry) + cur.recentLogs).take(30))
        }
    }

    private fun formatSizeSimple(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
            bytes < 1024L * 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
            else -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    private fun generatePin(): String {
        val rnd = SecureRandom()
        return (1000 + rnd.nextInt(9000)).toString()
    }

    private fun randomToken(len: Int): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val rnd = SecureRandom()
        return buildString(len) {
            repeat(len) { append(chars[rnd.nextInt(chars.length)]) }
        }
    }

    companion object {
        fun computeWebSocketAcceptKey(secWebSocketKey: String): String {
            val magic = secWebSocketKey.trim() + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
            val sha1 = MessageDigest.getInstance("SHA-1").digest(magic.toByteArray(StandardCharsets.ISO_8859_1))
            return Base64.getEncoder().encodeToString(sha1)
        }

        fun parseUserAgentLabel(ua: String, viaWebDav: Boolean): String {
            val u = ua.lowercase()
            if (viaWebDav) {
                return when {
                    u.contains("webdavfs") || u.contains("darwin") -> "macOS 访达 (WebDAV)"
                    u.contains("microsoft-webdav") -> "Windows 资源管理器 (WebDAV)"
                    else -> "WebDAV 客户端"
                }
            }
            if (u.contains("folioandroidclient")) {
                return "Android · Folio"
            }
            val os = when {
                u.contains("macintosh") || u.contains("mac os x") -> "macOS"
                u.contains("windows") -> "Windows"
                u.contains("iphone") -> "iPhone"
                u.contains("ipad") -> "iPad"
                u.contains("android") -> "Android"
                u.contains("linux") -> "Linux"
                else -> "局域网设备"
            }
            val browser = when {
                u.contains("edg/") -> "Edge"
                u.contains("chrome/") || u.contains("crios") -> "Chrome"
                u.contains("firefox/") -> "Firefox"
                u.contains("safari/") -> "Safari"
                else -> ""
            }
            return if (browser.isNotEmpty()) "$os · $browser" else os
        }
    }
}

private class ChunkedTransferOutputStream(
    private val target: OutputStream,
    private val onBytesWritten: (Long) -> Unit
) : OutputStream() {

    private var finished = false

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0 || finished) return
        val hex = Integer.toHexString(len) + "\r\n"
        target.write(hex.toByteArray(StandardCharsets.ISO_8859_1))
        target.write(b, off, len)
        target.write("\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        onBytesWritten(len.toLong())
    }

    fun finish() {
        if (!finished) {
            finished = true
            target.write("0\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
            target.flush()
        }
    }

    override fun flush() {
        target.flush()
    }

    override fun close() {
        finish()
    }
}
