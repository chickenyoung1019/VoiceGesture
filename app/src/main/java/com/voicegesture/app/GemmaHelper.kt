package com.voicegesture.app

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Gemma 3 1B オンデバイス推論ラッパー。
 * 音声認識結果をLLMに渡し、自然言語で解釈した結果を返す。
 */
class GemmaHelper(private val context: Context) {

    companion object {
        private const val TAG = "GemmaHelper"
        const val MODEL_PATH = "/data/local/tmp/gemma3.task"

        private val SYSTEM_PROMPT = """
            あなたはAndroidスマートフォンの音声操作アシスタントです。
            ユーザーの音声入力を解釈して、何をしようとしているか日本語で簡潔に答えてください。
            操作の意図が明確な場合はその内容を、不明な場合は正直に「わかりません」と答えてください。
        """.trimIndent()
    }

    private var inference: LlmInference? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun init(onReady: () -> Unit, onError: (String) -> Unit) {
        scope.launch {
            try {
                Log.d(TAG, "Gemmaモデル読み込み開始: $MODEL_PATH")
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(MODEL_PATH)
                    .setMaxTokens(256)
                    .build()
                inference = LlmInference.createFromOptions(context, options)
                Log.d(TAG, "Gemmaモデル読み込み完了")
                withContext(Dispatchers.Main) { onReady() }
            } catch (e: Throwable) {
                Log.e(TAG, "Gemmaモデル読み込みエラー: ${e::class.simpleName}: ${e.message}")
                withContext(Dispatchers.Main) { onError("${e::class.simpleName}: ${e.message}") }
            }
        }
    }

    fun generate(userText: String, onResult: (String) -> Unit) {
        val inf = inference ?: run {
            onResult("Gemma未初期化")
            return
        }
        scope.launch {
            try {
                val prompt = buildPrompt(userText)
                val result = inf.generateResponse(prompt)
                withContext(Dispatchers.Main) { onResult(result) }
            } catch (e: Exception) {
                Log.e(TAG, "生成エラー: ${e.message}")
                withContext(Dispatchers.Main) { onResult("エラー: ${e.message}") }
            }
        }
    }

    private fun buildPrompt(userText: String): String {
        return "<start_of_turn>user\n$SYSTEM_PROMPT\n\n音声入力: 「$userText」<end_of_turn>\n<start_of_turn>model\n"
    }

    fun close() {
        scope.cancel()
        inference?.close()
        inference = null
    }
}
