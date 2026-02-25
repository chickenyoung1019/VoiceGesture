package com.voicegesture.app

import android.util.Log
import com.atilika.kuromoji.ipadic.Tokenizer

/** kuromoji-ipadicを使った日本語テキスト→ひらがな変換ユーティリティ */
object KanaConverter {

    private const val TAG = "KanaConverter"

    @Volatile
    private var tokenizer: Tokenizer? = null

    /** バックグラウンドスレッドで辞書を初期化する（1〜3秒かかるためサービス起動時に呼ぶこと） */
    fun init(onReady: (() -> Unit)? = null) {
        Thread {
            try {
                tokenizer = Tokenizer()
                Log.d(TAG, "kuromoji初期化完了")
                onReady?.invoke()
            } catch (e: Exception) {
                Log.e(TAG, "kuromoji初期化失敗", e)
            }
        }.start()
    }

    /**
     * テキストをひらがなに変換する。
     * kuromoji未初期化時はカタカナ→ひらがなのフォールバックのみ行う。
     */
    fun toHiragana(text: String): String {
        val t = tokenizer
        return if (t != null) {
            try {
                val tokens = t.tokenize(text)
                tokens.joinToString("") { token ->
                    val reading = token.reading
                    if (reading.isNullOrEmpty() || reading == "*") {
                        katakanaToHiragana(token.surface)
                    } else {
                        katakanaToHiragana(reading)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "トークナイズ失敗、フォールバック使用", e)
                katakanaToHiragana(text)
            }
        } else {
            // 辞書未ロード時: カタカナ→ひらがなのみ
            katakanaToHiragana(text)
        }
    }

    /** カタカナをひらがなに変換する（Unicode差分を利用） */
    fun katakanaToHiragana(text: String): String {
        return text.map { c ->
            if (c in '\u30A1'..'\u30F6') (c - 0x60) else c
        }.joinToString("")
    }
}
