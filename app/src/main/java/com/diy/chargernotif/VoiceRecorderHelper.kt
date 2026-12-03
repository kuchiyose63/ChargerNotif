package com.diy.chargernotif

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class VoiceRecorderHelper(private val context: Context) {

    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null
    private var echoCanceler: AcousticEchoCanceler? = null

    @Volatile
    private var isRecording = false
    private var recordThread: Thread? = null
    private var pcmBuffer = ByteArrayOutputStream()

    fun isCurrentlyRecording(): Boolean = isRecording

    @SuppressLint("MissingPermission")
    fun startRecording(onError: (String) -> Unit): Boolean {
        if (isRecording) return true

        val sampleRate = 44100
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)

        if (minBufSize <= 0) {
            onError("Perangkat tidak mendukung perekaman audio")
            return false
        }

        val bufferSize = max(minBufSize * 2, 4096)

        return try {
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                channelConfig,
                audioFormat,
                bufferSize
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                onError("Gagal menginisialisasi mikrofon")
                return false
            }

            val sessionId = recorder.audioSessionId
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
            if (AutomaticGainControl.isAvailable()) {
                agc = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }

            pcmBuffer = ByteArrayOutputStream()
            audioRecord = recorder
            isRecording = true
            recorder.startRecording()

            recordThread = Thread {
                val readChunk = ByteArray(bufferSize)
                while (isRecording) {
                    val read = recorder.read(readChunk, 0, readChunk.size)
                    if (read > 0) {
                        synchronized(pcmBuffer) {
                            pcmBuffer.write(readChunk, 0, read)
                        }
                    }
                }
            }.apply { start() }

            true
        } catch (e: Exception) {
            releaseHardware()
            onError("Error mikrofon: ${e.message ?: "Tidak diketahui"}")
            false
        }
    }

    /**
     * Menghentikan rekaman, menerapkan normalisasi kejernihan (vocal clarity boost),
     * dan menyimpannya ke file WAV permanen di internal storage aplikasi.
     */
    fun stopAndSave(slotKey: String): Uri? {
        if (!isRecording) return null
        isRecording = false

        try {
            recordThread?.join(1000L)
        } catch (_: InterruptedException) {
        }

        releaseHardware()

        val rawBytes: ByteArray = synchronized(pcmBuffer) {
            pcmBuffer.toByteArray()
        }
        if (rawBytes.size < 2048) return null

        val enhancedPcm = enhanceVocalClarity(rawBytes)

        val dir = File(context.filesDir, "recorded_voices").apply { mkdirs() }
        val outFile = File(dir, "voice_${slotKey}_${System.currentTimeMillis()}.wav")

        return try {
            writeWavFile(outFile, enhancedPcm, 44100, 1, 16)
            Uri.fromFile(outFile)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * DSP ringan: High-pass filter sederhana (hilangkan dengung rendah) + normalisasi puncak vokal
     */
    private fun enhanceVocalClarity(pcmBytes: ByteArray): ByteArray {
        val sampleCount = pcmBytes.size / 2
        if (sampleCount <= 0) return pcmBytes

        val samples = ShortArray(sampleCount)
        ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)

        val filtered = FloatArray(sampleCount)
        var prevInput = 0f
        var prevOutput = 0f
        val alpha = 0.96f // High-pass ~140Hz untuk memangkas suara angin/kipas/dengung

        var maxPeak = 1f
        for (i in 0 until sampleCount) {
            val cur = samples[i].toFloat()
            val hp = alpha * (prevOutput + cur - prevInput)
            prevInput = cur
            prevOutput = hp
            filtered[i] = hp
            val absVal = abs(hp)
            if (absVal > maxPeak) maxPeak = absVal
        }

        // Normalisasi agar volume vokal konsisten dan jernih (~88% headroom)
        val targetPeak = 28500f
        val gain = (targetPeak / maxPeak).coerceIn(1.0f, 4.5f)

        val outBytes = ByteArray(sampleCount * 2)
        val outBuf = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            val boosted = (filtered[i] * gain).roundToInt().coerceIn(-32767, 32767).toShort()
            outBuf.putShort(boosted)
        }
        return outBytes
    }

    private fun writeWavFile(
        file: File,
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataSize = pcmData.size
        val chunkSize = 36 + dataSize

        FileOutputStream(file).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(chunkSize)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1.toShort()) // PCM
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort((channels * bitsPerSample / 8).toShort())
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataSize)
            }
            out.write(header.array())
            out.write(pcmData)
        }
    }

    private fun releaseHardware() {
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {
        }
        try {
            agc?.release()
        } catch (_: Exception) {
        }
        try {
            echoCanceler?.release()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        noiseSuppressor = null
        agc = null
        echoCanceler = null
        audioRecord = null
    }
}
