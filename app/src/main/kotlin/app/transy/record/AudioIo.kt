package app.transy.record

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import app.transy.core.AudioSource
import app.transy.core.Pcm
import app.transy.core.PcmTail
import app.transy.core.SAMPLE_RATE
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** The phone's microphone. Collect on an IO thread: reading blocks. The caller must hold RECORD_AUDIO. */
class MicSource : AudioSource {
    @SuppressLint("MissingPermission")
    override fun frames(): Flow<ShortArray> = flow {
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // Several seconds of buffer so a slow disk write never drops audio.
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, SAMPLE_RATE * 2 * 4),
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "The microphone is not available" }
            record.startRecording()
            val buffer = ShortArray(SAMPLE_RATE / 10)
            while (true) {
                val read = record.read(buffer, 0, buffer.size)
                if (read < 0) throw IOException("Microphone error $read")
                if (read > 0) emit(buffer.copyOf(read))
            }
        } finally {
            record.release()
        }
    }
}

/** Encodes raw PCM to AAC in an `.m4a` file and checks the result before the caller deletes the original. */
object Aac {
    fun encode(pcm: File, target: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val tail = PcmTail(pcm)
            val info = MediaCodec.BufferInfo()
            var track = -1
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val input = codec.dequeueInputBuffer(10_000)
                    if (input >= 0) {
                        val buffer = codec.getInputBuffer(input)!!.order(ByteOrder.LITTLE_ENDIAN)
                        val timeUs = tail.position * 1_000_000 / SAMPLE_RATE
                        val samples = tail.next(buffer.remaining() / 2)
                        buffer.asShortBuffer().put(samples)
                        inputDone = samples.isEmpty()
                        val flags = if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                        codec.queueInputBuffer(input, 0, samples.size * 2, timeUs, flags)
                    }
                }
                val output = codec.dequeueOutputBuffer(info, 10_000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (output >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(track, codec.getOutputBuffer(output)!!, info)
                    }
                    codec.releaseOutputBuffer(output, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            muxer.stop()
        } finally {
            codec.release()
            muxer.release()
        }
        verify(target, Pcm.durationMs(pcm))
    }

    private fun verify(file: File, expectedMs: Long) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val actualMs = extractor.getTrackFormat(0).getLong(MediaFormat.KEY_DURATION) / 1000
            if (abs(actualMs - expectedMs) > 500) throw IOException("Encoded audio is $actualMs ms, expected $expectedMs")
        } finally {
            extractor.release()
        }
    }
}
