package com.tgwrist.app.media

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.ArrayList

/**
 * 自定义渲染器工厂，支持软件解码器（FFmpeg、VP9、Opus 等）
 * 优先使用硬件解码器，失败时自动回退到软件解码器
 */
@OptIn(UnstableApi::class)
class CustomRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    init {
        // 启用扩展渲染器（包括 FFmpeg、VP9、Opus 等软件解码器）
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>
    ) {
        // 使用默认的视频帧合并时间（5000ms），避免过小导致卡顿
        // 之前设置为 1000ms 可能导致视频渲染不流畅
        val syncAllowedJoiningTimeMs = allowedVideoJoiningTimeMs

        // 先添加硬件解码器
        out.add(
            MediaCodecVideoRenderer(
                context,
                mediaCodecSelector,
                syncAllowedJoiningTimeMs,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
            )
        )

        // 然后添加软件解码器（FFmpeg、VP9 等）
        if (extensionRendererMode == EXTENSION_RENDERER_MODE_OFF) {
            return
        }

        var extensionRendererIndex = out.size
        if (extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER) {
            extensionRendererIndex--
        }

        try {
            // 添加 FFmpeg 视频渲染器
            val ffmpegVideoRendererClass =
                Class.forName("androidx.media3.decoder.ffmpeg.FfmpegVideoRenderer")
            val constructor = ffmpegVideoRendererClass.getConstructor(
                Long::class.javaPrimitiveType,
                Handler::class.java,
                VideoRendererEventListener::class.java,
                Int::class.javaPrimitiveType
            )
            val renderer = constructor.newInstance(
                syncAllowedJoiningTimeMs,
                eventHandler,
                eventListener,
                MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
            ) as Renderer
            out.add(extensionRendererIndex++, renderer)
        } catch (e: ClassNotFoundException) {
            // FFmpeg 扩展不可用
        } catch (e: Exception) {
            // 忽略其他异常
        }

        try {
            // 添加 VP9 视频渲染器
            val vp9RendererClass =
                Class.forName("androidx.media3.decoder.vp9.LibvpxVideoRenderer")
            val constructor = vp9RendererClass.getConstructor(
                Long::class.javaPrimitiveType,
                Handler::class.java,
                VideoRendererEventListener::class.java,
                Int::class.javaPrimitiveType
            )
            val renderer = constructor.newInstance(
                syncAllowedJoiningTimeMs,
                eventHandler,
                eventListener,
                MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
            ) as Renderer
            out.add(extensionRendererIndex++, renderer)
        } catch (e: ClassNotFoundException) {
            // VP9 扩展不可用
        } catch (e: Exception) {
            // 忽略其他异常
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: androidx.media3.exoplayer.audio.AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>
    ) {
        // 先添加硬件音频解码器
        out.add(
            MediaCodecAudioRenderer(
                context,
                mediaCodecSelector,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                audioSink
            )
        )

        // 然后添加软件音频解码器（FFmpeg、Opus 等）
        if (extensionRendererMode == EXTENSION_RENDERER_MODE_OFF) {
            return
        }

        var extensionRendererIndex = out.size
        if (extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER) {
            extensionRendererIndex--
        }

        try {
            // 添加 FFmpeg 音频渲染器
            val ffmpegAudioRendererClass =
                Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")
            val constructor = ffmpegAudioRendererClass.getConstructor(
                Handler::class.java,
                AudioRendererEventListener::class.java,
                androidx.media3.exoplayer.audio.AudioSink::class.java
            )
            val renderer = constructor.newInstance(
                eventHandler,
                eventListener,
                audioSink
            ) as Renderer
            out.add(extensionRendererIndex++, renderer)
        } catch (e: ClassNotFoundException) {
            // FFmpeg 扩展不可用
        } catch (e: Exception) {
            // 忽略其他异常
        }

        try {
            // 添加 Opus 音频渲染器
            val opusRendererClass =
                Class.forName("androidx.media3.decoder.opus.LibopusAudioRenderer")
            val constructor = opusRendererClass.getConstructor(
                Handler::class.java,
                AudioRendererEventListener::class.java,
                androidx.media3.exoplayer.audio.AudioSink::class.java
            )
            val renderer = constructor.newInstance(
                eventHandler,
                eventListener,
                audioSink
            ) as Renderer
            out.add(extensionRendererIndex++, renderer)
        } catch (e: ClassNotFoundException) {
            // Opus 扩展不可用
        } catch (e: Exception) {
            // 忽略其他异常
        }
    }
}
