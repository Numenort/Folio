package com.folio.files.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.folio.files.model.FileCategory
import com.folio.files.ui.theme.FolioThemeTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.folio.files.model.FileNode
import com.folio.files.ui.viewmodel.PreviewModalState
import com.folio.files.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class MediaTrackMeta(
    val displayAspectRatio: Float? = null,
    val resolutionText: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null
)

private val PLAYBACK_SPEEDS = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.5f, 0.75f)

/**
 * Zero-dependency built-in hardware-decoded Video & Audio Quick Look player powered by
 * Android's MediaPlayer + TextureView.
 *
 * Plays MP4 / MKV / MOV / WebM / M4V / 3GP / MP3 / FLAC / WAV / M4A / AAC / OGG immediately
 * upon tap without popping up an external app chooser, while keeping an "Open Externally"
 * escape hatch in the top bar for exotic codecs.
 */
@Composable
fun MediaQuickLookPlayer(
    state: PreviewModalState.Media,
    onClose: () -> Unit,
    onOpenExternally: (FileNode) -> Unit,
    onShareNode: (FileNode) -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val sourceKey = remember(state.resolvedFile, state.externalUri) {
        state.resolvedFile?.absolutePath ?: state.externalUri?.toString()
    }

    var trackMeta by remember(sourceKey) { mutableStateOf(MediaTrackMeta()) }
    var mediaPlayer by remember(sourceKey) { mutableStateOf<MediaPlayer?>(null) }
    var activeSurface by remember(sourceKey) { mutableStateOf<Surface?>(null) }
    var pendingTexture by remember(sourceKey) { mutableStateOf<SurfaceTexture?>(null) }
    var textureViewRef by remember(sourceKey) { mutableStateOf<TextureView?>(null) }

    var isPrepared by remember(sourceKey) { mutableStateOf(false) }
    var isPlaying by remember(sourceKey) { mutableStateOf(false) }
    var isMuted by remember(sourceKey) { mutableStateOf(false) }
    var isLooping by remember(sourceKey) { mutableStateOf(false) }
    var speedIndex by remember(sourceKey) { mutableIntStateOf(0) }
    var durationMs by remember(sourceKey) { mutableLongStateOf(0L) }
    var positionMs by remember(sourceKey) { mutableLongStateOf(0L) }
    var isScrubbing by remember(sourceKey) { mutableStateOf(false) }
    var scrubFraction by remember(sourceKey) { mutableFloatStateOf(0f) }
    var playerError by remember(sourceKey) { mutableStateOf<String?>(null) }
    var aspectRatio by remember(sourceKey) { mutableFloatStateOf(16f / 9f) }

    var controlsVisible by remember { mutableStateOf(true) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var seekBadgeText by remember { mutableStateOf<String?>(null) }
    var isLandscape by remember { mutableStateOf(false) }

    // Probe true video orientation & audio tags off main thread
    LaunchedEffect(sourceKey) {
        if (sourceKey == null) return@LaunchedEffect
        val meta = withContext(Dispatchers.IO) {
            extractMediaMeta(context, state.resolvedFile, state.externalUri, state.isVideo)
        }
        trackMeta = meta
        meta.displayAspectRatio?.let { ratio ->
            if (ratio in 0.25f..4.0f) aspectRatio = ratio
        }
    }

    // Initialize & prepare MediaPlayer cleanly once source (and SurfaceTexture for video) is ready
    LaunchedEffect(sourceKey, pendingTexture, state.isVideo) {
        if (sourceKey == null) return@LaunchedEffect
        if (state.isVideo && pendingTexture == null) return@LaunchedEffect
        if (mediaPlayer != null) return@LaunchedEffect

        val mp = MediaPlayer()
        mediaPlayer = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(if (state.isVideo) AudioAttributes.CONTENT_TYPE_MOVIE else AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            if (state.resolvedFile != null) {
                mp.setDataSource(state.resolvedFile.absolutePath)
            } else if (state.externalUri != null) {
                mp.setDataSource(context, state.externalUri)
            } else {
                playerError = "无法读取媒体源"
                return@LaunchedEffect
            }
            if (state.isVideo) {
                pendingTexture?.let { st ->
                    val s = Surface(st)
                    activeSurface?.release()
                    activeSurface = s
                    mp.setSurface(s)
                }
            }
            mp.setOnVideoSizeChangedListener { _, width, height ->
                if (trackMeta.displayAspectRatio == null && width > 0 && height > 0) {
                    aspectRatio = (width.toFloat() / height.toFloat()).coerceIn(0.25f, 4.0f)
                }
            }
            mp.setOnPreparedListener { readyMp ->
                isPrepared = true
                durationMs = readyMp.duration.coerceAtLeast(0).toLong()
                readyMp.isLooping = isLooping
                val vol = if (isMuted) 0f else 1f
                readyMp.setVolume(vol, vol)
                readyMp.start()
                isPlaying = true
                textureViewRef?.keepScreenOn = true
                hudInteractionTick++
            }
            mp.setOnCompletionListener { doneMp ->
                if (!doneMp.isLooping) {
                    isPlaying = false
                    positionMs = durationMs
                    controlsVisible = true
                    textureViewRef?.keepScreenOn = false
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                isPlaying = false
                isPrepared = false
                textureViewRef?.keepScreenOn = false
                playerError = "内置播放器暂不支持此编码格式（错误 $what/$extra），可点击下方用外部播放器打开"
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            playerError = e.message ?: "无法初始化媒体播放器"
            runCatching { mp.release() }
            mediaPlayer = null
        }
    }

    // Release MediaPlayer & restore portrait orientation when closing preview
    DisposableEffect(sourceKey) {
        onDispose {
            textureViewRef?.keepScreenOn = false
            runCatching { mediaPlayer?.stop() }
            runCatching { mediaPlayer?.release() }
            mediaPlayer = null
            runCatching { activeSurface?.release() }
            activeSurface = null
            if (isLandscape) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }

    // Smooth 200ms progress polling while playing
    LaunchedEffect(isPlaying, isPrepared, isScrubbing) {
        while (isPlaying && isPrepared) {
            if (!isScrubbing) {
                val cur = runCatching { mediaPlayer?.currentPosition?.toLong() }.getOrNull()
                if (cur != null && cur >= 0L) positionMs = cur
            }
            delay(200L)
        }
    }

    // Auto-hide video HUD after 3.5s while playing
    LaunchedEffect(state.isVideo, controlsVisible, isPlaying, isScrubbing, hudInteractionTick) {
        if (state.isVideo && controlsVisible && isPlaying && !isScrubbing) {
            delay(3500L)
            controlsVisible = false
        }
    }

    // Auto-clear transient ±10s seek badge
    LaunchedEffect(seekBadgeText) {
        if (seekBadgeText != null) {
            delay(750L)
            seekBadgeText = null
        }
    }

    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        if (isPlaying) {
            runCatching { mp.pause() }
            isPlaying = false
            textureViewRef?.keepScreenOn = false
        } else {
            if (durationMs > 0L && positionMs >= durationMs - 200L) {
                runCatching { mp.seekTo(0) }
                positionMs = 0L
            }
            runCatching { mp.start() }
            isPlaying = true
            textureViewRef?.keepScreenOn = true
        }
        hudInteractionTick++
    }

    fun seekBy(deltaMs: Long) {
        val mp = mediaPlayer ?: return
        if (!isPrepared || durationMs <= 0L) return
        val target = (positionMs + deltaMs).coerceIn(0L, durationMs)
        runCatching { mp.seekTo(target.toInt()) }
        positionMs = target
        seekBadgeText = if (deltaMs > 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s"
        hudInteractionTick++
    }

    fun cycleSpeed() {
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        val nextIdx = (speedIndex + 1) % PLAYBACK_SPEEDS.size
        val nextSpeed = PLAYBACK_SPEEDS[nextIdx]
        val wasPlaying = isPlaying
        runCatching {
            mp.playbackParams = mp.playbackParams.setSpeed(nextSpeed)
            if (!wasPlaying && mp.isPlaying) mp.pause()
            speedIndex = nextIdx
        }
        hudInteractionTick++
    }

    fun toggleMute() {
        val mp = mediaPlayer ?: return
        isMuted = !isMuted
        val v = if (isMuted) 0f else 1f
        runCatching { mp.setVolume(v, v) }
        hudInteractionTick++
    }

    fun toggleLoop() {
        val mp = mediaPlayer ?: return
        isLooping = !isLooping
        runCatching { mp.isLooping = isLooping }
        hudInteractionTick++
    }

    fun toggleOrientation() {
        val act = activity ?: return
        isLandscape = !isLandscape
        act.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        hudInteractionTick++
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(state.isVideo, isPrepared) {
                detectTapGestures(
                    onTap = {
                        if (state.isVideo) {
                            controlsVisible = !controlsVisible
                            hudInteractionTick++
                        }
                    },
                    onDoubleTap = { offset ->
                        if (isPrepared && durationMs > 0L) {
                            if (offset.x < size.width * 0.35f) seekBy(-10_000L)
                            else if (offset.x > size.width * 0.65f) seekBy(10_000L)
                            else togglePlayPause()
                        }
                    }
                )
            }
    ) {
        // Center Media Stage
        when {
            state.isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(12.dp))
                        Text("正在加载媒体...", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            state.error != null || playerError != null -> {
                Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = state.error ?: playerError ?: "播放失败",
                            color = Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        if (state.node != null) {
                            Button(
                                onClick = { onOpenExternally(state.node) },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("用外部播放器打开")
                            }
                        }
                    }
                }
            }
            state.isVideo -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                isOpaque = false
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                                        pendingTexture = surface
                                        mediaPlayer?.let { mp ->
                                            val s = Surface(surface)
                                            activeSurface?.release()
                                            activeSurface = s
                                            runCatching { mp.setSurface(s) }
                                        }
                                    }

                                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

                                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                        runCatching { mediaPlayer?.setSurface(null) }
                                        runCatching { activeSurface?.release() }
                                        activeSurface = null
                                        pendingTexture = null
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                }
                                textureViewRef = this
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .let { base ->
                                base.aspectRatio(aspectRatio, matchHeightConstraintsFirst = aspectRatio < 1f)
                            }
                    )

                    if (!isPrepared) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                    }
                }
            }
            else -> {
                // Sleek Audio Player Center Card
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(136.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFFEC4899), Color(0xFF6366F1))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(64.dp)
                        )
                    }
                    Spacer(Modifier.height(22.dp))
                    Text(
                        text = trackMeta.title ?: state.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    val sub = listOfNotNull(trackMeta.artist, trackMeta.album)
                        .joinToString(" · ")
                        .ifBlank { FileFormatters.formatSize(state.sizeBytes) }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Transient ±10s Seek Feedback Pill
        AnimatedVisibility(
            visible = seekBadgeText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.7f)
            ) {
                Text(
                    text = seekBadgeText.orEmpty(),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }

        // Top Bar (always visible for Audio or when HUD toggled on Video)
        AnimatedVisibility(
            visible = !state.isVideo || controlsVisible || playerError != null || state.error != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaLine = buildList {
                        trackMeta.resolutionText?.let { add(it) }
                        if (state.sizeBytes > 0L) add(FileFormatters.formatSize(state.sizeBytes))
                        if (state.isEphemeralTemp) add("临时安全解密播放")
                    }.joinToString(" · ")
                    if (metaLine.isNotEmpty()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.74f),
                            maxLines = 1
                        )
                    }
                }
                if (state.node != null) {
                    IconButton(onClick = { onShareNode(state.node) }) {
                        Icon(Icons.Rounded.Share, contentDescription = "分享", tint = Color.White)
                    }
                    IconButton(onClick = { onOpenExternally(state.node) }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "用其他应用打开", tint = Color.White)
                    }
                }
            }
        }

        // Bottom Controls Bar
        AnimatedVisibility(
            visible = (!state.isVideo || controlsVisible) && playerError == null && state.error == null && !state.isLoading,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                val sliderValue = if (isScrubbing) {
                    scrubFraction
                } else if (durationMs > 0L) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f

                val displayedPosMs = if (isScrubbing) (scrubFraction * durationMs).toLong() else positionMs

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatMediaTime(displayedPosMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                    Slider(
                        value = sliderValue,
                        onValueChange = { frac ->
                            isScrubbing = true
                            scrubFraction = frac
                            hudInteractionTick++
                        },
                        onValueChangeFinished = {
                            if (isPrepared && durationMs > 0L) {
                                val target = (scrubFraction * durationMs).toLong().coerceIn(0L, durationMs)
                                runCatching { mediaPlayer?.seekTo(target.toInt()) }
                                positionMs = target
                            }
                            isScrubbing = false
                            hudInteractionTick++
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFF60A5FA),
                            inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )
                    Text(
                        text = formatMediaTime(durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Speed & Loop
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.16f))
                                .clickable { cycleSpeed() }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            val sp = PLAYBACK_SPEEDS[speedIndex]
                            val spText = if (sp % 1f == 0f) "${sp.toInt()}.0×" else "${sp}×"
                            Text(
                                text = spText,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        IconButton(onClick = { toggleLoop() }, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = if (isLooping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = "循环播放",
                                tint = if (isLooping) Color(0xFF60A5FA) else Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Transport Controls: -10s / Play-Pause / +10s
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(onClick = { seekBy(-10_000L) }) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "后退 10 秒", tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .clickable { togglePlayPause() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                                tint = Color.Black,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        IconButton(onClick = { seekBy(10_000L) }) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "快进 10 秒", tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                    }

                    // Mute & Orientation Toggle
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { toggleMute() }, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (isMuted) "取消静音" else "静音",
                                tint = if (isMuted) Color(0xFFF87171) else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (state.isVideo) {
                            IconButton(onClick = { toggleOrientation() }, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.ScreenRotation,
                                    contentDescription = "横竖屏切换",
                                    tint = if (isLandscape) Color(0xFF60A5FA) else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun extractMediaMeta(
    context: Context,
    file: File?,
    uri: Uri?,
    isVideo: Boolean
): MediaTrackMeta {
    val retriever = MediaMetadataRetriever()
    return try {
        if (file != null) retriever.setDataSource(file.absolutePath)
        else if (uri != null) retriever.setDataSource(context, uri)
        else return MediaTrackMeta()

        var ratio: Float? = null
        var resText: String? = null
        if (isVideo) {
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rawW > 0 && rawH > 0) {
                val (dw, dh) = if (rot == 90 || rot == 270) rawH to rawW else rawW to rawH
                ratio = dw.toFloat() / dh.toFloat()
                resText = "${dw}×${dh}"
            }
        }
        MediaTrackMeta(
            displayAspectRatio = ratio,
            resolutionText = resText,
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() },
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotEmpty() },
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotEmpty() }
        )
    } catch (_: Throwable) {
        MediaTrackMeta()
    } finally {
        runCatching { retriever.release() }
    }
}

private fun formatMediaTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Clean modal dialog shown when tapping MP4/MKV/MOV/MP3/FLAC media files,
 * letting the user choose between instant built-in Folio playback or another installed app.
 */
@Composable
fun MediaOpenChoiceDialog(
    node: FileNode,
    onPlayBuiltIn: (rememberChoice: Boolean) -> Unit,
    onOpenWithOtherApp: (rememberChoice: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var rememberChoice by remember(node.path) { mutableStateOf(false) }
    val isVideo = node.category == FileCategory.VIDEO
    val extUpper = node.extension.uppercase().ifBlank { if (isVideo) "视频" else "音频" }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FileIconBadge(node = node, isSelected = false, size = 42.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isVideo) "打开视频" else "打开音频",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$extUpper · ${FileFormatters.formatSize(node.size)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onPlayBuiltIn(rememberChoice) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("立即播放（Folio 内置播放器）", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { onOpenWithOtherApp(rememberChoice) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("选择其他应用打开")
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { rememberChoice = !rememberChoice }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = rememberChoice,
                        onCheckedChange = { rememberChoice = it }
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "记住选择（以后直接生效，侧边栏可改回）",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = palette.textMuted)
            }
        }
    )
}
