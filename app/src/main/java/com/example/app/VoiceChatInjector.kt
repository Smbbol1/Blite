package com.example.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.WebView
import org.json.JSONObject
import java.util.Locale

class VoiceChatInjector(
    private val context: Context,
    private val onListeningState: (Boolean, String) -> Unit,
    private val onResultText: (String) -> Unit,
    private val onErrorReport: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    var isListening: Boolean = false
        private set
    private var keepListening: Boolean = false

    fun toggleListening() {
        if (keepListening || isListening) {
            stop()
        } else {
            keepListening = true
            start()
        }
    }

    private fun scheduleRestart() {
        if (!keepListening) return
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (keepListening) startInternal()
        }, 220)
    }

    fun start() {
        keepListening = true
        startInternal()
    }

    private fun startInternal() {
        if (!keepListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            keepListening = false
            onErrorReport("Reconocimiento de voz no disponible en este dispositivo.")
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListening = true
                        onListeningState(true, "Escuchando (toca auricular para apagar)...")
                    }
                    override fun onBeginningOfSpeech() {
                        onListeningState(true, "Habla ahora...")
                    }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        if (keepListening) onListeningState(true, "Procesando frase...")
                    }
                    override fun onError(error: Int) {
                        isListening = false
                        if (!keepListening) {
                            onListeningState(false, "")
                            return
                        }
                        if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                            error == SpeechRecognizer.ERROR_CLIENT ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                            onListeningState(true, "Escuchando (toca auricular para apagar)...")
                            scheduleRestart()
                        } else {
                            keepListening = false
                            onListeningState(false, "")
                            onErrorReport("Error de voz (código $error)")
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        isListening = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) onResultText(text)
                        if (keepListening) {
                            onListeningState(true, "Escuchando (toca auricular para apagar)...")
                            scheduleRestart()
                        } else {
                            onListeningState(false, "")
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty()
                        if (partial.isNotEmpty() && keepListening) onListeningState(true, partial)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 15000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 15000L)
            }
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            isListening = false
            keepListening = false
            onListeningState(false, "")
            onErrorReport("Fallo al iniciar micrófono: ${e.message}")
        }
    }

    fun stop() {
        keepListening = false
        isListening = false
        mainHandler.removeCallbacksAndMessages(null)
        onListeningState(false, "")
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) { }
        recognizer = null
    }

    fun destroy() {
        stop()
    }

    companion object {
        fun injectIntoWebChat(webView: WebView, spokenText: String, autoSend: Boolean) {
            val safeText = JSONObject.quote(spokenText)
            val js = """
                (function() {
                    var txt = $safeText;
                    var el = document.activeElement;
                    var isEditable = el && (
                        el.tagName === 'TEXTAREA' ||
                        (el.tagName === 'INPUT' && (!el.type || el.type === 'text' || el.type === 'search')) ||
                        el.isContentEditable
                    );
                    if (!isEditable) {
                        el = document.querySelector('textarea, div[contenteditable="true"], [role="textbox"], input[type="text"], input[type="search"]');
                    }
                    if (!el) return 'NO_INPUT';
                    el.focus();
                    if (el.isContentEditable) {
                        var cur = el.innerText || '';
                        el.innerText = cur ? (cur + ' ' + txt) : txt;
                    } else {
                        var setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value')?.set
                            || Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value')?.set;
                        var curVal = el.value || '';
                        var nextVal = curVal ? (curVal + ' ' + txt) : txt;
                        if (setter) setter.call(el, nextVal); else el.value = nextVal;
                    }
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                    if ($autoSend) {
                        setTimeout(function() {
                            var btn = document.querySelector('button[data-testid*="send"], button[aria-label*="Send"], button[aria-label*="Enviar"], button[type="submit"]');
                            if (btn && !btn.disabled) btn.click();
                        }, 250);
                    }
                    return 'OK';
                })();
            """.trimIndent()
            webView.evaluateJavascript(js, null)
        }
    }
}
