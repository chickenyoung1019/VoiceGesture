package com.voicegesture.app

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** 画面上のUI要素を検索するユーティリティ */
object ElementFinder {

    /** 検索結果: テキストと座標のみ保持（nodeはrecycle問題を回避するため保持しない） */
    data class FoundElement(val text: String, val bounds: Rect)

    /**
     * 音声認識の誤変換・表記ゆれ正規化マップ。
     * クエリとUI要素テキスト双方に適用し、同音異字や漢字/ひらがな差を吸収する。
     */
    private val normalizeMap = listOf(
        // 同音異字（音声認識の誤変換）
        "洗濯" to "選択",
        "変換" to "返還",  // 例
        // 漢字 → ひらがな統一
        "全て" to "すべて",
        "全部" to "すべて",
        "貼り付け" to "はりつけ",
        "切り取り" to "きりとり",
    )

    /** テキストを正規化する（誤変換・表記ゆれを吸収） */
    private fun normalize(text: String): String {
        var result = text.lowercase()
        for ((from, to) in normalizeMap) {
            result = result.replace(from, to)
        }
        return result
    }

    /**
     * 全ウィンドウのノードツリーを探索し、queryに部分一致する可視要素を返す。
     * テキスト選択ポップアップ等の別ウィンドウも検索対象に含まれる。
     */
    fun findElementsAllWindows(windows: List<AccessibilityWindowInfo>, query: String): List<FoundElement> {
        val results = mutableListOf<FoundElement>()
        val q = normalize(query)
        for (window in windows) {
            val root = window.root ?: continue
            searchNode(root, q, results)
            root.recycle()
        }
        return results
    }

    /**
     * 単一ノードツリーを再帰探索し、queryに部分一致する可視要素を返す。
     * text と contentDescription の両方を検索対象とする。
     */
    fun findElements(root: AccessibilityNodeInfo, query: String): List<FoundElement> {
        val results = mutableListOf<FoundElement>()
        searchNode(root, normalize(query), results)
        return results
    }

    /** 全ウィンドウからテキストなし＋descなしの操作対象要素を収集する（番号オーバーレイ用） */
    fun findNoDescIconsAllWindows(windows: List<AccessibilityWindowInfo>): List<FoundElement> {
        val results = mutableListOf<FoundElement>()
        for (window in windows) {
            val root = window.root ?: continue
            collectNoDescIcons(root, results)
            root.recycle()
        }
        return results
    }

    private fun collectNoDescIcons(node: AccessibilityNodeInfo, results: MutableList<FoundElement>) {
        if (node.isVisibleToUser) {
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            val resId = node.viewIdResourceName?.substringAfterLast('/') ?: ""

            // clickable、またはリソースIDを持つ要素（text/descが両方空のもの）
            if (text.isEmpty() && desc.isEmpty() && (node.isClickable || resId.isNotEmpty())) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (bounds.width() > 0 && bounds.height() > 0) {
                    val cls = node.className?.toString()?.substringAfterLast('.') ?: "Unknown"
                    val displayText = if (resId.isNotEmpty()) {
                        "$cls id=$resId"
                    } else {
                        "$cls (${bounds.centerX()}, ${bounds.centerY()})"
                    }
                    results.add(FoundElement(displayText, bounds))
                }
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectNoDescIcons(child, results)
            child.recycle()
        }
    }

    /** 全ウィンドウから編集可能なテキストフィールドを収集する（入力モード用） */
    fun findEditTextsAllWindows(windows: List<AccessibilityWindowInfo>): List<FoundElement> {
        val results = mutableListOf<FoundElement>()
        for (window in windows) {
            val root = window.root ?: continue
            collectEditTexts(root, results)
            root.recycle()
        }
        return results
    }

