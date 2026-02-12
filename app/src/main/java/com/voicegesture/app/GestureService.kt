package com.voicegesture.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * AccessibilityServiceでジェスチャーを実行し、音声認識を管理する。
 * MainActivityからのブロードキャストで開始/停止を制御する。
 */
class GestureService : AccessibilityService() {

    companion object {
        private const val TAG = "GestureService"
        const val ACTION_START_LISTENING = "com.voicegesture.app.START_LISTENING"
        const val ACTION_STOP_LISTENING = "com.voicegesture.app.STOP_LISTENING"
        const val ACTION_SHOW_FLOATING_BUTTON = "com.voicegesture.app.SHOW_FLOATING_BUTTON"
        const val ACTION_HIDE_FLOATING_BUTTON = "com.voicegesture.app.HIDE_FLOATING_BUTTON"

        var instance: GestureService? = null
            private set

        val isRunning: Boolean get() = instance != null
    }

    private var voiceRecognizer: VoiceRecognizer? = null
    private var floatingButton: FloatingButtonManager? = null
    private var screenWidth = 1080
    private var screenHeight = 1920

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        updateScreenSize()
        Log.d(TAG, "サービス接続完了")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 今回はイベント処理不要
    }

    override fun onInterrupt() {
        stopListening()
    }

    override fun onDestroy() {
        stopListening()
        hideFloatingButton()
        instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_LISTENING -> startListening()
            ACTION_STOP_LISTENING -> stopListening()
            ACTION_SHOW_FLOATING_BUTTON -> showFloatingButton()
            ACTION_HIDE_FLOATING_BUTTON -> hideFloatingButton()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    fun startListening() {
        if (voiceRecognizer != null) return

        voiceRecognizer = VoiceRecognizer(
            context = this,
            onResult = { text -> handleVoiceResult(text) },
            onStatusChanged = { listening ->
                // UIへ状態通知
                sendBroadcast(Intent("com.voicegesture.app.STATUS_CHANGED").apply {
                    putExtra("listening", listening)
                    setPackage(packageName)
                })
            }
        )
        voiceRecognizer?.start()
        floatingButton?.updateState(true)
        Log.d(TAG, "音声認識開始")
    }

    fun stopListening() {
        voiceRecognizer?.stop()
        voiceRecognizer = null
        floatingButton?.updateState(false)
        Log.d(TAG, "音声認識停止")
    }

    val isListening: Boolean get() = voiceRecognizer != null

    // --- フローティングボタン ---

    fun showFloatingButton() {
        if (floatingButton != null) return
        floatingButton = FloatingButtonManager(this) {
            // タップで開始/停止を切替え
            toggleFromFloatingButton()
        }
        floatingButton?.show()
        floatingButton?.updateState(isListening)
    }

    fun hideFloatingButton() {
        floatingButton?.hide()
        floatingButton = null
    }

    val isFloatingButtonShowing: Boolean get() = floatingButton?.isShowing == true

    private fun toggleFromFloatingButton() {
        if (isListening) {
            stopListening()
        } else {
            startListening()
        }
        // MainActivityにも状態変更を通知
        sendBroadcast(Intent("com.voicegesture.app.LISTENING_TOGGLED").apply {
            putExtra("listening", isListening)
            setPackage(packageName)
        })
    }

    private fun handleVoiceResult(text: String) {
        val command = CommandParser.parse(text)
        // 認識結果をUIに通知
        sendBroadcast(Intent("com.voicegesture.app.VOICE_RESULT").apply {
            putExtra("text", text)
            putExtra("command", command?.name ?: "")
            putExtra("commandDisplay", command?.let { CommandParser.displayName(it) } ?: "")
            setPackage(packageName)
        })

        if (command != null) {
            executeCommand(command)
        }
    }

    // 通知バーの展開状態（トグル用）
    private var isNotificationExpanded = false

    private fun executeCommand(command: GestureCommand) {
        val commandName = CommandParser.displayName(command)

        if (command.isGlobalAction) {
            executeGlobalAction(command, commandName)
        } else {
            val gesture = GestureExecutor.create(command, screenWidth, screenHeight)
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    Log.d(TAG, "ジェスチャー実行完了: $commandName")
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.d(TAG, "ジェスチャーキャンセル: $commandName")
                }
            }, null)
        }
    }

    private fun executeGlobalAction(command: GestureCommand, commandName: String) {
        val action = when (command) {
            GestureCommand.HOME -> GLOBAL_ACTION_HOME
            GestureCommand.BACK -> GLOBAL_ACTION_BACK
            GestureCommand.RECENTS -> GLOBAL_ACTION_RECENTS
            GestureCommand.NOTIFICATION -> {
                // トグル: 展開中→閉じる、閉じている→展開
                if (isNotificationExpanded) {
                    isNotificationExpanded = false
                    GLOBAL_ACTION_BACK
                } else {
                    isNotificationExpanded = true
                    GLOBAL_ACTION_NOTIFICATIONS
                }
            }
            else -> return
        }
        val result = performGlobalAction(action)
        Log.d(TAG, "グローバルアクション実行: $commandName → ${if (result) "成功" else "失敗"}")
    }

    private fun updateScreenSize() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        Log.d(TAG, "画面サイズ: ${screenWidth}x${screenHeight}")
    }
}
