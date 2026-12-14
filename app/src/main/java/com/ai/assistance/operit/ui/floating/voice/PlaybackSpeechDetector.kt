package com.ai.assistance.operit.ui.floating.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.os.SystemClock
import com.ai.assistance.operit.api.speech.OnnxSileroVad
import com.ai.assistance.operit.util.AppLogger
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Detects speech over playback without sending microphone audio to the recognizer. */
internal class PlaybackSpeechDetector(private val context: Context) {
    private companion object {
        const val TAG = "PlaybackSpeechDetector"
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 512
        const val REQUIRED_FRAMES = 7
        const val PREROLL_FRAMES = 8
        const val MIN_MEAN_AMPLITUDE = 320
    }

    @SuppressLint("MissingPermission") // Voice conversation already requires microphone permission.
    suspend fun awaitSpeech(): ShortArray? = withContext(Dispatchers.IO) {
        if (!AcousticEchoCanceler.isAvailable()) return@withContext null
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, format)
        if (minimum <= 0) return@withContext null

        var recorder: AudioRecord? = null
        var echoCanceler: AcousticEchoCanceler? = null
        try {
            val capture = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE, channel, format, maxOf(minimum, FRAME_SAMPLES * 4),
            )
            recorder = capture
            if (capture.state != AudioRecord.STATE_INITIALIZED) return@withContext null
            val effect = AcousticEchoCanceler.create(capture.audioSessionId) ?: return@withContext null
            echoCanceler = effect
            if (effect.setEnabled(true) != AudioEffect.SUCCESS || !effect.enabled) return@withContext null

            OnnxSileroVad(
                context,
                mode = OnnxSileroVad.Mode.VERY_AGGRESSIVE,
                speechDurationMs = 0,
                silenceDurationMs = 0,
            ).use { vad ->
                capture.startRecording()
                if (capture.recordingState != AudioRecord.RECORDSTATE_RECORDING) return@withContext null
                val frame = ShortArray(FRAME_SAMPLES)
                val recentFrames = ArrayDeque<ShortArray>(PREROLL_FRAMES + REQUIRED_FRAMES)
                var filled = 0
                var speechFrames = 0
                // Let the platform echo canceller settle before enabling interruption.
                val enableAt = SystemClock.elapsedRealtime() + 250L
                while (isActive) {
                    val length = capture.read(frame, filled, frame.size - filled, AudioRecord.READ_NON_BLOCKING)
                    if (length < 0) return@withContext null
                    filled += length
                    if (filled < frame.size) {
                        delay(10)
                        continue
                    }
                    filled = 0
                    if (SystemClock.elapsedRealtime() < enableAt) continue
                    if (recentFrames.size == PREROLL_FRAMES + REQUIRED_FRAMES) recentFrames.removeFirst()
                    recentFrames.addLast(frame.copyOf())
                    val voiced = vad.isSpeech(frame)
                    val mean = frame.sumOf { abs(it.toInt()) } / FRAME_SAMPLES
                    if (voiced && mean >= MIN_MEAN_AMPLITUDE) {
                        speechFrames++
                        if (speechFrames == REQUIRED_FRAMES) {
                            val onset = ShortArray(recentFrames.size * FRAME_SAMPLES)
                            recentFrames.forEachIndexed { index, samples ->
                                samples.copyInto(onset, index * FRAME_SAMPLES)
                            }
                            return@withContext onset
                        }
                    } else {
                        speechFrames = 0
                    }
                }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Unable to monitor for interruption", e)
            null
        } finally {
            try {
                echoCanceler?.release()
            } finally {
                recorder?.release()
            }
        }
    }
}
