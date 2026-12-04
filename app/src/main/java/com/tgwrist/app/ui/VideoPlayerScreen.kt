package com.tgwrist.app.ui

import android.graphics.Bitmap
import android.media.AudioManager
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.palette.graphics.Palette
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.tgwrist.app.R
import com.tgwrist.app.media.CustomRenderersFactory
import com.tgwrist.app.media.TdlibFileDataSourceFactory
import com.tgwrist.app.media.TdlibVideoUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.time.Duration.Companion.milliseconds

private const val SEEK_STEP_MS = 10_000L
private const val MIN_PLAYBACK_SPEED = 0.1f
private const val MAX_PLAYBACK_SPEED = 3.0f

private data class VideoPalette(
    val primaryColor: Color,
    val contentColor: Color,
    val secondaryColor: Color,
    val secondaryContentColor: Color,
)

private data class VideoPlaybackState(
    val isPlaying: Boolean,
    val playWhenReady: Boolean,
    val playbackState: Int,
    val durationMs: Long,
    val positionMs: Long,
    val bufferedMs: Long,
    val canSeek: Boolean,
    val aspectRatio: Double,
    val hasError: Boolean,
    val errorType: ErrorType = ErrorType.NONE,
)

private enum class ErrorType {
    NONE,
    UNSUPPORTED_FORMAT,
    DECODER_ERROR,
    GENERAL_ERROR
}

private fun Player.videoPlaybackState(): VideoPlaybackState {
    val durationMs = duration.takeIf { it > 0L } ?: 0L
    val video = videoSize
    val ratio = if (video.width > 0 && video.height > 0) {
        video.width.toDouble() * video.pixelWidthHeightRatio / video.height
    } else {
        1.0
    }

    val error = playerError
    val errorType = when {
        error == null -> ErrorType.NONE
        error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
        error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED ||
        error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            ErrorType.UNSUPPORTED_FORMAT
        error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ->
            ErrorType.DECODER_ERROR
        else -> ErrorType.GENERAL_ERROR
    }

    return VideoPlaybackState(
        isPlaying = isPlaying,
        playWhenReady = playWhenReady,
        playbackState = playbackState,
        durationMs = durationMs,
        positionMs = currentPosition.coerceAtLeast(0L),
        bufferedMs = bufferedPosition.coerceAtLeast(0L),
        canSeek = durationMs > 0L && isCurrentMediaItemSeekable &&
            isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) && playerError == null,
        aspectRatio = ratio.takeIf { it.isFinite() && it > 0.0 } ?: 1.0,
        hasError = playerError != null,
        errorType = errorType,
    )
}

/**
 * 从 Bitmap 提取调色板并生成适合按钮的颜色方案（遵循 Material You 设计原则）
 */
