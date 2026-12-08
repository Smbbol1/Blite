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
    var isListening: Boolean = false
        private set

    fun toggleListening() {
        if (isListening) {
            stop()
        } else {
            start()
        }
    }

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onErrorReport("Reconocimiento de voz no disponible en este dispositivo.")
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListening = true
                        onListeningState(true, "Escuchando voz...")
                    }
                    override fun onBeginningOfSpeech() {
                        onListeningState(true, "Habla ahora...")
                    }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        onListeningState(true, "Transcribiendo...")
                    }
                    override fun onError(error: Int) {
                        isListening = false
                        onListeningState(false, "")
                        if (error != SpeechRecognizer.ERROR_CLIENT &&
                            error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            onErrorReport("Error de voz (código $error)")
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        isListening = false
                        onListeningState(false, "")
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) onResultText(text)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty()
                        if (partial.isNotEmpty()) onListeningState(true, partial)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            isListening = false
            onListeningState(false, "")
            onErrorReport("Fallo al iniciar micrófono: ${e.message}")
        }
    }

    fun stop() {
        isListening = false
        onListeningState(false, "")
        try {
            recognizer?.stopListening()
        } catch (_: Exception) { }
    }

    fun destroy() {
        isListening = false
        try {
            recognizer?.destroy()
        } catch (_: Exception) { }
        recognizer = null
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
