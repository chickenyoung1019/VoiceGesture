package com.voicegesture.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * 認識テキストや番号選択リストを画面上部にオーバーレイ表示する。
 * AccessibilityServiceから利用（TYPE_ACCESSIBILITY_OVERLAY）。
 */
class OverlayTextManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var textView: TextView? = null
    private var dismissRunnable: Runnable? = null

    /**
     * テキストを表示する。既存表示は上書きされる。
     * @param text 表示するテキスト
     * @param autoDismissMs 自動消去までのミリ秒。0で自動消去しない。
     */
    fun showText(text: String, autoDismissMs: Long = 3000) {
        cancelAutoDismiss()

        if (textView == null) {
            val tv = createTextView()
            windowManager.addView(tv, createLayoutParams())
            textView = tv
        }

        textView?.text = text

        if (autoDismissMs > 0) {
            dismissRunnable = Runnable { hide() }
            handler.postDelayed(dismissRunnable!!, autoDismissMs)
        }
    }

    /** 即座に非表示にする */
    fun hide() {
        cancelAutoDismiss()
        textView?.let {
            windowManager.removeView(it)
            textView = null
        }
    }

    /** 自動消去タイマーをキャンセルする */
    private fun cancelAutoDismiss() {
        dismissRunnable?.let { handler.removeCallbacks(it) }
        dismissRunnable = null
    }

    private fun createTextView(): TextView {
        return TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(24, 12, 24, 12)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC000000"))
                cornerRadius = 16f
            }
        }
    }

    private fun createLayoutParams(): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 80
        }
    }
}
