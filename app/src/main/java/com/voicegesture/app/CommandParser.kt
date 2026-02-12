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

/** 音声テキストをジェスチャーコマンドに変換する */
object CommandParser {

    fun parse(text: String): GestureCommand? {
        val t = text.lowercase()

        // ピンチ系（先に判定。「縮小」「拡大」単体でもOK）
        if (t.contains("ピンチイン") || t.contains("縮小")) return GestureCommand.PINCH_IN
        if (t.contains("ピンチアウト") || t.contains("拡大")) return GestureCommand.PINCH_OUT

        // 長押し系（「タップ」より先に判定）
        if (t.contains("長押し") || t.contains("ロングタップ") || t.contains("ロングプレス")) {
            return GestureCommand.LONG_PRESS
        }

        // タップ系
        if (t.contains("タップ") || t.contains("タッチ") || t.contains("クリック")) {
            return GestureCommand.TAP
        }

        // スワイプ系（方向 + 動作キーワード）
        val hasSwipeWord = t.contains("スワイプ") || t.contains("スクロール") || t.contains("フリック")
        if (hasSwipeWord) {
            if (t.contains("上")) return GestureCommand.SWIPE_UP
            if (t.contains("下")) return GestureCommand.SWIPE_DOWN
            if (t.contains("左")) return GestureCommand.SWIPE_LEFT
            if (t.contains("右")) return GestureCommand.SWIPE_RIGHT
        }

        // ナビゲーション系
        if (t.contains("ホーム")) return GestureCommand.HOME
        if (t.contains("戻る") || t.contains("バック")) return GestureCommand.BACK
        if (t.contains("進む") || t.contains("履歴") || t.contains("最近")) return GestureCommand.RECENTS
        if (t.contains("通知")) return GestureCommand.NOTIFICATION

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
