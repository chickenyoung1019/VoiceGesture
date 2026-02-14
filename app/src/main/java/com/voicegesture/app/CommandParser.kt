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

/** パース結果: 従来のコマンドか、要素指定ジェスチャーか、モード切替か */
sealed class ParseResult {
    data class Command(val command: GestureCommand) : ParseResult()
    data class ElementGesture(val query: String, val longPress: Boolean = false) : ParseResult()
    object ScrollMode : ParseResult()
}

/** 音声テキストをジェスチャーコマンドに変換する */
object CommandParser {

    private val longPressKeywords = listOf("長押し", "ロングタップ", "ロングプレス")
    private val tapKeywords = listOf("タップ", "タッチ", "クリック", "押して", "押す")

    // 「〇〇を?（タップ|長押し|…）」パターン（「を」は任意）
    private val elementGestureRegex = Regex(
        "(.+?)を?(${(longPressKeywords + tapKeywords).joinToString("|")})"
    )

    fun parse(text: String): ParseResult? {
        val t = text.lowercase()

        // ピンチ系（先に判定。「縮小」「拡大」単体でもOK）
        if (t.contains("ピンチイン") || t.contains("縮小")) return ParseResult.Command(GestureCommand.PINCH_IN)
        if (t.contains("ピンチアウト") || t.contains("拡大")) return ParseResult.Command(GestureCommand.PINCH_OUT)

        // 要素指定ジェスチャー（「〇〇タップ」「〇〇を長押し」等）
        val match = elementGestureRegex.find(t)
        if (match != null) {
            val query = match.groupValues[1].trim()
            val action = match.groupValues[2]
            if (query.isNotEmpty()) {
                val isLongPress = longPressKeywords.any { action.contains(it) }
                return ParseResult.ElementGesture(query, longPress = isLongPress)
            }
        }

        // スワイプ系（方向 + 動作キーワード）
        val hasSwipeWord = t.contains("スワイプ") || t.contains("スクロール") || t.contains("フリック")
        if (hasSwipeWord) {
            if (t.contains("上")) return ParseResult.Command(GestureCommand.SWIPE_UP)
            if (t.contains("下")) return ParseResult.Command(GestureCommand.SWIPE_DOWN)
            if (t.contains("左")) return ParseResult.Command(GestureCommand.SWIPE_LEFT)
            if (t.contains("右")) return ParseResult.Command(GestureCommand.SWIPE_RIGHT)
            // 方向なし → スクロールモード開始
            return ParseResult.ScrollMode
        }

        // ナビゲーション系
        if (t.contains("ホーム")) return ParseResult.Command(GestureCommand.HOME)
        if (t.contains("戻る") || t.contains("バック")) return ParseResult.Command(GestureCommand.BACK)
        if (t.contains("進む") || t.contains("履歴") || t.contains("最近")) return ParseResult.Command(GestureCommand.RECENTS)
        if (t.contains("通知")) return ParseResult.Command(GestureCommand.NOTIFICATION)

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
