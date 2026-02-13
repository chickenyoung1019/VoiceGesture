package com.voicegesture.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.os.Handler
import android.os.Looper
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
    private var overlayText: OverlayTextManager? = null
    private var screenWidth = 1080
    private var screenHeight = 1920

    // 自動タイムアウト（1分）
    private val timeoutHandler = Handler(Looper.getMainLooper())
    private val timeoutMs = 60_000L
    private val timeoutRunnable = Runnable {
        Log.d(TAG, "自動タイムアウトで音声認識停止")
        overlayText?.showText("タイムアウト: 音声認識を停止しました")
        stopAndNotify()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        overlayText = OverlayTextManager(this)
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
        overlayText?.hide()
        overlayText = null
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
                sendLocalBroadcast("com.voicegesture.app.STATUS_CHANGED") {
                    putExtra("listening", listening)
                }
            }
        )
        voiceRecognizer?.start()
        floatingButton?.updateState(true)
        resetTimeout()
        Log.d(TAG, "音声認識開始")
    }

    fun stopListening() {
        cancelTimeout()
        clearPendingMatches()
        voiceRecognizer?.stop()
        voiceRecognizer = null
        floatingButton?.updateState(false)
        Log.d(TAG, "音声認識停止")
    }

    private fun resetTimeout() {
        timeoutHandler.removeCallbacks(timeoutRunnable)
        timeoutHandler.postDelayed(timeoutRunnable, timeoutMs)
    }

    private fun cancelTimeout() {
        timeoutHandler.removeCallbacks(timeoutRunnable)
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
        if (isListening) stopListening() else startListening()
        notifyListeningToggled()
    }

    /** パッケージ限定のブロードキャストを送信する */
    private fun sendLocalBroadcast(action: String, extras: Intent.() -> Unit = {}) {
        sendBroadcast(Intent(action).apply {
            setPackage(packageName)
            extras()
        })
    }

    /** 音声認識を停止し、UIにトグル通知を送る */
    private fun stopAndNotify() {
        stopListening()
        notifyListeningToggled()
    }

    /** リスニング状態変更のブロードキャストを送信する */
    private fun notifyListeningToggled() {
        sendLocalBroadcast("com.voicegesture.app.LISTENING_TOGGLED") {
            putExtra("listening", isListening)
        }
    }

    private val stopKeywords = listOf("停止", "終了", "ストップ")

    /** 停止キーワード判定 */
    private fun isStopCommand(text: String): Boolean =
        stopKeywords.any { text.lowercase().contains(it) }

    private fun handleVoiceResult(text: String) {
        // 番号選択モード中はオーバーレイ表示をスキップ
        if (pendingMatches == null) {
            overlayText?.showText("「$text」")
        }
        resetTimeout()

        // 停止コマンド判定（CommandParser前に処理）
        if (isStopCommand(text)) {
            overlayText?.showText("音声認識を停止しました")
            stopAndNotify()
            return
        }

        // 番号選択モード中の処理
        if (pendingMatches != null) {
            handleNumberSelection(text)
            return
        }

        val result = CommandParser.parse(text)

        // コマンド名とDisplay名を決定
        val commandName: String
        val commandDisplay: String
        when (result) {
            is ParseResult.Command -> {
                commandName = result.command.name
                commandDisplay = CommandParser.displayName(result.command)
            }
            is ParseResult.ElementTap -> {
                commandName = "ELEMENT_TAP"
                commandDisplay = "「${result.query}」をタップ"
            }
            null -> {
                commandName = ""
                commandDisplay = ""
            }
        }

        // ブロードキャスト送信（全パターン共通）
        sendLocalBroadcast("com.voicegesture.app.VOICE_RESULT") {
            putExtra("text", text)
            putExtra("command", commandName)
            putExtra("commandDisplay", commandDisplay)
        }

        // コマンド実行
        when (result) {
            is ParseResult.Command -> executeCommand(result.command)
            is ParseResult.ElementTap -> executeElementTap(result.query)
            null -> { /* 認識不能 */ }
        }
    }

    // 番号選択モード用
    private var pendingMatches: List<ElementFinder.FoundElement>? = null

    private fun executeElementTap(query: String) {
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) {
            overlayText?.showText("画面情報を取得できません")
            return
        }

        val elements = ElementFinder.findElementsAllWindows(allWindows, query)

        when {
            elements.isEmpty() -> overlayText?.showText("「$query」が見つかりません")
            elements.size == 1 -> tapElement(elements[0], "要素タップ")
            else -> showNumberSelection(elements)
        }
    }

    private fun showNumberSelection(elements: List<ElementFinder.FoundElement>) {
        val limited = elements.take(5)
        pendingMatches = limited
        val listText = limited.mapIndexed { i, el ->
            "${i + 1}. ${el.text}"
        }.joinToString("\n")
        overlayText?.showText("番号で選択:\n$listText", autoDismissMs = 0)
    }

    private fun handleNumberSelection(text: String) {
        val t = text.lowercase()
        val matches = pendingMatches ?: return

        // キャンセル
        if (t.contains("キャンセル") || t.contains("やめ")) {
            clearPendingMatches()
            overlayText?.showText("キャンセルしました")
            return
        }

        // 番号判定
        val number = parseNumber(t)
        if (number != null && number in 1..matches.size) {
            val element = matches[number - 1]
            clearPendingMatches()
            tapElement(element, "番号選択タップ")
        } else {
            // 認識できない入力→リスト再表示
            showNumberSelection(matches)
        }
    }

    /** テキストから数値を解析する（アラビア数字、漢数字、ひらがな数字対応） */
    private fun parseNumber(text: String): Int? {
        // アラビア数字を優先
        val digitMatch = Regex("\\d+").find(text)
        if (digitMatch != null) return digitMatch.value.toIntOrNull()

        // 漢数字・ひらがな数字
        val numberMap = mapOf(
            "一" to 1, "二" to 2, "三" to 3, "四" to 4, "五" to 5,
            "いち" to 1, "に" to 2, "さん" to 3, "よん" to 4, "し" to 4, "ご" to 5
        )
        for ((key, value) in numberMap) {
            if (text.contains(key)) return value
        }
        return null
    }

    private fun clearPendingMatches() {
        pendingMatches = null
        overlayText?.hide()
    }

    /** 要素の中心をタップする（要素タップ・番号選択で共通） */
    private fun tapElement(element: ElementFinder.FoundElement, label: String) {
        val gesture = GestureExecutor.createTapAt(
            element.bounds.exactCenterX(),
            element.bounds.exactCenterY()
        )
        dispatchGestureWithLog(gesture, "$label: ${element.text}")
    }

    /** ジェスチャーを実行し、結果をログ出力する */
    private fun dispatchGestureWithLog(gesture: GestureDescription, label: String) {
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                Log.d(TAG, "$label 完了")
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                Log.d(TAG, "$label キャンセル")
            }
        }, null)
    }

    // 通知バーの展開状態（トグル用）
    private var isNotificationExpanded = false

    private fun executeCommand(command: GestureCommand) {
        val commandName = CommandParser.displayName(command)

        if (command.isGlobalAction) {
            executeGlobalAction(command, commandName)
        } else {
            val gesture = GestureExecutor.create(command, screenWidth, screenHeight)
            dispatchGestureWithLog(gesture, "ジェスチャー実行($commandName)")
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
