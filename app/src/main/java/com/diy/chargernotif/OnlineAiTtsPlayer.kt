package com.diy.chargernotif

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

class OnlineAiTtsPlayer(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null

    fun playCustomUri(
        uriString: String,
        speed: Float = 1.0f,
        pitch: Float = 1.0f,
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
                    setOnPreparedListener { mp ->
                        applySpeedAndPitch(mp, speed, pitch)
                        mp.start()
                    }
                    prepareAsync()
                }
                mediaPlayer = player
            } catch (_: Exception) {
                releasePlayer()
                onError()
            }
        }
    }

    /**
     * Render 1x (termasuk auto-translate jika aktif) dan simpan di permanent cache internal.
     * Pemutaran berikutnya dengan teks & bahasa yang sama berjalan 100% offline dan instan.
     */
    fun speakOnlineAi(
        text: String,
        prefs: PrefsManager,
        onComplete: () -> Unit,
        onFallbackLocal: (String) -> Unit
    ) {
        val speed = prefs.voiceSpeed
        val pitch = prefs.voicePitch
        val provider = prefs.onlineAiProvider
        val voiceId = prefs.elevenLabsVoiceId.ifBlank { "21m00Tcm4TlvDq8ikWAM" }
        val apiKey = prefs.elevenLabsApiKey
        val targetLang = prefs.ttsLanguageCode.ifBlank { "id" }
        val shouldTranslate = prefs.autoTranslateTts && !targetLang.equals("id", ignoreCase = true)

        val cacheDir = File(context.filesDir, "tts_cache").apply { mkdirs() }
        val cacheKey = sha256("${provider}_${voiceId}_${targetLang}_${shouldTranslate}_$text")
        val cachedFile = File(cacheDir, "$cacheKey.mp3")

        // Jika sudah pernah dirender sebelumnya, langsung putar tanpa internet!
        if (cachedFile.exists() && cachedFile.length() >= 256L) {
            mainHandler.post {
                playLocalFile(
                    file = cachedFile,
                    speed = speed,
                    pitch = pitch,
                    onComplete = onComplete,
                    onError = {
                        cachedFile.delete()
                        onFallbackLocal(text)
                    }
                )
            }
            return
        }

        executor.execute {
            val finalText = if (shouldTranslate) {
                translateText(text, targetLang) ?: text
            } else {
                text
            }

            val tempFile = File(cacheDir, "tmp_$cacheKey.mp3")
            val success = try {
                if (provider == PrefsManager.AI_PROVIDER_ELEVENLABS && apiKey.isNotBlank()) {
                    downloadElevenLabsAudio(
                        text = finalText,
                        apiKey = apiKey,
                        voiceId = voiceId,
                        outFile = tempFile
                    )
                } else {
                    downloadGoogleTtsAudio(
                        text = finalText,
                        langCode = targetLang,
                        outFile = tempFile
                    )
                }
            } catch (_: Exception) {
                false
            }

            if (!success || !tempFile.exists() || tempFile.length() < 256L) {
                tempFile.delete()
                mainHandler.post { onFallbackLocal(finalText) }
                return@execute
            }

            tempFile.renameTo(cachedFile)

            mainHandler.post {
                playLocalFile(
                    file = cachedFile,
                    speed = speed,
                    pitch = pitch,
                    onComplete = onComplete,
                    onError = {
                        cachedFile.delete()
                        onFallbackLocal(finalText)
                    }
                )
            }
        }
    }

    /**
     * Menerjemahkan kalimat secara otomatis ke bahasa target (ja, en, ko, jv, su)
     * menggunakan endpoint Google Translate sebelum dirender menjadi suara.
     */
    fun translateText(sourceText: String, targetLang: String): String? {
        if (targetLang.equals("id", ignoreCase = true) || sourceText.isBlank()) return sourceText
        val encoded = URLEncoder.encode(sourceText, "UTF-8")
        val endpoint =
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$encoded"

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4500
            readTimeout = 6000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
        }

        return try {
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val rootArray = JSONArray(body)
                val sentencesArray = rootArray.optJSONArray(0) ?: return null
                val sb = StringBuilder()
                for (i in 0 until sentencesArray.length()) {
                    val part = sentencesArray.optJSONArray(i)?.optString(0) ?: ""
                    sb.append(part)
                }
                sb.toString().trim().takeIf { it.isNotBlank() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun clearTtsCache() {
        try {
            val cacheDir = File(context.filesDir, "tts_cache")
            cacheDir.listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    private fun downloadGoogleTtsAudio(text: String, langCode: String, outFile: File): Boolean {
        val trimmed = text.take(220)
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val endpoint =
            "https://translate.google.com/translate_tts?ie=UTF-8&tl=$langCode&client=tw-ob&q=$encoded"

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
                put("stability", 0.30)
                put("similarity_boost", 0.80)
                put("style", 0.75)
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

    private fun playLocalFile(
        file: File,
        speed: Float,
        pitch: Float,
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
                applySpeedAndPitch(this, speed, pitch)
                start()
            }
            mediaPlayer = player
        } catch (_: Exception) {
            releasePlayer()
            onError()
        }
    }

    private fun applySpeedAndPitch(mp: MediaPlayer, speed: Float, pitch: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val params = PlaybackParams().apply {
                    this.speed = speed.coerceIn(0.7f, 2.0f)
                    this.pitch = pitch.coerceIn(0.7f, 1.6f)
                }
                mp.playbackParams = params
            } catch (_: Exception) {
            }
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(24)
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