private suspend fun extractPaletteFromBitmap(bitmap: Bitmap): VideoPalette? {
    return withContext(Dispatchers.Default) {
        try {
            val palette = Palette.from(bitmap).generate()

            // 获取最具代表性的颜色
            val vibrantSwatch = palette.vibrantSwatch
            val lightVibrantSwatch = palette.lightVibrantSwatch
            val dominantSwatch = palette.dominantSwatch
            val mutedSwatch = palette.mutedSwatch

            // 选择种子颜色：优先使用鲜艳色
            val seedSwatch = vibrantSwatch ?: lightVibrantSwatch ?: dominantSwatch ?: return@withContext null
            val seedColor = Color(seedSwatch.rgb)

            // 提取 HSL 值
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(seedSwatch.rgb, hsl)
            val hue = hsl[0]
            val saturation = hsl[1]
            val lightness = hsl[2]

            // Material You 风格：生成明亮的主色和较暗的次要色
            // 主按钮：高亮度、适中饱和度（适合深色背景）
            val primaryLightness = 0.75f.coerceIn(0f, 1f)
            val primarySaturation = (saturation * 0.9f).coerceIn(0.3f, 1f)
            val primaryRgb = ColorUtils.HSLToColor(floatArrayOf(hue, primarySaturation, primaryLightness))
            val primaryColor = Color(primaryRgb)

            // 主按钮文字：深色，确保对比度
            val primaryContentLightness = 0.15f
            val primaryContentRgb = ColorUtils.HSLToColor(floatArrayOf(hue, primarySaturation, primaryContentLightness))
            val primaryContentColor = Color(primaryContentRgb)

            // 次要按钮：较低亮度、降低饱和度（更柔和）
            val secondaryLightness = 0.35f.coerceIn(0f, 1f)
            val secondarySaturation = (saturation * 0.4f).coerceIn(0.2f, 0.7f)
            val secondaryRgb = ColorUtils.HSLToColor(floatArrayOf(hue, secondarySaturation, secondaryLightness))
            val secondaryColor = Color(secondaryRgb)

            // 次要按钮文字：浅色
            val secondaryContentLightness = 0.85f
            val secondaryContentRgb = ColorUtils.HSLToColor(floatArrayOf(hue, secondarySaturation * 0.6f, secondaryContentLightness))
            val secondaryContentColor = Color(secondaryContentRgb)

            VideoPalette(
                primaryColor = primaryColor,
                contentColor = primaryContentColor,
                secondaryColor = secondaryColor,
                secondaryContentColor = secondaryContentColor
            )
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * 确保颜色有足够的对比度（WCAG AA 标准）
 */
private fun ensureContrast(backgroundColor: Color, contentColor: Color): Color {
    // ColorUtils.calculateContrast 不支持透明度，所以先转换为不透明颜色
    val opaqueBackgroundColor = backgroundColor.copy(alpha = 1f)
    val opaqueContentColor = contentColor.copy(alpha = 1f)

    val bgArgb = opaqueBackgroundColor.toArgb()
    val fgArgb = opaqueContentColor.toArgb()
    val contrast = ColorUtils.calculateContrast(fgArgb, bgArgb)

    // WCAG AA 标准要求至少 4.5:1 的对比度
    return if (contrast < 4.5) {
        // 如果对比度不足，根据背景亮度返回白色或黑色
        val luminance = ColorUtils.calculateLuminance(bgArgb)
        if (luminance > 0.5) Color.Black else Color.White
    } else {
        contentColor
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(path: String?) {
    val context = LocalContext.current
    val isRound = LocalConfiguration.current.isScreenRound

    if (path.isNullOrBlank()) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black).padding(28.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.error_no_video_path),
                textAlign = TextAlign.Center
            )
        }
        return
    }

    val exoPlayer = remember(path) {
        // 创建支持软件解码器的 ExoPlayer
        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguage("und")
                .build()
        }

        // 配置加载控制，确保音视频同步缓冲
        // 降低缓冲要求，避免过度缓冲导致卡顿
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2000,           // 最小缓冲 2 秒（降低以减少延迟）
                /* maxBufferMs = */ 8000,           // 最大缓冲 8 秒
                /* bufferForPlaybackMs = */ 1000,   // 开始播放需要 1 秒缓冲（快速启动）
                /* bufferForPlaybackAfterRebufferMs = */ 1500  // 重新缓冲需要 1.5 秒
            )
            .setPrioritizeTimeOverSizeThresholds(true)  // 优先保证时间连续性
            .build()

        ExoPlayer.Builder(context)
            .setRenderersFactory(CustomRenderersFactory(context))
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build().apply {
                val uri = path.toUri()
                val request = TdlibVideoUri.parse(uri)
                if (request == null) {
                    setMediaItem(MediaItem.fromUri(uri))
                } else {
                    val mediaItem = MediaItem.Builder()
                        .setUri(uri)
                        .setMimeType(request.mimeType)
                        .build()
                    val dataSourceFactory: DataSource.Factory = TdlibFileDataSourceFactory()
                    setMediaSource(
                        ProgressiveMediaSource.Factory(dataSourceFactory)
                            .createMediaSource(mediaItem)
                    )
                }

                // 设置音视频同步参数
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT

                // 设置帧率策略，确保平滑播放
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF

                // 禁用跳过静音帧
                skipSilenceEnabled = false

                // 确保初始播放速度为 1.0x（正常速度）
                // 使用 PlaybackParameters 确保音视频同步
                playbackParameters = PlaybackParameters(1.0f)

                // 设置音频属性，确保正常播放
                setAudioAttributes(
                    androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    /* handleAudioFocus = */ true
                )

                prepare()
                playWhenReady = true
            }
    }

    val metadataDurationMs = remember(path) {
        (TdlibVideoUri.parse(path.toUri())?.durationSeconds ?: 0) * 1000L
    }
    var playback by remember(exoPlayer) { mutableStateOf(exoPlayer.videoPlaybackState()) }
    var controlsVisible by remember(exoPlayer) { mutableStateOf(true) }
    var seekPreview by remember(exoPlayer) { mutableStateOf<Float?>(null) }
    var interaction by remember(exoPlayer) { mutableIntStateOf(0) }
    var videoScale by remember(exoPlayer) { mutableFloatStateOf(1f) }
    var videoOffsetX by remember(exoPlayer) { mutableFloatStateOf(0f) }
    var videoOffsetY by remember(exoPlayer) { mutableFloatStateOf(0f) }
    var playbackSpeed by remember(exoPlayer) { mutableFloatStateOf(1f) }
    var speedMenuVisible by remember(exoPlayer) { mutableStateOf(false) }
    var volumePercent by remember(exoPlayer) { mutableStateOf<Int?>(null) }
    var volumeInteraction by remember(exoPlayer) { mutableIntStateOf(0) }
    var networkSpeedKbps by remember(exoPlayer) { mutableIntStateOf(0) }
    var lastBufferedMs by remember(exoPlayer) { mutableLongStateOf(0L) }
    var lastSpeedSampleMs by remember(exoPlayer) { mutableLongStateOf(System.currentTimeMillis()) }
    var videoPalette by remember(exoPlayer) { mutableStateOf<VideoPalette?>(null) }
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var longPressSeekActive by remember(exoPlayer) { mutableStateOf(false) }

    fun showControls() {
        controlsVisible = true
        interaction++
    }

    fun hideControls() {
        controlsVisible = false
        speedMenuVisible = false
    }

    fun adjustVolume(direction: Int) {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        val maximum = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = if (audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) 0
            else audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumePercent = if (maximum > 0) (current * 100f / maximum).roundToInt().coerceIn(0, 100) else 0
        volumeInteraction++
        showControls()
    }

    LaunchedEffect(exoPlayer, volumeInteraction) {
        if (volumePercent != null) {
            delay(2_000L.milliseconds)
            volumePercent = null
        }
    }

    fun seekTo(positionMs: Long) {
        if (!playback.canSeek) return
        exoPlayer.seekTo(positionMs.coerceIn(0L, playback.durationMs))
        playback = exoPlayer.videoPlaybackState()
        showControls()
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val previous = playback
                playback = player.videoPlaybackState()
                // 只在播放/暂停切换、出错或视频结束时显示控制栏，缓冲状态变化不显示
                val ended = playback.playbackState == Player.STATE_ENDED
                val wasEnded = previous.playbackState == Player.STATE_ENDED
                if (previous.playWhenReady != playback.playWhenReady ||
                    previous.hasError != playback.hasError ||
                    (ended && !wasEnded)
                ) showControls()
                if (!playback.canSeek) seekPreview = null
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // 记录错误信息以便调试
                android.util.Log.e("VideoPlayer", "Playback error: ${error.message}", error)
            }
        }
        exoPlayer.addListener(listener)
        // prepare 可能在监听器注册前就发布播放器状态。
        playback = exoPlayer.videoPlaybackState()
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            // 降低更新频率，避免频繁更新状态干扰视频渲染
            // 从 250ms 提高到 500ms
            delay(500L.milliseconds)

            playback = exoPlayer.videoPlaybackState()
            val now = System.currentTimeMillis()
            val elapsed = now - lastSpeedSampleMs
            if (elapsed >= 900L) {
                val delta = playback.bufferedMs - lastBufferedMs
                networkSpeedKbps = if (delta > 0L) ((delta / 1000L) * 1000L / elapsed).toInt() else 0
                lastBufferedMs = playback.bufferedMs
                lastSpeedSampleMs = now
            }
        }
    }

    // 智能取色：只在控制栏刚显示时提取一次颜色
    // 避免频繁取色影响视频播放性能
    LaunchedEffect(controlsVisible) {
        // 只有在控制栏显示时才取色
        if (controlsVisible && playback.playbackState == Player.STATE_READY) {
            // 延迟一小段时间，确保视频帧已经渲染
            delay(300L.milliseconds)

            val textureView = textureViewRef
            if (textureView != null) {
                try {
                    val bitmap = textureView.bitmap

                    if (bitmap != null && !bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
                        // 缩小 bitmap 以提高性能
                        val scaleFactor = 8  // 进一步缩小，从 4 提高到 8
                        val scaledWidth = (bitmap.width / scaleFactor).coerceAtLeast(1)
                        val scaledHeight = (bitmap.height / scaleFactor).coerceAtLeast(1)

                        val scaledBitmap = bitmap.scale(scaledWidth, scaledHeight)

                        val palette = extractPaletteFromBitmap(scaledBitmap)
                        if (palette != null) {
                            videoPalette = palette
                        }
                        scaledBitmap.recycle()
                        bitmap.recycle()
                    }
                } catch (e: Exception) {
                    // 忽略提取失败
                }
            }
        }
    }

    LaunchedEffect(controlsVisible, playback.playbackState, playback.hasError, seekPreview != null, speedMenuVisible, interaction, longPressSeekActive) {
        if (controlsVisible && playback.playbackState == Player.STATE_READY &&
            !playback.hasError && seekPreview == null && !speedMenuVisible && !longPressSeekActive
        ) {
            delay(3_500L.milliseconds)
            hideControls()
        }
    }

    val ended = playback.playbackState == Player.STATE_ENDED
    val isBuffering = playback.playbackState == Player.STATE_BUFFERING
    val showPause = playback.playWhenReady && !ended
    val displayDurationMs = playback.durationMs.takeIf { it > 0L } ?: metadataDurationMs
    val progress = if (displayDurationMs > 0L) {
        (playback.positionMs.toFloat() / displayDurationMs).coerceIn(0f, 1f)
    } else 0f
    val displayedProgress = seekPreview ?: progress
    val shownPositionMs = seekPreview?.let { (it * displayDurationMs).toLong() } ?: playback.positionMs
    val timeLabel = stringResource(
        R.string.video_time,
        formatVideoTime(shownPositionMs),
        if (displayDurationMs > 0L) formatVideoTime(displayDurationMs) else "--:--"
    )
    val showControls = controlsVisible || ended || playback.hasError
    val hideControlsLabel = stringResource(R.string.video_hide_controls)
    val showControlsLabel = stringResource(R.string.video_show_controls)

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        val availableWidth = (maxWidth - 8.dp).coerceAtLeast(1.dp)
        val availableHeight = (maxHeight - 8.dp).coerceAtLeast(1.dp)
        val ratio = playback.aspectRatio
        // 圆形屏幕中居中的矩形满足 w*w + h*h = diameter*diameter。
        val videoHeight = if (isRound) {
            minOf(availableWidth, availableHeight) / sqrt(ratio * ratio + 1.0).toFloat()
        } else {
            minOf(availableHeight, availableWidth / ratio.toFloat())
        }
        val videoWidth = videoHeight * ratio.toFloat()
        val density = LocalDensity.current
        val videoWidthPx = with(density) { videoWidth.toPx() }
        val videoHeightPx = with(density) { videoHeight.toPx() }

        val maxScale = 4f
        val transformState = rememberTransformableState { zoomChange, panChange, _ ->
            videoScale = (videoScale * zoomChange).coerceIn(1f, maxScale)
            // Allow every corner to reach the screen center, clear of the round display's clipping.
            // Keeping the center within these bounds leaves part of the video visible at all times.
            val panLimitX = if (videoScale > 1f) videoWidthPx * videoScale / 2f else 0f
            val panLimitY = if (videoScale > 1f) videoHeightPx * videoScale / 2f else 0f
            videoOffsetX = (videoOffsetX + panChange.x).coerceIn(-panLimitX, panLimitX)
            videoOffsetY = (videoOffsetY + panChange.y).coerceIn(-panLimitY, panLimitY)
        }

        // 使用 TextureView 来渲染视频，以便提取视频帧
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    textureViewRef = this
                    // 在 factory 中设置 TextureView，避免重复设置
                    exoPlayer.setVideoTextureView(this)
                }
            },
            update = { view ->
                // 只更新屏幕常亮状态，不重复设置 TextureView
                // 播放时保持屏幕常亮，暂停/结束/出错时允许熄屏
                view.keepScreenOn = playback.playWhenReady && !ended && !playback.hasError
            },
            onRelease = { view ->
                exoPlayer.clearVideoTextureView(view)
                view.keepScreenOn = false
                if (textureViewRef == view) {
                    textureViewRef = null
                }
            },
            modifier = Modifier.size(videoWidth, videoHeight)
                .graphicsLayer {
                    scaleX = videoScale
                    scaleY = videoScale
                    translationX = videoOffsetX
                    translationY = videoOffsetY
                }
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                // 只有控制栏隐藏时才允许缩放手势，避免与 Wear OS 右滑返回手势冲突
                .transformable(
                    state = transformState,
                    enabled = !controlsVisible && playback.playbackState != Player.STATE_IDLE
                )
                .background(if (showControls) Color.Black.copy(alpha = 0.55f) else Color.Transparent)
                .pointerInput(playback.isPlaying) {
                    detectTapGestures(
                        onDoubleTap = {
                            videoScale = 1f
                            videoOffsetX = 0f
                            videoOffsetY = 0f
                            showControls()
                        },
                        onTap = {
                            if (playback.playbackState != Player.STATE_IDLE) {
                                if (controlsVisible) hideControls() else showControls()
                            }
                        }
                    )
                }
        )

        if (showControls) {
            val controlDiameter = minOf(maxWidth, maxHeight, 300.dp)
            val controlWidth = controlDiameter * 0.84f
            val compactButtonSize = minOf(controlDiameter * 0.21f, 40.dp)
            val mainButtonSize = minOf(controlDiameter * 0.26f, 54.dp)

            // 使用从视频提取的调色板，如果没有则使用默认主题颜色
            val palette = videoPalette
            val primaryButtonColor = palette?.primaryColor ?: MaterialTheme.colorScheme.primary
            val primaryContentColor = palette?.let {
                ensureContrast(it.primaryColor, it.contentColor)
            } ?: MaterialTheme.colorScheme.onPrimary
            val secondaryButtonColor = palette?.secondaryColor ?: MaterialTheme.colorScheme.surfaceContainer
            val secondaryContentColor = palette?.let {
                ensureContrast(it.secondaryColor, it.secondaryContentColor)
            } ?: MaterialTheme.colorScheme.onSurface

            // Each region is measured independently so small screens cannot lose the footer.
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(controlDiameter)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = controlDiameter * 0.03f)
                        .fillMaxWidth(0.54f)
                        .height(controlDiameter * 0.10f),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        playback.hasError -> {
                            val errorText = when (playback.errorType) {
                                ErrorType.UNSUPPORTED_FORMAT -> stringResource(R.string.video_unsupported_format)
                                ErrorType.DECODER_ERROR -> stringResource(R.string.video_decoder_error)
                                else -> stringResource(R.string.video_playback_error)
                            }
                            Text(
                                text = errorText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = controlDiameter * 0.13f)
                        .fillMaxWidth(0.66f)
                        .height(controlDiameter * 0.15f),
                    contentAlignment = Alignment.Center
                ) {
                    if (speedMenuVisible) {
                            PlaybackSpeedSlider(
                            speed = playbackSpeed,
                            primaryColor = primaryButtonColor,
                            onSpeedChange = { speed ->
                                playbackSpeed = speed
                                // 使用 PlaybackParameters 来同时设置速度和音高，避免音画不同步
                                exoPlayer.playbackParameters = PlaybackParameters(speed)
                                showControls()
                            },
                            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = controlDiameter * 0.28f)
                        .width(controlWidth)
                        .height(controlDiameter * 0.26f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SeekButton(
                        direction = -1,
                        icon = Icons.Rounded.Replay10,
                        contentDescription = stringResource(R.string.video_rewind),
                        enabled = playback.canSeek && playback.positionMs > 0L,
                        size = compactButtonSize,
                        containerColor = secondaryButtonColor,
                        contentColor = secondaryContentColor,
                        onSeek = { seekMs ->
                            seekTo(exoPlayer.currentPosition + seekMs)
                        },
                        onLongPressChange = { active ->
                            longPressSeekActive = active
                            if (active) showControls()
                        }
                    )
                    FilledIconButton(
                        onClick = {
                            when {
                                playback.hasError -> {
                                    exoPlayer.prepare()
                                    exoPlayer.play()
                                }
                                ended -> {
                                    exoPlayer.seekTo(0L)
                                    exoPlayer.play()
                                }
                                exoPlayer.playWhenReady -> exoPlayer.pause()
                                else -> exoPlayer.play()
                            }
                            playback = exoPlayer.videoPlaybackState()
                            showControls()
                        },
                        modifier = Modifier.size(mainButtonSize),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = primaryButtonColor,
                            contentColor = primaryContentColor
                        )
                    ) {
                        Icon(
                            imageVector = when {
                                playback.hasError -> Icons.Rounded.Refresh
                                ended -> Icons.Rounded.Replay
                                showPause -> Icons.Rounded.Pause
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = stringResource(
                                when {
                                    playback.hasError -> R.string.video_retry
                                    ended -> R.string.video_replay
                                    showPause -> R.string.pause
                                    else -> R.string.play
                                }
                            ),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    SeekButton(
                        direction = 1,
                        icon = Icons.Rounded.Forward10,
                        contentDescription = stringResource(R.string.video_forward),
                        enabled = playback.canSeek && playback.positionMs < playback.durationMs,
                        size = compactButtonSize,
                        containerColor = secondaryButtonColor,
                        contentColor = secondaryContentColor,
                        onSeek = { seekMs ->
                            seekTo(exoPlayer.currentPosition + seekMs)
                        },
                        onLongPressChange = { active ->
                            longPressSeekActive = active
                            if (active) showControls()
                        }
                    )
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = controlDiameter * 0.55f)
                        .width(controlWidth)
                        .height(controlDiameter * 0.21f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledIconButton(
                        onClick = { adjustVolume(AudioManager.ADJUST_LOWER) },
                        modifier = Modifier.size(compactButtonSize),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = secondaryButtonColor,
                            contentColor = secondaryContentColor
                        )
                    ) { Icon(Icons.Rounded.VolumeDown, contentDescription = stringResource(R.string.video_volume_down)) }
                    FilledIconButton(
                        onClick = {
                            speedMenuVisible = !speedMenuVisible
                            showControls()
                        },
                        modifier = Modifier.size(compactButtonSize),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (speedMenuVisible) primaryButtonColor else secondaryButtonColor,
                            contentColor = if (speedMenuVisible) primaryContentColor else secondaryContentColor
                        )
                    ) { Text(text = "${playbackSpeed}x", style = MaterialTheme.typography.labelSmall) }
                    FilledIconButton(
                        onClick = { adjustVolume(AudioManager.ADJUST_RAISE) },
                        modifier = Modifier.size(compactButtonSize),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = secondaryButtonColor,
                            contentColor = secondaryContentColor
                        )
                    ) { Icon(Icons.Rounded.VolumeUp, contentDescription = stringResource(R.string.video_volume_up)) }
                }

                VideoSeekBar(
                    progress = displayedProgress,
                    bufferedProgress = if (displayDurationMs > 0L) {
                        (playback.bufferedMs.toFloat() / displayDurationMs).coerceIn(0f, 1f)
                    } else 0f,
                    enabled = playback.canSeek,
                    timeLabel = timeLabel,
                    primaryColor = primaryButtonColor,
                    onPreview = {
                        seekPreview = it
                        showControls()
                    },
                    onCommit = {
                        seekTo((it * playback.durationMs).toLong())
                        seekPreview = null
                    },
                    onCancel = { seekPreview = null },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = controlDiameter * 0.76f)
                        .fillMaxWidth(0.66f)
                        .height(controlDiameter * 0.08f)
                )
                Text(
                    text = timeLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = controlDiameter * 0.06f)
                        .fillMaxWidth(0.46f)
                )
            }
        }
        volumePercent?.let { percent ->
            Text(
                text = stringResource(R.string.video_volume_percent, percent),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = maxHeight * 0.08f)
                    .fillMaxWidth(0.60f)
                    .zIndex(2f)
            )
        }
        if (isBuffering) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .zIndex(2f)
                    .background(Color.Black.copy(alpha = 0.24f), shape = RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), indicatorColor = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
                Text(
                    text = if (networkSpeedKbps > 0) stringResource(R.string.video_buffering_speed, networkSpeedKbps) else stringResource(R.string.video_buffering),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.9f)
                )
            }
        }
    }
}

