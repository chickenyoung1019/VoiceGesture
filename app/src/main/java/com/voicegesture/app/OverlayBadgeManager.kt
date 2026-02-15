package com.voicegesture.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * 画面上の要素位置に番号バッジ（丸い赤背景＋白番号）をオーバーレイ表示する。
 * AccessibilityServiceから利用（TYPE_ACCESSIBILITY_OVERLAY）。
 */
class OverlayBadgeManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val badges = mutableListOf<TextView>()

    /** 各要素の位置に番号バッジを表示する */
    fun show(elements: List<ElementFinder.FoundElement>) {
        hide()

        elements.forEachIndexed { index, element ->
            val badge = createBadge(index + 1)
            val params = createLayoutParams(element)
            windowManager.addView(badge, params)
            badges.add(badge)
        }
    }

    /** 全バッジを一括削除する */
    fun hide() {
        badges.forEach { windowManager.removeView(it) }
        badges.clear()
    }

    val isShowing: Boolean get() = badges.isNotEmpty()

    private fun createBadge(number: Int): TextView {
        val sizeDp = 24
        val sizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, sizeDp.toFloat(),
            context.resources.displayMetrics
        ).toInt()

        return TextView(context).apply {
            text = number.toString()
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            width = sizePx
            height = sizePx
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#DD3333"))
            }
        }
    }

    private fun createLayoutParams(element: ElementFinder.FoundElement): WindowManager.LayoutParams {
        val sizeDp = 24
        val sizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, sizeDp.toFloat(),
            context.resources.displayMetrics
        ).toInt()

        return WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // 要素の左上付近にバッジを配置
            x = element.bounds.left
            y = element.bounds.top
        }
    }
}
