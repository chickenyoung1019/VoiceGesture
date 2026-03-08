package com.voicegesture.app

/** 音声コマンドの種類 */
enum class GestureCommand {
    SWIPE_UP,
    SWIPE_DOWN,
    SWIPE_LEFT,
    SWIPE_RIGHT,
    PINCH_IN,
    PINCH_OUT,
    HOME,
    BACK,
    RECENTS,
    NOTIFICATION
}

/** ジェスチャー系かグローバルアクション系かの判定 */
val GestureCommand.isGlobalAction: Boolean get() = when (this) {
    GestureCommand.HOME, GestureCommand.BACK,
    GestureCommand.RECENTS, GestureCommand.NOTIFICATION -> true
    else -> false
}

/** マクロの1ステップ。delayMs = 前ステップ完了後の待機時間（初回ステップでは無視） */
sealed class MacroStep(val delayMs: Long = 1500L) {
    /** 画面中央を長押し */
    class LongPressCenter(delayMs: Long = 1500L) : MacroStep(delayMs)
    /** 画面中央をタップ */
    class TapCenter(delayMs: Long = 1500L) : MacroStep(delayMs)
    /** 要素を名前で検索してタップ */
    class TapElement(val query: String, delayMs: Long = 1500L) : MacroStep(delayMs)
    /** 要素を名前で検索して長押し */
    class LongPressElement(val query: String, delayMs: Long = 1500L) : MacroStep(delayMs)
    /** 通常コマンド実行（スワイプ・ホーム等） */
    class RunCommand(val command: GestureCommand, delayMs: Long = 1500L) : MacroStep(delayMs)
}

/** パース結果: 従来のコマンドか、要素指定ジェスチャーか、モード切替か */
sealed class ParseResult {
    data class Command(val command: GestureCommand) : ParseResult()
    data class ElementGesture(val query: String, val longPress: Boolean = false) : ParseResult()
    data class ElementSwipe(val query: String, val direction: GestureCommand) : ParseResult()
    data class ElementPinch(val query: String, val expand: Boolean) : ParseResult()
    object ScrollMode : ParseResult()
    data class Macro(val name: String, val steps: List<MacroStep>) : ParseResult()
}

/** 音声テキストをジェスチャーコマンドに変換する */
object CommandParser {

    private val longPressKeywords = listOf("長押し", "ロングタップ", "ロングプレス")
    private val tapKeywords = listOf("タップ", "タッチ", "クリック", "押して", "押す")

    // 「〇〇を（タップ|長押し|…）」パターン
    private val elementGestureRegex = Regex(
        "(.+?)を?(${(longPressKeywords + tapKeywords).joinToString("|")})"
    )
    // 「〇〇を（上|下|左|右）に?スワイプ」パターン（「を」必須で誤爆防止）
    private val elementSwipeRegex = Regex("(.+?)を(上|下|左|右)に?スワイプ")
    // 「〇〇を（ピンチイン|ピンチアウト）」パターン（「を」必須で誤爆防止）
    private val elementPinchRegex = Regex("(.+?)を(ピンチイン|ピンチアウト)")

    // マクロ定義（キーワード → マクロ名 + ステップ列）
    private val macros = listOf(
        MacroDef("送り状作成", listOf("送り状作成", "おくりじょうさくせい"), listOf(
            MacroStep.LongPressCenter(),
            MacroStep.TapElement("すべて選択", delayMs = 500),
            MacroStep.TapElement("共有", delayMs = 500),
            MacroStep.TapElement("b2クラウド", delayMs = 500),
        )),
    )

    private data class MacroDef(
        val name: String,
        val keywords: List<String>,
        val steps: List<MacroStep>
    )

