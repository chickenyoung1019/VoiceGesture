package com.voicegesture.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import kotlin.math.abs

/**
 * フローティングボタンの表示・非表示・ドラッグ・タップを管理する。
 * AccessibilityServiceから呼び出す（TYPE_ACCESSIBILITY_OVERLAYで権限不要）。
 */
class FloatingButtonManager(
    private val context: Context,
    private val onToggle: () -> Unit
) {
    companion object {
        private const val TAG = "FloatingButton"
        private const val BUTTON_SIZE_DP = 56
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var floatingView: View? = null
    private var isListening = false

    private val buttonSizePx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, BUTTON_SIZE_DP.toFloat(), context.resources.displayMetrics
    ).toInt()

    // 停止状態の背景（グレー）
    private val bgInactive = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor("#9E9E9E"))
    }

    // 認識中の背景（緑）
    private val bgActive = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor("#4CAF50"))
    }

    fun show() {
        if (floatingView != null) return

        val view = createButton()
        val params = createLayoutParams()

        windowManager.addView(view, params)
        floatingView = view
        Log.d(TAG, "フローティングボタン表示")
    }

    fun hide() {
        floatingView?.let {
            windowManager.removeView(it)
            floatingView = null
        }
        Log.d(TAG, "フローティングボタン非表示")
    }

    fun updateState(listening: Boolean) {
        isListening = listening
        val view = floatingView ?: return
        view.background = if (listening) bgActive else bgInactive
    }

    val isShowing: Boolean get() = floatingView != null

    @SuppressLint("ClickableViewAccessibility")
    private fun createButton(): View {
        val view = ImageView(context).apply {
            // マイクアイコン（drawableリソースを使用）
            setImageResource(android.R.drawable.ic_btn_speak_now)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(12, 12, 12, 12)
            background = bgInactive
            elevation = 8f
        }

        // ドラッグ & タップ処理
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        view.setOnTouchListener { v, event ->
            val params = v.layoutParams as WindowManager.LayoutParams
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(v, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    // 移動量が少なければタップとみなす
                    val dx = abs(event.rawX - initialTouchX)
                    val dy = abs(event.rawY - initialTouchY)
                    if (dx < 10 && dy < 10) {
                        onToggle()
                    }
                    true
                }
                else -> false
            }
        }

        return view
    }

    private fun createLayoutParams(): WindowManager.LayoutParams {
        // AccessibilityServiceではTYPE_ACCESSIBILITY_OVERLAYが使える（権限不要）
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        }

        return WindowManager.LayoutParams(
            buttonSizePx,
            buttonSizePx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 200
        }
    }
}
