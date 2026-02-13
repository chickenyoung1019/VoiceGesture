package com.voicegesture.app

/** 音声コマンドの種類 */
enum class GestureCommand {
    SWIPE_UP,
    SWIPE_DOWN,
    SWIPE_LEFT,
    SWIPE_RIGHT,
    TAP,
    LONG_PRESS,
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

/** パース結果: 従来のコマンドか、要素名指定タップか */
sealed class ParseResult {
    data class Command(val command: GestureCommand) : ParseResult()
    data class ElementTap(val query: String) : ParseResult()
}

/** 音声テキストをジェスチャーコマンドに変換する */
object CommandParser {

    private val elementTapRegex = Regex("(.+?)を(タップ|タッチ|クリック|押して|押す)")

    fun parse(text: String): ParseResult? {
        val t = text.lowercase()

        // ピンチ系（先に判定。「縮小」「拡大」単体でもOK）
        if (t.contains("ピンチイン") || t.contains("縮小")) return ParseResult.Command(GestureCommand.PINCH_IN)
        if (t.contains("ピンチアウト") || t.contains("拡大")) return ParseResult.Command(GestureCommand.PINCH_OUT)

        // 長押し系（「タップ」より先に判定）
        if (t.contains("長押し") || t.contains("ロングタップ") || t.contains("ロングプレス")) {
            return ParseResult.Command(GestureCommand.LONG_PRESS)
        }

        // 「〇〇をタップ」パターン（要素名指定タップ）
        val match = elementTapRegex.find(t)
        if (match != null) {
            val query = match.groupValues[1].trim()
            if (query.isNotEmpty()) {
                return ParseResult.ElementTap(query)
            }
        }

        // タップ単体（画面中央タップ）
        if (t.contains("タップ") || t.contains("タッチ") || t.contains("クリック")) {
            return ParseResult.Command(GestureCommand.TAP)
        }

        // スワイプ系（方向 + 動作キーワード）
        val hasSwipeWord = t.contains("スワイプ") || t.contains("スクロール") || t.contains("フリック")
        if (hasSwipeWord) {
            if (t.contains("上")) return ParseResult.Command(GestureCommand.SWIPE_UP)
            if (t.contains("下")) return ParseResult.Command(GestureCommand.SWIPE_DOWN)
            if (t.contains("左")) return ParseResult.Command(GestureCommand.SWIPE_LEFT)
            if (t.contains("右")) return ParseResult.Command(GestureCommand.SWIPE_RIGHT)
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
        GestureCommand.TAP -> "タップ"
        GestureCommand.LONG_PRESS -> "長押し"
        GestureCommand.PINCH_IN -> "ピンチイン（縮小）"
        GestureCommand.PINCH_OUT -> "ピンチアウト（拡大）"
        GestureCommand.HOME -> "ホーム"
        GestureCommand.BACK -> "戻る"
        GestureCommand.RECENTS -> "最近のアプリ"
        GestureCommand.NOTIFICATION -> "通知"
    }
}
