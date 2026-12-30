package app.cosmistream.android

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import java.io.ByteArrayOutputStream
import java.io.EOFException

/**
 * Matroska files call DTS-HD MA and DTS:X plain "A_DTS", and Media3 then bitstreams them as DTS: the receiver gets
 * the lossy core only. The first frame tells: the HD extension follows the core frame.
 */
internal object DtsHd {
    /** Whether [data] (a DTS frame as stored in the file) carries an HD extension substream. */
    fun isHd(data: ByteArray): Boolean {
        fun at(i: Int) = data[i].toInt() and 0xff
        fun extensionAt(i: Int) = i >= 0 && i + 4 <= data.size && at(i) == 0x64 && at(i + 1) == 0x58 && at(i + 2) == 0x20 && at(i + 3) == 0x25
        if (extensionAt(0)) return true
        // A 16-bit big-endian core frame: its size is in the header; the extension starts on the next 4-byte step.
        if (data.size < 10 || at(0) != 0x7f || at(1) != 0xfe || at(2) != 0x80 || at(3) != 0x01) return false
        val size = ((at(5) and 0x03 shl 12) or (at(6) shl 4) or (at(7) shr 4)) + 1
        return (size..size + 3).any { extensionAt(it) }
    }

    /** [inner]'s extractors, with Matroska's DTS tracks named for what they hold. */
    @androidx.annotation.OptIn(UnstableApi::class)
    class Factory(private val inner: ExtractorsFactory) : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> = wrap(inner.createExtractors())

        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
            wrap(inner.createExtractors(uri, responseHeaders))

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun experimentalSetTextTrackTranscodingEnabled(enabled: Boolean): ExtractorsFactory =
            apply { inner.experimentalSetTextTrackTranscodingEnabled(enabled) }

        override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory =
            apply { inner.setSubtitleParserFactory(subtitleParserFactory) }

        override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecs: Int): ExtractorsFactory =
            apply { inner.experimentalSetCodecsToParseWithinGopSampleDependencies(codecs) }

        private fun wrap(all: Array<Extractor>): Array<Extractor> =
            Array(all.size) { i -> if (all[i].underlyingImplementation is MatroskaExtractor) Matroska(all[i]) else all[i] }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private class Matroska(private val inner: Extractor) : Extractor by inner {
        private val peeks = ArrayList<Peek>()

        override fun seek(position: Long, timeUs: Long) {
            // A frame cut off by the seek isn't the start of the next one.
            peeks.forEach { it.forget() }
            inner.seek(position, timeUs)
        }

        override fun getSniffFailureDetails() = inner.sniffFailureDetails
        override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation

        override fun init(output: ExtractorOutput) = inner.init(object : ExtractorOutput by output {
            override fun track(id: Int, type: Int): TrackOutput {
                val track = output.track(id, type)
                return if (type == C.TRACK_TYPE_AUDIO) Peek(track).also { peeks += it } else track
            }
        })
    }

    /** Holds a DTS track's format and first frame back until that frame has said which DTS it is. */
    @androidx.annotation.OptIn(UnstableApi::class)
    private class Peek(private val out: TrackOutput) : ForwardingTrackOutput(out) {
        private var held: Format? = null
        private val bytes = ByteArrayOutputStream()

        fun forget() = bytes.reset()

        override fun format(format: Format) {
            if (format.sampleMimeType == MimeTypes.AUDIO_DTS) held = format else out.format(format)
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean): Int =
            sampleData(input, length, allowEndOfInput, TrackOutput.SAMPLE_DATA_PART_MAIN)

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            if (held == null) return out.sampleData(input, length, allowEndOfInput, sampleDataPart)
            val part = ByteArray(minOf(length, 64 * 1024))
            val n = input.read(part, 0, part.size)
            if (n == C.RESULT_END_OF_INPUT) {
                if (allowEndOfInput) return n
                throw EOFException()
            }
            bytes.write(part, 0, n)
            return n
        }

        override fun sampleData(data: ParsableByteArray, length: Int) = sampleData(data, length, TrackOutput.SAMPLE_DATA_PART_MAIN)

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            if (held == null) return out.sampleData(data, length, sampleDataPart)
            val part = ByteArray(length)
            data.readBytes(part, 0, length)
            bytes.write(part)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            held?.let { format ->
                held = null
                val all = bytes.toByteArray()
                bytes.reset()
                out.format(if (isHd(all)) format.buildUpon().setSampleMimeType(MimeTypes.AUDIO_DTS_HD).build() else format)
                out.sampleData(ParsableByteArray(all), all.size)
            }
            out.sampleMetadata(timeUs, flags, size, offset, cryptoData)
        }
    }
}
