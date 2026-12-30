package app.cosmistream.android

import android.content.Context
import android.os.Handler
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * ExoPlayer's renderers under the audio settings. The platform's decoders and passthrough come first; the FFmpeg
 * audio decoder (TrueHD, DTS on devices without their own) takes what is left, so such files stay on ExoPlayer.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class CosmiRenderersFactory(
    context: Context,
    val passthrough: Boolean,
    private val stereo: Boolean,
) : DefaultRenderersFactory(context) {
    /** The sink, when it may bitstream. */
    var bitstream: BitstreamSwitch? = null
        private set

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        setEnableDecoderFallback(true)
    }

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
        // Without a context the sink assumes no passthrough at all: everything is decoded to PCM.
        @Suppress("DEPRECATION")
        val builder = if (passthrough) DefaultAudioSink.Builder(context) else DefaultAudioSink.Builder()
        if (stereo) builder.setAudioProcessors(arrayOf<AudioProcessor>(downmix()))
        val sink = builder
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
        return if (passthrough) BitstreamSwitch(sink).also { bitstream = it } else sink
    }

    private fun downmix() = ChannelMixingAudioProcessor().apply {
        for (n in 1..2) putChannelMixingMatrix(ChannelMixingMatrix(n, n, FloatArray(n * n) { if (it % (n + 1) == 0) 1f else 0f }))
        for (n in 3..8) putChannelMixingMatrix(ChannelMixingMatrix(n, 2, AudioOutput.stereoMix(n)))
    }

    // Only the audio decoder of the extension is wanted.
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        super.buildVideoRenderers(context, EXTENSION_RENDERER_MODE_OFF, mediaCodecSelector, enableDecoderFallback,
            eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
    }

    /** A bitstream can't be sped up: while the speed isn't 1×, [pcmOnly] makes the renderers decode instead. */
    class BitstreamSwitch(sink: AudioSink) : ForwardingAudioSink(sink) {
        @Volatile var pcmOnly = false

        private fun refused(format: Format) = pcmOnly && format.sampleMimeType != MimeTypes.AUDIO_RAW

        override fun supportsFormat(format: Format): Boolean = !refused(format) && super.supportsFormat(format)

        override fun getFormatSupport(format: Format): Int =
            if (refused(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
    }
}