    fun parse(text: String): ParseResult? {
        val t = text.lowercase()

        // マクロ判定（他のコマンドより先）
        for (macro in macros) {
            if (macro.keywords.any { t.contains(it) }) {
                return ParseResult.Macro(macro.name, macro.steps)
            }
        }

        // スクロールモード開始（"スクロールモード"のみ、誤爆防止）
        if (t.contains("スクロールモード")) return ParseResult.ScrollMode

        // 要素ピンチ（「〇〇をピンチイン/アウト」、単体ピンチより先に判定）
        val pinchMatch = elementPinchRegex.find(t)
        if (pinchMatch != null) {
            val query = pinchMatch.groupValues[1].trim()
            if (query.isNotEmpty()) {
                val expand = pinchMatch.groupValues[2] == "ピンチアウト"
                return ParseResult.ElementPinch(query, expand)
            }
        }

        // ピンチ系（単体、誤爆しにくいキーワードのみ）
        if (t.contains("ピンチイン")) return ParseResult.Command(GestureCommand.PINCH_IN)
        if (t.contains("ピンチアウト")) return ParseResult.Command(GestureCommand.PINCH_OUT)

        // 要素スワイプ（「〇〇を上/下/左/右にスワイプ」）
        val swipeMatch = elementSwipeRegex.find(t)
        if (swipeMatch != null) {
            val query = swipeMatch.groupValues[1].trim()
            if (query.isNotEmpty()) {
                val direction = when (swipeMatch.groupValues[2]) {
                    "上" -> GestureCommand.SWIPE_UP
                    "下" -> GestureCommand.SWIPE_DOWN
                    "左" -> GestureCommand.SWIPE_LEFT
                    else -> GestureCommand.SWIPE_RIGHT
                }
                return ParseResult.ElementSwipe(query, direction)
            }
        }

        // 要素タップ/長押し（「〇〇をタップ」等）
        val gestureMatch = elementGestureRegex.find(t)
        if (gestureMatch != null) {
            val query = gestureMatch.groupValues[1].trim()
            val action = gestureMatch.groupValues[2]
            if (query.isNotEmpty()) {
                val isLongPress = longPressKeywords.any { action.contains(it) }
                return ParseResult.ElementGesture(query, longPress = isLongPress)
            }
        }

        // スワイプ系（上/下/左/右 + スワイプのみ、スクロール/フリックは誤爆するため除外）
        if (t.contains("スワイプ")) {
            if (t.contains("上")) return ParseResult.Command(GestureCommand.SWIPE_UP)
            if (t.contains("下")) return ParseResult.Command(GestureCommand.SWIPE_DOWN)
            if (t.contains("左")) return ParseResult.Command(GestureCommand.SWIPE_LEFT)
            if (t.contains("右")) return ParseResult.Command(GestureCommand.SWIPE_RIGHT)
        }

        // ナビゲーション系
        if (t.contains("ホーム")) return ParseResult.Command(GestureCommand.HOME)
        if (t.contains("戻る") || t.contains("バック")) return ParseResult.Command(GestureCommand.BACK)
        if (t.contains("履歴モード")) return ParseResult.Command(GestureCommand.RECENTS)
        if (t.contains("通知モード")) return ParseResult.Command(GestureCommand.NOTIFICATION)

        return null
    }

    /** コマンドの日本語表示名 */
    fun displayName(command: GestureCommand): String = when (command) {
        GestureCommand.SWIPE_UP -> "上にスワイプ"
        GestureCommand.SWIPE_DOWN -> "下にスワイプ"
        GestureCommand.SWIPE_LEFT -> "左にスワイプ"
        GestureCommand.SWIPE_RIGHT -> "右にスワイプ"
        GestureCommand.PINCH_IN -> "ピンチイン（縮小）"
        GestureCommand.PINCH_OUT -> "ピンチアウト（拡大）"
        GestureCommand.HOME -> "ホーム"
        GestureCommand.BACK -> "戻る"
        GestureCommand.RECENTS -> "最近のアプリ"
        GestureCommand.NOTIFICATION -> "通知"
    }
}