@Composable
private fun VideoSeekBar(
    progress: Float,
    bufferedProgress: Float,
    enabled: Boolean,
    timeLabel: String,
    primaryColor: Color,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val preview by rememberUpdatedState(onPreview)
    val commit by rememberUpdatedState(onCommit)
    val cancel by rememberUpdatedState(onCancel)
    val seekLabel = stringResource(R.string.video_seek)
    val trackColor = Color.White.copy(alpha = if (enabled) 0.25f else 0.12f)

    Canvas(
        modifier = modifier
            .semantics {
                contentDescription = seekLabel
                stateDescription = timeLabel
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                if (enabled) {
                    setProgress {
                        commit(it.coerceIn(0f, 1f))
                        true
                    }
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val inset = 8.dp.toPx()
                detectTapGestures { offset ->
                    commit(((offset.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val inset = 8.dp.toPx()
                var target = 0f
                fun previewAt(x: Float) {
                    target = ((x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    preview(target)
                }
                detectHorizontalDragGestures(
                    onDragStart = { previewAt(it.x) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        previewAt(change.position.x)
                    },
                    onDragEnd = { commit(target) },
                    onDragCancel = { cancel() }
                )
            }
    ) {
        val inset = 8.dp.toPx()
        val trackWidth = (size.width - 2 * inset).coerceAtLeast(0f)
        val start = Offset(inset, center.y)
        fun point(fraction: Float) = Offset(inset + trackWidth * fraction, center.y)
        val stroke = 4.dp.toPx()
        drawLine(trackColor, start, point(1f), stroke, StrokeCap.Round)
        if (bufferedProgress > 0f) {
            drawLine(Color.White.copy(alpha = 0.5f), start, point(bufferedProgress), stroke, StrokeCap.Round)
        }
        if (progress > 0f) {
            drawLine(primaryColor, start, point(progress), stroke, StrokeCap.Round)
        }
        if (enabled) drawCircle(primaryColor, radius = 5.dp.toPx(), center = point(progress))
    }
}

@Composable
private fun SeekButton(
    direction: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    size: androidx.compose.ui.unit.Dp,
    containerColor: Color,
    contentColor: Color,
    onSeek: (Long) -> Unit,
    onLongPressChange: (Boolean) -> Unit,
) {
    var pressCount by remember { mutableIntStateOf(0) }
    var isLongPressing by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    LaunchedEffect(isLongPressing) {
        if (isLongPressing) {
            onLongPressChange(true)
            while (isLongPressing) {
                pressCount++
                // 递增策略：10s -> 15s -> 20s -> 25s -> 30s (最大)
                // 使用线性递增，每次增加5秒，到30秒封顶
                val seekStep = minOf(10_000L + (pressCount - 1) * 5_000L, 30_000L)
                onSeek(direction * seekStep)
                // 初始延迟600ms，之后加速到300ms
                delay(if (pressCount == 1) 600L else 300L)
            }
        } else {
            onLongPressChange(false)
            pressCount = 0
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (enabled) containerColor else containerColor.copy(alpha = 0.38f))
            .indication(interactionSource, androidx.wear.compose.material3.ripple())
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = { offset ->
                        // 触发按压涟漪效果
                        val press = PressInteraction.Press(offset)
                        interactionSource.emit(press)
                        tryAwaitRelease()
                        interactionSource.emit(PressInteraction.Release(press))
                    },
                    onLongPress = {
                        // 长按触发
                        isLongPressing = true
                    },
                    onTap = {
                        // 短按：只跳转一次
                        if (!isLongPressing) {
                            onSeek(direction * SEEK_STEP_MS)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                // 监听手指抬起事件，结束长按
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.all { !it.pressed }) {
                            isLongPressing = false
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) contentColor else contentColor.copy(alpha = 0.38f),
            modifier = Modifier.size(size * 0.5f)
        )
    }
}

@Composable
private fun PlaybackSpeedSlider(
    speed: Float,
    primaryColor: Color,
    onSpeedChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackColor = Color.White.copy(alpha = 0.28f)

    // 将速度转换为 0-1 的比例
    val speedFraction = ((speed - MIN_PLAYBACK_SPEED) / (MAX_PLAYBACK_SPEED - MIN_PLAYBACK_SPEED)).coerceIn(0f, 1f)

    Canvas(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures { offset ->
                val inset = 10.dp.toPx()
                val fraction = ((offset.x - inset) / (size.width - inset * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
                // 将比例转换为速度，并四舍五入到一位小数
                val newSpeed = (MIN_PLAYBACK_SPEED + fraction * (MAX_PLAYBACK_SPEED - MIN_PLAYBACK_SPEED))
                val roundedSpeed = (newSpeed * 10).roundToInt() / 10f
                onSpeedChange(roundedSpeed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED))
            }
        }.pointerInput(Unit) {
            detectHorizontalDragGestures { change, _ ->
                change.consume()
                val inset = 10.dp.toPx()
                val fraction = ((change.position.x - inset) / (size.width - inset * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
                // 将比例转换为速度，并四舍五入到一位小数
                val newSpeed = (MIN_PLAYBACK_SPEED + fraction * (MAX_PLAYBACK_SPEED - MIN_PLAYBACK_SPEED))
                val roundedSpeed = (newSpeed * 10).roundToInt() / 10f
                onSpeedChange(roundedSpeed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED))
            }
        }
    ) {
        val inset = 10.dp.toPx()
        val y = size.height / 2f
        val width = (size.width - inset * 2).coerceAtLeast(1f)

        // 绘制轨道
        drawLine(trackColor, Offset(inset, y), Offset(inset + width, y), 4.dp.toPx(), StrokeCap.Round)

        // 绘制已选择部分
        val selectedX = inset + width * speedFraction
        drawLine(primaryColor, Offset(inset, y), Offset(selectedX, y), 4.dp.toPx(), StrokeCap.Round)

        // 绘制主要刻度点（整数倍速：1.0x, 2.0x）
        listOf(1.0f, 2.0f).forEach { majorSpeed ->
            if (majorSpeed in MIN_PLAYBACK_SPEED..MAX_PLAYBACK_SPEED) {
                val majorFraction = (majorSpeed - MIN_PLAYBACK_SPEED) / (MAX_PLAYBACK_SPEED - MIN_PLAYBACK_SPEED)
                val majorX = inset + width * majorFraction
                drawCircle(Color.White.copy(alpha = 0.5f), 4.dp.toPx(), Offset(majorX, y))
            }
        }

        // 绘制当前位置的圆点
        drawCircle(primaryColor, 6.dp.toPx(), Offset(selectedX, y))
    }
}

private fun formatVideoTime(milliseconds: Long): String {
    val seconds = (milliseconds / 1000L).coerceAtLeast(0L)
    return if (seconds >= 3600L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600L, seconds / 60L % 60L, seconds % 60L)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L)
    }
}

