package com.voicegesture.app

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Point

/** GestureCommandからGestureDescriptionを生成する */
object GestureExecutor {

    // 画面中央を基準にする（実行時にサービスから渡す）
    fun create(command: GestureCommand, screenWidth: Int, screenHeight: Int): GestureDescription {
        val centerX = screenWidth / 2f
        val centerY = screenHeight / 2f
        val swipeDistance = screenHeight / 4f // スワイプ距離: 画面高さの1/4

        return when (command) {
            GestureCommand.SWIPE_UP -> createSwipe(centerX, centerY + swipeDistance / 2, centerX, centerY - swipeDistance / 2)
            GestureCommand.SWIPE_DOWN -> createSwipe(centerX, centerY - swipeDistance / 2, centerX, centerY + swipeDistance / 2)
            GestureCommand.SWIPE_LEFT -> createSwipe(centerX + swipeDistance / 2, centerY, centerX - swipeDistance / 2, centerY)
            GestureCommand.SWIPE_RIGHT -> createSwipe(centerX - swipeDistance / 2, centerY, centerX + swipeDistance / 2, centerY)
            GestureCommand.TAP -> createTap(centerX, centerY)
            GestureCommand.LONG_PRESS -> createLongPress(centerX, centerY)
            GestureCommand.PINCH_IN -> createPinch(centerX, centerY, swipeDistance, isZoomIn = false)
            GestureCommand.PINCH_OUT -> createPinch(centerX, centerY, swipeDistance, isZoomIn = true)
            else -> throw IllegalArgumentException("グローバルアクションはGestureExecutorでは処理しない")
        }
    }

    private fun createSwipe(startX: Float, startY: Float, endX: Float, endY: Float): GestureDescription {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
            .build()
    }

    private fun createTap(x: Float, y: Float): GestureDescription {
        val path = Path().apply {
            moveTo(x, y)
        }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
    }

    private fun createLongPress(x: Float, y: Float): GestureDescription {
        val path = Path().apply {
            moveTo(x, y)
        }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 1000))
            .build()
    }

    /** ピンチ: 2本指のジェスチャー */
    private fun createPinch(centerX: Float, centerY: Float, distance: Float, isZoomIn: Boolean): GestureDescription {
        val offset = distance / 2

        val path1 = Path()
        val path2 = Path()

        if (isZoomIn) {
            // ピンチアウト（拡大）: 中央から外へ
            path1.moveTo(centerX, centerY)
            path1.lineTo(centerX, centerY - offset)
            path2.moveTo(centerX, centerY)
            path2.lineTo(centerX, centerY + offset)
        } else {
            // ピンチイン（縮小）: 外から中央へ
            path1.moveTo(centerX, centerY - offset)
            path1.lineTo(centerX, centerY)
            path2.moveTo(centerX, centerY + offset)
            path2.lineTo(centerX, centerY)
        }

        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path1, 0, 400))
            .addStroke(GestureDescription.StrokeDescription(path2, 0, 400))
            .build()
    }
}
