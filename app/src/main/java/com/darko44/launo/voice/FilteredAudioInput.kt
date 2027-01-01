package com.darko44.launo.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.os.ParcelFileDescriptor
import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Capture microphone PCM at 16 kHz, apply Android's hardware/platform noise
 * suppressor, then stream the cleaned audio to Android SpeechRecognizer (API 33+).
 */
class FilteredAudioInput private constructor(
    val recognizerInput: ParcelFileDescriptor,
    private val recognizerOutput: ParcelFileDescriptor,
    private val recorder: AudioRecord,
    private val suppressor: NoiseSuppressor?
) {
    private val running = AtomicBoolean(true)
    private val resourcesReleased = AtomicBoolean(false)
    private val worker = Thread({
        val buffer = ShortArray(1600)
        try {
            BufferedOutputStream(FileOutputStream(recognizerOutput.fileDescriptor), 8192).use { output ->
                while (running.get()) {
                    val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                    if (count > 0) {
                        val bytes = ByteArray(count * 2)
                        for (i in 0 until count) {
                            val sample = buffer[i].toInt()
                            bytes[i * 2] = (sample and 0xff).toByte()
                            bytes[i * 2 + 1] = ((sample shr 8) and 0xff).toByte()
                        }
                        output.write(bytes)
                        output.flush()
                    } else if (count < 0) {
                        break
                    }
                }
            }
        } catch (_: Exception) {
            // Closing the pipe is the signal that the recognizer's audio input ended.
        } finally {
            stopRecorder()
        }
    }, "LAUNO-filtered-microphone")

    fun start() {
        recorder.startRecording()
        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            "Le microphone filtré n'a pas démarré"
        }
        worker.start()
    }

    fun stop() {
        if (running.compareAndSet(true, false)) {
            try { recorder.stop() } catch (_: Exception) { }
            try { recognizerOutput.close() } catch (_: Exception) { }
        }
        try { recognizerInput.close() } catch (_: Exception) { }
        stopRecorder()
    }

    private fun stopRecorder() {
        if (!resourcesReleased.compareAndSet(false, true)) return
        try { suppressor?.release() } catch (_: Exception) { }
        try { if (recorder.state == AudioRecord.STATE_INITIALIZED) recorder.release() } catch (_: Exception) { }
    }

    companion object {
        const val SAMPLE_RATE = 16000

        fun create(context: Context): FilteredAudioInput {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            check(minBuffer > 0) { "Configuration microphone 16 kHz indisponible : $minBuffer" }
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer * 2, SAMPLE_RATE)
            )
            check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                "AudioRecord n'a pas pu initialiser le microphone"
            }
            val suppressor = if (NoiseSuppressor.isAvailable()) {
                try {
                    NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                } catch (_: Exception) { null }
            } else null
            val pipe = ParcelFileDescriptor.createPipe()
            return FilteredAudioInput(pipe[0], pipe[1], recorder, suppressor)
        }
    }
}
