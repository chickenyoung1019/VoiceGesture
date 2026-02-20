package com.voicegesture.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * SpeechRecognizerのラッパー。
 * 連続的に音声認識を行い、結果をコールバックで返す。
 */
class VoiceRecognizer(
    private val context: Context,
    private val onResult: (List<String>) -> Unit,
    private val onPartialResult: (String) -> Unit = {},
    private val onStatusChanged: (Boolean) -> Unit
) {
    companion object {
        private const val TAG = "VoiceRecognizer"
    }

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false

    private val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 20)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            Log.d(TAG, "音声認識準備完了")
            onStatusChanged(true)
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            Log.d(TAG, "音声認識エラー: $error")
            // エラー後も継続リスニング
            if (isListening) {
                restartListening()
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.filter { it.isNotEmpty() } ?: emptyList()
            if (matches.isNotEmpty()) {
                Log.d(TAG, "認識結果: ${matches.joinToString(" / ")}")
                onResult(matches)
            }
            // 結果取得後も継続リスニング
            if (isListening) {
                restartListening()
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotEmpty() } ?: return
            onPartialResult(partial)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    fun start() {
        if (isListening) return
        isListening = true
        createAndStartRecognizer()
    }

    fun stop() {
        isListening = false
        onStatusChanged(false)
        destroyRecognizer()
    }

    private fun createAndStartRecognizer() {
        destroyRecognizer()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(listener)
            it.startListening(recognizerIntent)
        }
    }

    private fun destroyRecognizer() {
        speechRecognizer?.apply {
            cancel()
            destroy()
        }
        speechRecognizer = null
    }

    private fun restartListening() {
        // 少し遅延を入れてから再開（連続エラー防止）
        Handler(Looper.getMainLooper()).postDelayed({
            if (isListening) {
                createAndStartRecognizer()
            }
        }, 200)
    }
}