    private fun collectEditTexts(node: AccessibilityNodeInfo, results: MutableList<FoundElement>) {
        if (node.isVisibleToUser && node.isEditable) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.width() > 0 && bounds.height() > 0) {
                val text = node.text?.toString() ?: ""
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString() ?: ""
                } else {
                    ""
                }
                val displayText = when {
                    hint.isNotEmpty() -> hint
                    text.isNotEmpty() -> text
                    else -> {
                        val cls = node.className?.toString()?.substringAfterLast('.') ?: "EditText"
                        "$cls (${bounds.centerX()}, ${bounds.centerY()})"
                    }
                }
                results.add(FoundElement(displayText, bounds))
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectEditTexts(child, results)
            child.recycle()
        }
    }

    /** 指定された範囲に一致する編集可能ノードにテキストを設定する */
    fun setTextByBounds(windows: List<AccessibilityWindowInfo>, targetBounds: Rect, text: String): Boolean {
        for (window in windows) {
            val root = window.root ?: continue
            val result = findAndSetText(root, targetBounds, text)
            root.recycle()
            if (result) return true
        }
        return false
    }

    private fun findAndSetText(node: AccessibilityNodeInfo, targetBounds: Rect, text: String): Boolean {
        if (node.isVisibleToUser && node.isEditable) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds == targetBounds) {
                val args = Bundle()
                args.putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    text
                )
                return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val result = findAndSetText(child, targetBounds, text)
            child.recycle()
            if (result) return true
        }
        return false
    }

    /** 全ウィンドウのクリック可能な要素をダンプする（デバッグ用） */
    fun dumpAllElements(windows: List<AccessibilityWindowInfo>): List<String> {
        val lines = mutableListOf<String>()
        for (window in windows) {
            val root = window.root ?: continue
            dumpNode(root, lines, depth = 0)
            root.recycle()
        }
        lines.forEachIndexed { i, line -> Log.d("ElementDump", "[$i] $line") }
        return lines
    }

    private fun dumpNode(node: AccessibilityNodeInfo, lines: MutableList<String>, depth: Int) {
        if (node.isVisibleToUser) {
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            val cls = node.className?.toString()?.substringAfterLast('.') ?: ""
            val clickable = node.isClickable
            val bounds = Rect()
            node.getBoundsInScreen(bounds)

            // クリック可能 or テキスト/説明あり の要素のみ出力
            if (clickable || text.isNotEmpty() || desc.isNotEmpty()) {
                val indent = "  ".repeat(depth)
                val flags = buildList {
                    if (clickable) add("clickable")
                    if (node.isLongClickable) add("longClickable")
                }.joinToString(",")
                val label = when {
                    text.isNotEmpty() && desc.isNotEmpty() -> "text=\"$text\" desc=\"$desc\""
                    text.isNotEmpty() -> "text=\"$text\""
                    desc.isNotEmpty() -> "desc=\"$desc\""
                    else -> "(no text)"
                }
                lines.add("$indent$cls [$flags] $label bounds=$bounds")
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            dumpNode(child, lines, depth + 1)
            child.recycle()
        }
    }

    /** 全ウィンドウからテキストなし＋クリック可能な要素を収集する */
    fun findClickableIconsAllWindows(windows: List<AccessibilityWindowInfo>): List<FoundElement> {
        val results = mutableListOf<FoundElement>()
        for (window in windows) {
            val root = window.root ?: continue
            collectClickableIcons(root, results)
            root.recycle()
        }
        return results
    }

    private fun collectClickableIcons(node: AccessibilityNodeInfo, results: MutableList<FoundElement>) {
        if (node.isVisibleToUser && node.isClickable) {
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""

            // テキスト表示がない要素のみ（contentDescriptionはあってもOK）
            if (text.isEmpty()) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (bounds.width() > 0 && bounds.height() > 0) {
                    val cls = node.className?.toString()?.substringAfterLast('.') ?: "Unknown"
                    val displayText = if (desc.isNotEmpty()) {
                        "$cls desc=\"$desc\""
                    } else {
                        "$cls (${bounds.centerX()}, ${bounds.centerY()})"
                    }
                    results.add(FoundElement(displayText, bounds))
                }
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectClickableIcons(child, results)
            child.recycle()
        }
    }

    private fun searchNode(
        node: AccessibilityNodeInfo,
        query: String,
        results: MutableList<FoundElement>
    ) {
        val nodeText = node.text?.toString() ?: ""
        val nodeDesc = node.contentDescription?.toString() ?: ""
        val matchText = normalize(nodeText)
        val matchDesc = normalize(nodeDesc)

        if ((matchText.contains(query) || matchDesc.contains(query)) && node.isVisibleToUser) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.width() > 0 && bounds.height() > 0) {
                val displayText = nodeText.ifEmpty { nodeDesc }
                results.add(FoundElement(displayText, bounds))
            }
        }

        // 子ノードを再帰探索
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            searchNode(child, query, results)
            child.recycle()
        }
    }
}
