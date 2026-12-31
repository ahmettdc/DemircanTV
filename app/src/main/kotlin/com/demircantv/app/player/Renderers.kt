package com.demircantv.app.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegAudioRenderer

/**
 * The device's own decoders first; FFmpeg after them for the audio they cannot decode. Films and
 * series with several audio tracks often carry AC3, E-AC3 or DTS, which tablets usually lack: the
 * player then had no audio track it could play and stayed silent.
 */
@OptIn(UnstableApi::class)
class Renderers(context: Context) : DefaultRenderersFactory(context) {

    init {
        setEnableDecoderFallback(true)
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
        try {
            out += FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
        } catch (_: LinkageError) {
            // No FFmpeg for this device's CPU: the platform decoders still work.
        }
    }
}
