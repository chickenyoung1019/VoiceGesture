package com.voicegesture.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.util.TypedValue
import android.view.View
import android.view.WindowManager

/**
 * 画面上の要素位置に番号バッジ（丸い赤背景＋白番号）をオーバーレイ表示する。
 * 単一の全画面Viewにまとめて描画することでWindowManager操作を最小化し、
 * update()はinvalidate()のみで軽量に更新できる。
 */
class OverlayBadgeManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var overlayView: BadgeOverlayView? = null

    /** バッジを表示・更新する（初回のみaddView、以降はCanvas再描画のみ） */
    fun show(elements: List<ElementFinder.FoundElement>) {
        if (overlayView == null) {
            val view = BadgeOverlayView(context)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            windowManager.addView(view, params)
            overlayView = view
        }
        overlayView?.update(elements)
    }

    /** バッジを非表示にする */
    fun hide() {
        overlayView?.let { windowManager.removeView(it) }
        overlayView = null
    }

    val isShowing: Boolean get() = overlayView != null
}

/** 全バッジをまとめてCanvas描画するカスタムView */
private class BadgeOverlayView(context: Context) : View(context) {

    private var elements: List<ElementFinder.FoundElement> = emptyList()

    private val radius = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 12f, context.resources.displayMetrics
    )
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DD3333")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, context.resources.displayMetrics)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun update(elements: List<ElementFinder.FoundElement>) {
        this.elements = elements
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        // ViewのスクリーンY位置を取得してCanvas座標を補正（ステータスバー等のオフセット対応）
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val offsetY = loc[1].toFloat()

        val textOffset = (textPaint.descent() - textPaint.ascent()) / 2 - textPaint.descent()
        elements.forEachIndexed { index, element ->
            val cx = element.bounds.centerX().toFloat()
            // バッジ中心を要素の上端に配置（スクリーン座標 → Canvas座標に変換）
            val cy = (element.bounds.top.toFloat() - offsetY).coerceAtLeast(radius)
            canvas.drawCircle(cx, cy, radius, circlePaint)
            canvas.drawText((index + 1).toString(), cx, cy + textOffset, textPaint)
        }
    }
}
