package com.voicegesture.app

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession

/**
 * Gemma3を使って音声クエリと画面要素をマッチングする。
 * モデルファイルは /data/local/tmp/llm/gemma3-270m-it-q8.task に配置済みであること。
 */
class LlmMatcher(context: Context) {

    companion object {
        private const val TAG = "LlmMatcher"
        private const val MODEL_PATH = "/data/local/tmp/llm/gemma3-270m-it-q8.task"
    }

    private val llmInference: LlmInference? = try {
        val options = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(MODEL_PATH)
            .setMaxTokens(64)
            .build()
        LlmInference.createFromOptions(context, options).also {
            Log.d(TAG, "Gemma3 初期化完了")
        }
    } catch (e: Exception) {
        Log.e(TAG, "Gemma3 初期化失敗: ${e.message}")
        null
    }

    val isAvailable: Boolean get() = llmInference != null

    /**
     * 音声クエリに最も近い要素テキストを返す。
     * 一致なしの場合は null を返す。
     */
    fun findBestMatch(query: String, candidates: List<String>): String? {
        val llm = llmInference ?: return null
        if (candidates.isEmpty()) return null

        val list = candidates.mapIndexed { i, text -> "${i + 1}. $text" }.joinToString("\n")
        val prompt = """以下の選択肢から「$query」に最も近いものの番号だけを答えてください。一致しなければ0と答えてください。

$list

番号:"""

        return try {
            val session = LlmInferenceSession.createFromOptions(
                llm,
                LlmInferenceSession.LlmInferenceSessionOptions.builder().build()
            )
            session.addQueryChunk(prompt)
            val response = session.generateResponse().trim()
            session.close()

            Log.d(TAG, "LLMレスポンス: \"$response\" (クエリ: $query, 候補: $candidates)")

            val number = response.firstOrNull { it.isDigit() }?.digitToInt() ?: 0
            if (number in 1..candidates.size) candidates[number - 1] else null
        } catch (e: Exception) {
            Log.e(TAG, "LLM推論失敗: ${e.message}")
            null
        }
    }

    fun close() {
        llmInference?.close()
    }
}
