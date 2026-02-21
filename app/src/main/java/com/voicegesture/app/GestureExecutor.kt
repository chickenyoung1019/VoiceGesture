package com.voicegesture.app

import android.accessibilityservice.GestureDescription
import android.graphics.Path

/** GestureCommandからGestureDescriptionを生成する */
object GestureExecutor {

    // 画面中央を基準にする（実行時にサービスから渡す）
    fun create(command: GestureCommand, screenWidth: Int, screenHeight: Int, swipeRatio: Float = 0.25f): GestureDescription {
        val centerX = screenWidth / 2f
        val centerY = screenHeight / 2f
        val swipeDistance = screenHeight * swipeRatio

        return when (command) {
            GestureCommand.SWIPE_UP -> createSwipe(centerX, centerY + swipeDistance / 2, centerX, centerY - swipeDistance / 2)
            GestureCommand.SWIPE_DOWN -> createSwipe(centerX, centerY - swipeDistance / 2, centerX, centerY + swipeDistance / 2)
            GestureCommand.SWIPE_LEFT -> createSwipe(centerX + swipeDistance / 2, centerY, centerX - swipeDistance / 2, centerY)
            GestureCommand.SWIPE_RIGHT -> createSwipe(centerX - swipeDistance / 2, centerY, centerX + swipeDistance / 2, centerY)
            // ピンチインは比率を大きくして縮小量を強化
            GestureCommand.PINCH_IN -> createPinch(centerX, centerY, screenHeight * 0.4f, isZoomIn = false)
            GestureCommand.PINCH_OUT -> createPinch(centerX, centerY, swipeDistance, isZoomIn = true)
            else -> throw IllegalArgumentException("グローバルアクションはGestureExecutorでは処理しない")
        }
    }

    private fun createSwipe(startX: Float, startY: Float, endX: Float, endY: Float): GestureDescription {
        // パスのboundsが負にならないよう0以上にクランプ（端の要素で座標が負になるとクラッシュ）
        val path = Path().apply {
            moveTo(maxOf(0f, startX), maxOf(0f, startY))
            lineTo(maxOf(0f, endX), maxOf(0f, endY))
        }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
            .build()
    }

    /** 要素の中心座標を基準にスワイプする（要素スワイプ用） */
    fun createSwipeAt(centerX: Float, centerY: Float, direction: GestureCommand, screenHeight: Int, swipeRatio: Float = 0.25f): GestureDescription {
        val d = screenHeight * swipeRatio / 2
        return when (direction) {
            GestureCommand.SWIPE_UP    -> createSwipe(centerX, centerY + d, centerX, centerY - d)
            GestureCommand.SWIPE_DOWN  -> createSwipe(centerX, centerY - d, centerX, centerY + d)
            GestureCommand.SWIPE_LEFT  -> createSwipe(centerX + d, centerY, centerX - d, centerY)
            GestureCommand.SWIPE_RIGHT -> createSwipe(centerX - d, centerY, centerX + d, centerY)
            else -> throw IllegalArgumentException("スワイプ方向のみ対応")
        }
    }

    /** 要素の中心座標を基準にピンチする（要素ピンチ用） */
    fun createPinchAt(centerX: Float, centerY: Float, screenHeight: Int, expand: Boolean): GestureDescription {
        // ピンチインは比率を大きくして縮小量を強化
        val ratio = if (expand) 0.25f else 0.4f
        val rawOffset = screenHeight * ratio / 2
        // 上下対称になるよう制限（クランプによる非対称を防ぐ）
        val safeOffset = minOf(rawOffset, centerY, screenHeight - centerY)
        return createPinch(centerX, centerY, safeOffset * 2, isZoomIn = expand)
    }

    /** 指定座標にタップするGestureDescriptionを生成する（要素タップ用） */
    fun createTapAt(x: Float, y: Float): GestureDescription = createTap(x, y)

    /** 指定座標を長押しするGestureDescriptionを生成する（要素長押し用） */
    fun createLongPressAt(x: Float, y: Float): GestureDescription = createTap(x, y, durationMs = 1000)

    /** タップ/長押し共通: 同じ座標を押す時間だけ異なる */
    private fun createTap(x: Float, y: Float, durationMs: Long = 50): GestureDescription {
        val path = Path().apply { moveTo(x, y) }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
    }

    /** ピンチ: 2本指のジェスチャー */
    fun createPinch(centerX: Float, centerY: Float, distance: Float, isZoomIn: Boolean): GestureDescription {
        val offset = distance / 2
        // 拡大（ピンチアウト）: 中央→外、縮小（ピンチイン）: 外→中央
        val inner = centerY
        val outer1 = centerY - offset
        val outer2 = centerY + offset

        val from1 = if (isZoomIn) inner else outer1
        val to1   = if (isZoomIn) outer1 else inner
        val from2 = if (isZoomIn) inner else outer2
        val to2   = if (isZoomIn) outer2 else inner

        val path1 = Path().apply { moveTo(maxOf(0f, centerX), maxOf(0f, from1)); lineTo(maxOf(0f, centerX), maxOf(0f, to1)) }
        val path2 = Path().apply { moveTo(maxOf(0f, centerX), maxOf(0f, from2)); lineTo(maxOf(0f, centerX), maxOf(0f, to2)) }

        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path1, 0, 400))
            .addStroke(GestureDescription.StrokeDescription(path2, 0, 400))
            .build()
    }
}
