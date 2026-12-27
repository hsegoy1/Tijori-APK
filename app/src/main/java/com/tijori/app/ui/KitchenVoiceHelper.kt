package com.tijori.app.ui

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

/**
 * Handles AAC/M4A voice-note recording for Gemini multimodal Nepali-English audio understanding
 * plus hands-free TextToSpeech spoken replies (with mute/stop control).
 */
class KitchenVoiceHelper(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var activeFile: File? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    fun startRecording(): Boolean {
        if (_isRecording.value) return true
        return try {
            val dir = File(context.cacheDir, "voice").apply { mkdirs() }
            val out = File(dir, "kvoice_${System.currentTimeMillis()}.m4a")
            val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            r.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64_000)
                setAudioSamplingRate(16_000)
                setMaxDuration(45_000)
                setOutputFile(out.absolutePath)
                prepare()
                start()
            }
            recorder = r
            activeFile = out
            _isRecording.value = true
            true
        } catch (ignored: Exception) {
            cancelRecording()
            false
        }
    }

    fun stopRecordingToBase64(): Pair<String, String>? {
        val f = activeFile
        val r = recorder
        recorder = null
        activeFile = null
        _isRecording.value = false
        try {
            r?.stop()
        } catch (ignored: Exception) {
            try { r?.reset() } catch (ignored2: Exception) {}
            try { r?.release() } catch (ignored2: Exception) {}
            f?.delete()
            return null
        }
        try { r?.release() } catch (ignored: Exception) {}
        return try {
            if (f != null && f.exists() && f.length() > 400L) {
                val bytes = f.readBytes()
                f.delete()
                Base64.encodeToString(bytes, Base64.NO_WRAP) to "audio/mp4"
            } else {
                f?.delete()
                null
            }
        } catch (ignored: Exception) {
            f?.delete()
            null
        }
    }

    fun cancelRecording() {
        val r = recorder
        val f = activeFile
        recorder = null
        activeFile = null
        _isRecording.value = false
        try { r?.stop() } catch (ignored: Exception) {}
        try { r?.reset() } catch (ignored: Exception) {}
        try { r?.release() } catch (ignored: Exception) {}
        f?.delete()
    }

    private fun hasDevanagari(text: String): Boolean = text.any { ch -> ch in '\u0900'..'\u097F' }

    private fun pickLocaleForText(text: String): Locale {
        val engine = tts ?: return Locale.US
        val candidates = if (hasDevanagari(text)) {
            listOf(Locale("ne", "NP"), Locale("hi", "IN"), Locale("en", "IN"), Locale.US)
        } else {
            listOf(Locale("en", "IN"), Locale.US)
        }
        for (loc in candidates) {
            val res = try {
                engine.isLanguageAvailable(loc)
            } catch (ignored: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (res >= TextToSpeech.LANG_AVAILABLE) return loc
        }
        return Locale.US
    }

    private fun ensureTts(onReady: () -> Unit) {
        if (ttsReady && tts != null) {
            onReady()
            return
        }
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                try {
                    tts?.language = pickLocaleForText("hello")
                    tts?.setSpeechRate(1.05f)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) { _isSpeaking.value = true }
                        override fun onDone(utteranceId: String?) { _isSpeaking.value = false }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { _isSpeaking.value = false }
                    })
                    onReady()
                } catch (ignored: Exception) {
                    _isSpeaking.value = false
                }
            }
        }
    }

    fun speak(text: String) {
        val clean = text.replace(Regex("[*_#`]+"), "").trim().take(360)
        if (clean.isBlank()) return
        ensureTts {
            try {
                try { tts?.language = pickLocaleForText(clean) } catch (ignored: Exception) {}
                _isSpeaking.value = true
                tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "kchef_${System.currentTimeMillis()}")
            } catch (ignored: Exception) {
                _isSpeaking.value = false
            }
        }
    }

    fun stopSpeaking() {
        try { tts?.stop() } catch (ignored: Exception) {}
        _isSpeaking.value = false
    }

    fun release() {
        cancelRecording()
        stopSpeaking()
        try { tts?.shutdown() } catch (ignored: Exception) {}
        tts = null
        ttsReady = false
    }
}
