package com.iqra.app.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * محرك احتياطي عند تعذر Tilawa (تنزيل/جهاز): تعرف كلام أندرويد العام.
 * لا يكسر البوابة الصارمة: الكلمات المنطوقة تُطابَق متوقعًا مقابل منطوق
 * كلمة كلمة بالترتيب في شاشة القراءة، والتخطي لا يتقدم ولا يكسب.
 */
class FallbackRecognizer(
    private val context: Context,
    private val onWords: (List<String>) -> Unit,
    private val onUnavailable: () -> Unit,
) {
    private var recognizer: SpeechRecognizer? = null
    private var active = false

    fun start(): Boolean {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onUnavailable()
            return false
        }
        active = true
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val texts = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                texts.firstOrNull()?.let { onWords(it.split(Regex("\\s+"))) }
                restart()
            }

            override fun onPartialResults(partial: Bundle?) {
                val texts = partial
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                texts.firstOrNull()?.let { onWords(it.split(Regex("\\s+"))) }
            }

            override fun onError(error: Int) {
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    active = false
                    onUnavailable()
                } else restart()
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        listen()
        return true
    }

    private fun listen() {
        if (!active) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // النت الضعيف/المقطوع ما يوقفش الميكروفون (أحمد 1.0.24)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        runCatching { recognizer?.startListening(intent) }
    }

    private fun restart() {
        if (!active) return
        runCatching { recognizer?.cancel() }
        listen()
    }

    /** كتم مؤقت أثناء سماع القارئ: لا تعرف ولا إعادة تشغيل حتى الاستئناف */
    fun pause() {
        active = false
        runCatching { recognizer?.cancel() }
    }

    fun resume() {
        if (recognizer == null) return
        active = true
        listen()
    }

    fun stop() {
        // إيقاف نهائي: لا restart بعدها أبدًا (active=false أولًا)
        active = false
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}
