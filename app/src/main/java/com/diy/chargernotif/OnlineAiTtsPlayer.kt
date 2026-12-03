package com.diy.chargernotif

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

class OnlineAiTtsPlayer(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null

    fun playCustomUri(
        uriString: String,
        onComplete: () -> Unit,
        onError: () -> Unit
    ) {
        if (uriString.isBlank()) {
            onError()
            return
        }

        mainHandler.post {
            try {
                releasePlayer()
                val uri = Uri.parse(uriString)
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(context, uri)
                    setOnCompletionListener {
                        releasePlayer()
                        onComplete()
                    }
                    setOnErrorListener { _, _, _ ->
                        releasePlayer()
                        onError()
                        true
                    }
                    prepareAsync()
                    setOnPreparedListener { start() }
                }
                mediaPlayer = player
            } catch (_: Exception) {
                releasePlayer()
                onError()
            }
        }
    }

    fun speakOnlineAi(
        text: String,
        prefs: PrefsManager,
        onComplete: () -> Unit,
        onFallbackLocal: () -> Unit
    ) {
        executor.execute {
            val cacheFile = File(context.cacheDir, "ai_tts_${System.currentTimeMillis()}.mp3")
            val success = try {
                if (prefs.onlineAiProvider == PrefsManager.AI_PROVIDER_ELEVENLABS &&
                    prefs.elevenLabsApiKey.isNotBlank()
                ) {
                    downloadElevenLabsAudio(
                        text = text,
                        apiKey = prefs.elevenLabsApiKey,
                        voiceId = prefs.elevenLabsVoiceId.ifBlank { "21m00Tcm4TlvDq8ikWAM" },
                        outFile = cacheFile
                    )
                } else {
                    downloadGoogleIndonesiaAudio(text = text, outFile = cacheFile)
                }
            } catch (_: Exception) {
                false
            }

            if (!success || !cacheFile.exists() || cacheFile.length() < 256L) {
                cacheFile.delete()
                mainHandler.post { onFallbackLocal() }
                return@execute
            }

            mainHandler.post {
                playLocalCachedFile(
                    file = cacheFile,
                    onComplete = {
                        cacheFile.delete()
                        onComplete()
                    },
                    onError = {
                        cacheFile.delete()
                        onFallbackLocal()
                    }
                )
            }
        }
    }

    private fun downloadGoogleIndonesiaAudio(text: String, outFile: File): Boolean {
        val trimmed = text.take(200)
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val endpoint = "https://translate.google.com/translate_tts?ie=UTF-8&tl=id&client=tw-ob&q=$encoded"

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 7000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
        }

        return try {
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                true
            } else {
                false
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadElevenLabsAudio(
        text: String,
        apiKey: String,
        voiceId: String,
        outFile: File
    ): Boolean {
        val endpoint = "https://api.elevenlabs.io/v1/text-to-speech/$voiceId"
        val payload = JSONObject().apply {
            put("text", text)
            put("model_id", "eleven_multilingual_v2")
            put("voice_settings", JSONObject().apply {
                put("stability", 0.35)
                put("similarity_boost", 0.80)
                put("style", 0.65)
            })
        }.toString()

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 6000
            readTimeout = 10000
            setRequestProperty("xi-api-key", apiKey)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "audio/mpeg")
        }

        return try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                true
            } else {
                false
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun playLocalCachedFile(
        file: File,
        onComplete: () -> Unit,
        onError: () -> Unit
    ) {
        try {
            releasePlayer()
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    releasePlayer()
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    releasePlayer()
                    onError()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
        } catch (_: Exception) {
            releasePlayer()
            onError()
        }
    }

    fun releasePlayer() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    fun shutdown() {
        releasePlayer()
        executor.shutdownNow()
    }
}
