package com.voicegesture.app

import android.graphics.Rect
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
