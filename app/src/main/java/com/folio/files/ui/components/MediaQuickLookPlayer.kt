package com.folio.files.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.viewmodel.PreviewModalState
import com.folio.files.util.FileFormatters
import com.folio.files.util.ReverseMediaEngine
import com.folio.files.util.ReverseVideoFrame
import com.folio.files.util.ReverseVideoSpecs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
 * Android's MediaPlayer + TextureView + ReverseMediaEngine.
 *
 * Supports forward AND true synchronized Audio/Video Reverse Playback, scrubbing, ±10s double-tap,
 * 0.5x–2.0x speed, looping, mute, and landscape orientation toggle.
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

    // Reverse Playback State (true Audio + Video reverse)
    var isReversed by remember(sourceKey) { mutableStateOf(false) }
    var isPreparingReverse by remember(sourceKey) { mutableStateOf(false) }
    var reversePrepProgress by remember(sourceKey) { mutableFloatStateOf(0f) }
    var reverseAudioNote by remember(sourceKey) { mutableStateOf<String?>(null) }
    var reversedAudioFile by remember(sourceKey) { mutableStateOf<File?>(null) }
    var reverseAudioChecked by remember(sourceKey) { mutableStateOf(false) }
    var reverseAudioPlayer by remember(sourceKey) { mutableStateOf<MediaPlayer?>(null) }
    var reverseAudioDurationMs by remember(sourceKey) { mutableLongStateOf(0L) }
    var reverseVideoSpecs by remember(sourceKey) { mutableStateOf<ReverseVideoSpecs?>(null) }
    val reverseFrameState = remember(sourceKey) { mutableStateOf<ImageBitmap?>(null) }
    var reverseSeekNonce by remember(sourceKey) { mutableIntStateOf(0) }

    var controlsVisible by remember { mutableStateOf(true) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var seekBadgeText by remember { mutableStateOf<String?>(null) }
    var isLandscape by remember { mutableStateOf(false) }

    fun applySpeedToPlayer(mp: MediaPlayer?, speed: Float, keepPlaying: Boolean) {
        if (mp == null) return
        runCatching {
            mp.playbackParams = mp.playbackParams.setSpeed(speed)
            if (!keepPlaying && mp.isPlaying) mp.pause()
        }
    }

    fun startReverseAudioAtOriginalPos(originalPosMs: Long, startNow: Boolean) {
        val revMp = reverseAudioPlayer ?: return
        val total = (if (reverseAudioDurationMs > 0L) reverseAudioDurationMs else durationMs).coerceAtLeast(1L)
        val revPos = (total - originalPosMs).coerceIn(0L, (total - 30L).coerceAtLeast(0L))
        runCatching {
            revMp.isLooping = isLooping
            val vol = if (isMuted) 0f else 1f
            revMp.setVolume(vol, vol)
            revMp.seekTo(revPos.toInt())
            applySpeedToPlayer(revMp, PLAYBACK_SPEEDS[speedIndex], startNow)
            if (startNow) {
                if (!revMp.isPlaying) revMp.start()
            } else {
                if (revMp.isPlaying) revMp.pause()
            }
        }
    }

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

    // Initialize & prepare forward MediaPlayer cleanly once source (and SurfaceTexture for video) is ready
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
                if (!isReversed) {
                    readyMp.start()
                    isPlaying = true
                    textureViewRef?.keepScreenOn = true
                }
                hudInteractionTick++
            }
            mp.setOnCompletionListener { doneMp ->
                if (!isReversed && !doneMp.isLooping) {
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

    // Prepare Reverse Audio WAV + Video Specs when user switches Reverse Mode ON
    LaunchedEffect(isReversed, sourceKey) {
        if (!isReversed) {
            runCatching { reverseAudioPlayer?.pause() }
            reverseFrameState.value = null
            return@LaunchedEffect
        }
        if (sourceKey == null) return@LaunchedEffect

        // Pause normal forward MediaPlayer immediately
        runCatching {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause()
        }

        // Start from end if user was near 00:00
        if (durationMs > 0L && positionMs < 400L) {
            positionMs = durationMs
        }

        if (!reverseAudioChecked || (state.isVideo && reverseVideoSpecs == null)) {
            isPreparingReverse = true
            reversePrepProgress = 0f
            if (state.isVideo && reverseVideoSpecs == null) {
                reverseVideoSpecs = withContext(Dispatchers.IO) {
                    ReverseMediaEngine.probeVideoSpecs(context, state.resolvedFile, state.externalUri)
                }
            }
            if (!reverseAudioChecked) {
                val audioRes = ReverseMediaEngine.prepareReversedAudioWav(
                    context = context,
                    file = state.resolvedFile,
                    uri = state.externalUri,
                    onProgress = { p -> reversePrepProgress = p }
                )
                reverseAudioChecked = true
                audioRes.fold(
                    onSuccess = { res ->
                        reversedAudioFile = res.wavFile
                        reverseAudioNote = res.note
                        if (res.durationMs > 0L && durationMs == 0L) durationMs = res.durationMs
                    },
                    onFailure = {
                        reversedAudioFile = null
                        reverseAudioNote = if (state.isVideo) "音轨解码受限，已开启静音画面倒放" else "暂不支持此音频格式的倒放解码"
                    }
                )
            }
            isPreparingReverse = false
        }

        val wav = reversedAudioFile
        if (!state.isVideo && wav == null) {
            // Audio-only file failed to decode -> gracefully exit reverse mode
            isReversed = false
            return@LaunchedEffect
        }

        if (wav != null && reverseAudioPlayer == null) {
            val revMp = withContext(Dispatchers.IO) {
                runCatching {
                    MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setContentType(if (state.isVideo) AudioAttributes.CONTENT_TYPE_MOVIE else AudioAttributes.CONTENT_TYPE_MUSIC)
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .build()
                        )
                        setDataSource(wav.absolutePath)
                        prepare()
                    }
                }.getOrNull()
            }
            if (revMp != null) {
                reverseAudioDurationMs = revMp.duration.coerceAtLeast(0).toLong()
                revMp.setOnCompletionListener { doneMp ->
                    if (isReversed && !doneMp.isLooping) {
                        isPlaying = false
                        positionMs = 0L
                        controlsVisible = true
                        textureViewRef?.keepScreenOn = false
                    }
                }
                reverseAudioPlayer = revMp
            }
        }

        isPlaying = true
        textureViewRef?.keepScreenOn = true
        // For audio-only reverse, start immediately; for video reverse, the async producer-consumer
        // pipeline launches reverse audio in exact lockstep once the first GOP frame is ready!
        if (!state.isVideo) {
            startReverseAudioAtOriginalPos(positionMs, startNow = true)
        }
        reverseSeekNonce++
        hudInteractionTick++
    }

    // Async Producer-Consumer Hardware MediaCodec Reverse Video Pipeline (zero GOP stutter!)
    LaunchedEffect(isReversed, isPreparingReverse, isPlaying, reverseSeekNonce, state.isVideo) {
        if (!state.isVideo || !isReversed || isPreparingReverse) return@LaunchedEffect
        val specs = reverseVideoSpecs ?: return@LaunchedEffect
        if (specs.durationMs <= 0L) return@LaunchedEffect

        val startAtMs = positionMs.coerceIn(0L, specs.durationMs)
        val frameChannel = Channel<ReverseVideoFrame>(capacity = 54)
        val producerJob = launch(Dispatchers.IO) {
            try {
                ReverseMediaEngine.produceReverseFramesIntoChannel(
                    context = context,
                    file = state.resolvedFile,
                    uri = state.externalUri,
                    specs = specs,
                    startPosMs = startAtMs,
                    singleFrameOnly = !isPlaying,
                    channel = frameChannel
                )
            } finally {
                frameChannel.close()
            }
        }

        try {
            // Wait for first frame from GOP producer (~60-120ms) so audio & video start in lockstep!
            val firstFrame = frameChannel.receiveCatching().getOrNull()
            if (firstFrame != null) {
                reverseFrameState.value = firstFrame.bitmap.asImageBitmap()
            }
            if (!isPlaying) return@LaunchedEffect

            val syncStartPos = firstFrame?.timeMs?.coerceIn(0L, specs.durationMs) ?: startAtMs
            positionMs = syncStartPos
            startReverseAudioAtOriginalPos(syncStartPos, startNow = true)

            var clockAnchorRealMs = SystemClock.elapsedRealtime()
            var clockAnchorPosMs = syncStartPos
            var lastSpeed = PLAYBACK_SPEEDS[speedIndex]
            var lastHudPosUpdateMs = SystemClock.elapsedRealtime()

            for (frame in frameChannel) {
                if (!isActive || !isReversed || !isPlaying) break

                while (isScrubbing && isActive && isReversed && isPlaying) {
                    delay(30L)
                    clockAnchorRealMs = SystemClock.elapsedRealtime()
                    clockAnchorPosMs = positionMs
                }
                if (!isActive || !isReversed || !isPlaying) break

                val speed = PLAYBACK_SPEEDS[speedIndex]
                if (speed != lastSpeed) {
                    val nowReal = SystemClock.elapsedRealtime()
                    clockAnchorPosMs = (clockAnchorPosMs - ((nowReal - clockAnchorRealMs) * lastSpeed).toLong()).coerceAtLeast(0L)
                    clockAnchorRealMs = nowReal
                    lastSpeed = speed
                }

                val revMp = reverseAudioPlayer
                val currentClockPosMs = if (revMp != null && reverseAudioDurationMs > 0L) {
                    val revCur = runCatching { revMp.currentPosition.toLong() }.getOrNull() ?: 0L
                    (reverseAudioDurationMs - revCur).coerceIn(0L, specs.durationMs)
                } else {
                    val elapsed = (SystemClock.elapsedRealtime() - clockAnchorRealMs) * speed
                    (clockAnchorPosMs - elapsed.toLong()).coerceAtLeast(0L)
                }

                // Drop stale frame cleanly if audio clock is already > 55ms past it (keeps A/V tightly locked!)
                if (frame.timeMs > currentClockPosMs + 55L) {
                    continue
                }

                // Pace smoothly when frame is slightly ahead of audio clock
                val leadMs = currentClockPosMs - frame.timeMs
                if (leadMs > 6L) {
                    val sleepMs = (leadMs / speed).toLong().coerceIn(4L, 120L)
                    delay(sleepMs)
                }
                if (!isActive || !isReversed || !isPlaying) break

                // Leaf-state write: ONLY ReverseVideoFrameLayer redraws (ZERO HUD recomposition!)
                reverseFrameState.value = frame.bitmap.asImageBitmap()

                val nowReal = SystemClock.elapsedRealtime()
                if (!isScrubbing && nowReal - lastHudPosUpdateMs >= 120L) {
                    lastHudPosUpdateMs = nowReal
                    positionMs = frame.timeMs.coerceIn(0L, specs.durationMs)
                }
            }

            // Reached 00:00 cleanly
            if (isActive && isReversed && isPlaying) {
                if (isLooping) {
                    positionMs = specs.durationMs
                    reverseSeekNonce++
                } else {
                    runCatching { reverseAudioPlayer?.pause() }
                    isPlaying = false
                    positionMs = 0L
                    controlsVisible = true
                    textureViewRef?.keepScreenOn = false
                }
            }
        } finally {
            producerJob.cancel()
            frameChannel.close()
        }
    }

    // Release ALL MediaPlayers, Surface, reverse cache, and restore portrait on close
    DisposableEffect(sourceKey) {
        onDispose {
            textureViewRef?.keepScreenOn = false
            runCatching { mediaPlayer?.stop() }
            runCatching { mediaPlayer?.release() }
            mediaPlayer = null
            runCatching { reverseAudioPlayer?.stop() }
            runCatching { reverseAudioPlayer?.release() }
            reverseAudioPlayer = null
            reverseFrameState.value = null
            runCatching { activeSurface?.release() }
            activeSurface = null
            ReverseMediaEngine.cleanupReverseCache(context)
            if (isLandscape) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    // Smooth 200ms progress polling for forward mode AND audio-only reverse mode
    LaunchedEffect(isPlaying, isPrepared, isScrubbing, isReversed, state.isVideo) {
        while (isPlaying) {
            if (!isScrubbing) {
                if (!isReversed && isPrepared) {
                    val cur = runCatching { mediaPlayer?.currentPosition?.toLong() }.getOrNull()
                    if (cur != null && cur >= 0L) positionMs = cur
                } else if (isReversed && !state.isVideo) {
                    val revMp = reverseAudioPlayer
                    val total = (if (reverseAudioDurationMs > 0L) reverseAudioDurationMs else durationMs).coerceAtLeast(1L)
                    val cur = runCatching { revMp?.currentPosition?.toLong() }.getOrNull()
                    if (cur != null && cur >= 0L) {
                        positionMs = (total - cur).coerceIn(0L, total)
                    }
                }
            }
            delay(180L)
        }
    }

    // Auto-hide video HUD after 3.5s while playing
    LaunchedEffect(state.isVideo, controlsVisible, isPlaying, isScrubbing, hudInteractionTick) {
        if (state.isVideo && controlsVisible && isPlaying && !isScrubbing && !isPreparingReverse) {
            delay(3500L)
            controlsVisible = false
        }
    }

    // Auto-clear transient ±10s / reverse seek badge
    LaunchedEffect(seekBadgeText) {
        if (seekBadgeText != null) {
            delay(900L)
            seekBadgeText = null
        }
    }

    fun togglePlayPause() {
        if (isPreparingReverse) return
        if (isReversed) {
            if (isPlaying) {
                runCatching { reverseAudioPlayer?.pause() }
                isPlaying = false
                textureViewRef?.keepScreenOn = false
            } else {
                if (durationMs > 0L && positionMs <= 200L) {
                    positionMs = durationMs
                }
                isPlaying = true
                textureViewRef?.keepScreenOn = true
                if (!state.isVideo) {
                    startReverseAudioAtOriginalPos(positionMs, startNow = true)
                }
                reverseSeekNonce++
            }
            hudInteractionTick++
            return
        }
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

    fun seekToOriginalPos(targetMs: Long) {
        val clamped = targetMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
        positionMs = clamped
        if (isReversed) {
            if (state.isVideo) {
                runCatching { reverseAudioPlayer?.pause() }
            } else {
                startReverseAudioAtOriginalPos(clamped, startNow = isPlaying)
            }
            reverseSeekNonce++
        } else if (isPrepared) {
            runCatching { mediaPlayer?.seekTo(clamped.toInt()) }
        }
    }

    fun seekBy(deltaMs: Long) {
        if (durationMs <= 0L || isPreparingReverse) return
        val target = (positionMs + deltaMs).coerceIn(0L, durationMs)
        seekToOriginalPos(target)
        seekBadgeText = if (deltaMs > 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s"
        hudInteractionTick++
    }

    fun cycleSpeed() {
        val nextIdx = (speedIndex + 1) % PLAYBACK_SPEEDS.size
        val nextSpeed = PLAYBACK_SPEEDS[nextIdx]
        speedIndex = nextIdx
        if (isReversed) {
            applySpeedToPlayer(reverseAudioPlayer, nextSpeed, isPlaying)
        } else if (isPrepared) {
            applySpeedToPlayer(mediaPlayer, nextSpeed, isPlaying)
        }
        hudInteractionTick++
    }

    fun toggleReverse() {
        if (isPreparingReverse) return
        if (isReversed) {
            // Switch smoothly back to normal forward playback at current timeline position
            isReversed = false
            runCatching { reverseAudioPlayer?.pause() }
            reverseFrameState.value = null
            val mp = mediaPlayer
            if (mp != null && isPrepared) {
                runCatching {
                    val resumePos = positionMs.coerceIn(0L, durationMs)
                    mp.seekTo(resumePos.toInt())
                    applySpeedToPlayer(mp, PLAYBACK_SPEEDS[speedIndex], true)
                    mp.start()
                    isPlaying = true
                    textureViewRef?.keepScreenOn = true
                }
            }
            seekBadgeText = "已切回正放"
        } else {
            isReversed = true
            seekBadgeText = "倒放模式"
        }
        hudInteractionTick++
    }

    fun toggleMute() {
        isMuted = !isMuted
        val v = if (isMuted) 0f else 1f
        runCatching { mediaPlayer?.setVolume(v, v) }
        runCatching { reverseAudioPlayer?.setVolume(v, v) }
        hudInteractionTick++
    }

    fun toggleLoop() {
        isLooping = !isLooping
        runCatching { mediaPlayer?.isLooping = isLooping }
        runCatching { reverseAudioPlayer?.isLooping = isLooping }
        hudInteractionTick++
    }

    fun toggleOrientation() {
        val act = activity ?: return
        isLandscape = !isLandscape
        act.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        hudInteractionTick++
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(state.isVideo, isPrepared, isReversed) {
                detectTapGestures(
                    onTap = {
                        if (state.isVideo) {
                            controlsVisible = !controlsVisible
                            hudInteractionTick++
                        }
                    },
                    onDoubleTap = { offset ->
                        if (durationMs > 0L && !isPreparingReverse) {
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
                            .aspectRatio(aspectRatio, matchHeightConstraintsFirst = aspectRatio < 1f)
                    )

                    // Isolated leaf composable: ONLY this Image redraws per reverse frame (ZERO HUD recomposition!)
                    if (isReversed) {
                        ReverseVideoFrameLayer(frameState = reverseFrameState)
                    }

                    if (!isPrepared && !isReversed) {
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
                                    if (isReversed) listOf(Color(0xFFF59E0B), Color(0xFFEC4899))
                                    else listOf(Color(0xFFEC4899), Color(0xFF6366F1))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isReversed) Icons.Rounded.FastRewind else Icons.Rounded.MusicNote,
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
                    val sub = listOfNotNull(
                        if (isReversed) "正在倒放音频" else null,
                        trackMeta.artist,
                        trackMeta.album
                    ).joinToString(" · ").ifBlank { FileFormatters.formatSize(state.sizeBytes) }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isReversed) Color(0xFFFBBF24) else Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Preparing Reverse Audio Overlay Pill
        if (isPreparingReverse) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.78f),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = Color(0xFFFBBF24),
                        strokeWidth = 2.2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    val pct = (reversePrepProgress * 100f).toInt().coerceIn(0, 100)
                    Text(
                        text = "正在生成倒放音轨 $pct%...",
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Transient ±10s / Reverse Feedback Pill
        AnimatedVisibility(
            visible = seekBadgeText != null && !isPreparingReverse,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.72f)
            ) {
                Text(
                    text = seekBadgeText.orEmpty(),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }

        // Top Bar
        AnimatedVisibility(
            visible = !state.isVideo || controlsVisible || isPreparingReverse || playerError != null || state.error != null,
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isReversed) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFFF59E0B))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text("倒放中", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                            }
                        }
                    }
                    val metaLine = buildList {
                        trackMeta.resolutionText?.let { add(it) }
                        if (state.sizeBytes > 0L) add(FileFormatters.formatSize(state.sizeBytes))
                        if (isReversed && reverseAudioNote != null) add(reverseAudioNote!!)
                        if (state.isEphemeralTemp) add("临时安全解密播放")
                    }.joinToString(" · ")
                    if (metaLine.isNotEmpty()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.74f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
            visible = (!state.isVideo || controlsVisible || isPreparingReverse) && playerError == null && state.error == null && !state.isLoading,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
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
                        color = if (isReversed) Color(0xFFFBBF24) else Color.White
                    )
                    Slider(
                        value = sliderValue,
                        onValueChange = { frac ->
                            isScrubbing = true
                            scrubFraction = frac
                            hudInteractionTick++
                        },
                        onValueChangeFinished = {
                            if (durationMs > 0L) {
                                val target = (scrubFraction * durationMs).toLong().coerceIn(0L, durationMs)
                                seekToOriginalPos(target)
                            }
                            isScrubbing = false
                            hudInteractionTick++
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = if (isReversed) Color(0xFFFBBF24) else Color.White,
                            activeTrackColor = if (isReversed) Color(0xFFF59E0B) else Color(0xFF60A5FA),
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

                // Transport Row: -10s / Play-Pause / +10s
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    IconButton(onClick = { seekBy(-10_000L) }) {
                        Icon(Icons.Rounded.Replay10, contentDescription = "后退 10 秒", tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(if (isReversed) Color(0xFFF59E0B) else Color.White)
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
                    Spacer(Modifier.width(14.dp))
                    IconButton(onClick = { seekBy(10_000L) }) {
                        Icon(Icons.Rounded.Forward10, contentDescription = "快进 10 秒", tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Utility Pill Strip: Reverse / Speed / Loop / Mute / Rotate
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    // Prominent Reverse Toggle Pill
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isReversed) Color(0xFFF59E0B)
                                else Color.White.copy(alpha = 0.16f)
                            )
                            .clickable { toggleReverse() }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FastRewind,
                            contentDescription = "倒放",
                            tint = if (isReversed) Color.Black else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isReversed) "倒放开" else "倒放",
                            color = if (isReversed) Color.Black else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Speed Pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .clickable { cycleSpeed() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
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

                    IconButton(onClick = { toggleLoop() }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isLooping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = "循环播放",
                            tint = if (isLooping) Color(0xFF60A5FA) else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(onClick = { toggleMute() }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (isMuted) "取消静音" else "静音",
                            tint = if (isMuted) Color(0xFFF87171) else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (state.isVideo) {
                        IconButton(onClick = { toggleOrientation() }, modifier = Modifier.size(36.dp)) {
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

    FolioElegantDialog(
        onDismissRequest = onDismiss,
        title = if (isVideo) "打开视频" else "打开音频",
        subtitle = "$extUpper · ${FileFormatters.formatSize(node.size)}",
        icon = if (isVideo) Icons.Rounded.PlayArrow else Icons.Rounded.MusicNote,
        maxWidthDp = 420,
        content = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surfaceSubtle.copy(alpha = 0.72f))
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FileIconBadge(node = node, isSelected = false, size = 38.dp)
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Button(
                    onClick = { onPlayBuiltIn(rememberChoice) },
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = Color.White
                    ),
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
                    shape = RoundedCornerShape(13.dp),
                    border = androidx.compose.foundation.BorderStroke(0.8.dp, palette.hairline),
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
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (rememberChoice) palette.accentSoft else palette.surfaceSubtle.copy(alpha = 0.72f))
                        .border(
                            width = if (rememberChoice) 1.dp else 0.5.dp,
                            color = if (rememberChoice) palette.accent.copy(alpha = 0.55f) else palette.hairline,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { rememberChoice = !rememberChoice }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (rememberChoice) palette.accent.copy(alpha = 0.16f) else palette.surfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (rememberChoice) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkBorder,
                            contentDescription = null,
                            tint = if (rememberChoice) palette.accent else palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "记住本次选择",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (rememberChoice) palette.accent else palette.textPrimary
                        )
                        Text(
                            text = "下次直接生效，侧边栏随时可改回",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = rememberChoice,
                        onCheckedChange = { rememberChoice = it }
                    )
                }
            }
        },
        actions = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                TextButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(0.55f)
                ) {
                    Text("取消", color = palette.textMuted, fontWeight = FontWeight.Medium)
                }
            }
        }
    )
}

@Composable
private fun ReverseVideoFrameLayer(frameState: State<ImageBitmap?>) {
    val img = frameState.value ?: return
    Image(
        bitmap = img,
        contentDescription = "倒放视频画面",
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    )
}
