package com.voicegesture.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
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
    private var overlayBadge: OverlayBadgeManager? = null
    private var llmMatcher: LlmMatcher? = null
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
        overlayBadge = OverlayBadgeManager(this)
        updateScreenSize()
        // Gemma3をバックグラウンドで初期化（モデルロードに数秒かかる）
        Executors.newSingleThreadExecutor().execute {
            llmMatcher = LlmMatcher(this)
            Log.d(TAG, "LlmMatcher 準備完了: available=${llmMatcher?.isAvailable}")
        }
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
        overlayBadge?.hide()
        overlayBadge = null
        overlayText?.hide()
        overlayText = null
        llmMatcher?.close()
        llmMatcher = null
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
            onResult = { candidates -> handleVoiceResult(candidates) },
            onPartialResult = { partial -> overlayText?.showText("...$partial", autoDismissMs = 0) },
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
        exitIconMode()
        exitInputMode()
        clearPendingMatches()
        exitScrollMode()
        exitDumpMode()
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
        floatingButton = FloatingButtonManager(
            context = this,
            onToggle = { toggleFromFloatingButton() },
            onLongPress = { showDumpOverlay() }
        )
        floatingButton?.show()
        floatingButton?.updateState(isListening)
    }

    fun hideFloatingButton() {
        floatingButton?.hide()
        floatingButton = null
    }

    val isFloatingButtonShowing: Boolean get() = floatingButton?.isShowing == true

    private fun toggleFromFloatingButton() {
        exitDumpMode()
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

    // スクロールモード
    private var scrollMode = false

    // アイコン番号選択モード（「ボタン一覧」で発動）
    private var iconMode = false
    private var pendingIcons: List<ElementFinder.FoundElement>? = null

    // 入力モード（「入力」で発動）
    private var inputMode = false
    private var pendingEditTexts: List<ElementFinder.FoundElement>? = null
    private var selectedEditTextBounds: Rect? = null

    private fun handleVoiceResult(candidates: List<String>) {
        val text = candidates.first()

        // モード中はオーバーレイ表示をスキップ
        if (pendingMatches == null && !scrollMode && !iconMode && !inputMode && !dumpMode) {
            overlayText?.showText("「$text」")
        }
        resetTimeout()

        // 停止コマンド判定（CommandParser前に処理）
        if (isStopCommand(text)) {
            overlayText?.showText("音声認識を停止しました")
            stopAndNotify()
            return
        }

        // デバッグ: 要素一覧
        if (text.contains("要素一覧") || text.contains("要素リスト")) {
            showDumpOverlay()
            return
        }

        // 要素一覧モード中の処理
        if (dumpMode) {
            handleDumpSelection(text)
            return
        }

        // アイコン番号選択モード中の処理
        if (iconMode) {
            handleIconSelection(text)
            return
        }

        // 入力モード中の処理
        if (inputMode) {
            handleInputMode(text)
            return
        }

        // 「ボタン一覧」コマンド判定
        val tLower = text.lowercase()
        if (tLower.contains("ボタン一覧") || tLower.contains("ボタンいちらん")
            || tLower.contains("ぼたん一覧") || tLower.contains("ぼたんいちらん")
            || (tLower.contains("ボタン") && tLower.contains("一覧"))
            || (tLower.contains("ぼたん") && tLower.contains("いちらん"))) {
            showIconOverlay()
            return
        }

        // 「入力モード」コマンド判定
        if (tLower.contains("入力モード")) {
            showInputOverlay()
            return
        }

        // 番号選択モード中の処理
        if (pendingMatches != null) {
            handleNumberSelection(text)
            return
        }

        // スクロールモード中の処理
        if (scrollMode) {
            handleScrollMode(text)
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
            is ParseResult.ElementGesture -> {
                val action = if (result.longPress) "長押し" else "タップ"
                commandName = if (result.longPress) "ELEMENT_LONG_PRESS" else "ELEMENT_TAP"
                commandDisplay = "「${result.query}」を$action"
            }
            is ParseResult.ScrollMode -> {
                commandName = "SCROLL_MODE"
                commandDisplay = "スクロールモード"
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
            is ParseResult.ElementGesture -> executeElementGesture(result.query, result.longPress, candidates)
            is ParseResult.ScrollMode -> enterScrollMode()
            null -> { /* 認識不能 */ }
        }
    }

    private fun enterScrollMode() {
        scrollMode = true
        overlayText?.showText("スクロールモード\n（上/下/左/右・キャンセルで終了）", autoDismissMs = 0)
        Log.d(TAG, "スクロールモード開始")
    }

    private fun handleScrollMode(text: String) {
        val t = text.lowercase()

        // キャンセル
        if (t.contains("キャンセル") || t.contains("やめ")) {
            exitScrollMode()
            overlayText?.showText("スクロールモード終了")
            return
        }

        // 方向判定
        val command = when {
            t.contains("上") -> GestureCommand.SWIPE_UP
            t.contains("下") -> GestureCommand.SWIPE_DOWN
            t.contains("左") -> GestureCommand.SWIPE_LEFT
            t.contains("右") -> GestureCommand.SWIPE_RIGHT
            else -> null
        }

        if (command != null) {
            val gesture = GestureExecutor.create(command, screenWidth, screenHeight, swipeRatio = 0.4f)
            dispatchGestureWithLog(gesture, "スクロール(${CommandParser.displayName(command)})")
            // モード継続 → オーバーレイ再表示
            overlayText?.showText("スクロールモード: ${CommandParser.displayName(command)}", autoDismissMs = 0)
        } else {
            // 認識できない入力 → ヘルプ再表示
            overlayText?.showText("スクロールモード\n（上/下/左/右・キャンセルで終了）", autoDismissMs = 0)
        }
    }

    private fun exitScrollMode() {
        scrollMode = false
        overlayText?.hide()
    }

    // 要素一覧モード（デバッグ用）
    private var dumpMode = false
    private var pendingDumpElements: List<ElementFinder.FoundElement>? = null

    /** クリック可能な要素にバッジを表示する（調査用） */
    private fun showDumpOverlay() {
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) {
            overlayText?.showText("画面情報を取得できません")
            return
        }

        val icons = ElementFinder.findClickableIconsAllWindows(allWindows)
        if (icons.isEmpty()) {
            overlayText?.showText("対象の要素がありません")
            return
        }

        pendingDumpElements = icons
        dumpMode = true
        overlayBadge?.show(icons)
        overlayText?.showText("番号で詳細表示・キャンセルで終了（${icons.size}件）", autoDismissMs = 0)
        Log.d(TAG, "要素一覧オーバーレイ表示: ${icons.size}件")
    }

    /** 要素一覧モード中の入力を処理する */
    private fun handleDumpSelection(text: String) {
        val t = text.lowercase()
        val icons = pendingDumpElements ?: return

        // キャンセル
        if (t.contains("キャンセル") || t.contains("やめ")) {
            exitDumpMode()
            overlayText?.showText("キャンセルしました")
            return
        }

        // 番号判定 → 詳細表示（バッジは維持）
        val number = parseNumber(t)
        if (number != null && number in 1..icons.size) {
            val el = icons[number - 1]
            val detail = "${number}. ${el.text}\nbounds=${el.bounds}"
            overlayText?.showText(detail, autoDismissMs = 0)
        } else {
            overlayText?.showText("番号で詳細表示・キャンセルで終了（${icons.size}件）", autoDismissMs = 0)
        }
    }

    /** 要素一覧モードを終了する */
    private fun exitDumpMode() {
        dumpMode = false
        pendingDumpElements = null
        overlayBadge?.hide()
        overlayText?.hide()
    }

    // --- アイコン番号選択モード（「ボタン一覧」） ---

    /** descなし＋テキストなしのクリック可能要素を収集し、番号バッジを表示する */
    private fun showIconOverlay() {
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) {
            overlayText?.showText("画面情報を取得できません")
            return
        }

        val icons = ElementFinder.findNoDescIconsAllWindows(allWindows)
        if (icons.isEmpty()) {
            overlayText?.showText("対象のボタンがありません")
            return
        }

        pendingIcons = icons
        iconMode = true
        overlayBadge?.show(icons)
        overlayText?.showText("番号でタップ・キャンセルで終了（${icons.size}件）", autoDismissMs = 0)
        Log.d(TAG, "アイコンオーバーレイ表示: ${icons.size}件")
    }

    /** アイコン番号選択モード中の入力を処理する */
    private fun handleIconSelection(text: String) {
        val t = text.lowercase()
        val icons = pendingIcons ?: return

        // キャンセル
        if (t.contains("キャンセル") || t.contains("やめ")) {
            exitIconMode()
            overlayText?.showText("キャンセルしました")
            return
        }

        // 番号判定
        val number = parseNumber(t)
        if (number != null && number in 1..icons.size) {
            val element = icons[number - 1]
            exitIconMode()
            gestureElement(element, longPress = false, "アイコンタップ")
        } else {
            // 認識できない入力 → ヘルプ再表示
            overlayText?.showText("番号でタップ・キャンセルで終了（${icons.size}件）", autoDismissMs = 0)
        }
    }

    /** アイコン番号選択モードを終了する */
    private fun exitIconMode() {
        iconMode = false
        pendingIcons = null
        overlayBadge?.hide()
        overlayText?.hide()
    }

    // --- 入力モード（「入力」） ---

    /** 編集可能なテキストフィールドを収集し、番号バッジを表示する */
    private fun showInputOverlay() {
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) {
            overlayText?.showText("画面情報を取得できません")
            return
        }

        val editTexts = ElementFinder.findEditTextsAllWindows(allWindows)
        if (editTexts.isEmpty()) {
            overlayText?.showText("入力欄がありません")
            return
        }

        if (editTexts.size == 1) {
            // 1件のみ → 即座にテキスト入力待ちへ
            selectedEditTextBounds = editTexts[0].bounds
            inputMode = true
            overlayText?.showText("テキストを話してください・キャンセルで終了", autoDismissMs = 0)
            Log.d(TAG, "入力モード開始（1件: ${editTexts[0].text}）")
            return
        }

        pendingEditTexts = editTexts
        inputMode = true
        overlayBadge?.show(editTexts)
        overlayText?.showText("番号で入力欄を選択・キャンセルで終了（${editTexts.size}件）", autoDismissMs = 0)
        Log.d(TAG, "入力モードオーバーレイ表示: ${editTexts.size}件")
    }

    /** 入力モード中の入力を処理する */
    private fun handleInputMode(text: String) {
        val t = text.lowercase()

        // キャンセル
        if (t.contains("キャンセル") || t.contains("やめ")) {
            exitInputMode()
            overlayText?.showText("キャンセルしました")
            return
        }

        // テキスト入力待ち状態（EditText選択済み）
        if (selectedEditTextBounds != null) {
            performSetText(text)
            return
        }

        // 番号選択（入力欄選択中）
        val editTexts = pendingEditTexts ?: return
        val number = parseNumber(t)
        if (number != null && number in 1..editTexts.size) {
            val element = editTexts[number - 1]
            selectedEditTextBounds = element.bounds
            overlayBadge?.hide()
            pendingEditTexts = null
            overlayText?.showText("「${element.text}」にテキストを話してください・キャンセルで終了", autoDismissMs = 0)
        } else {
            overlayText?.showText("番号で入力欄を選択・キャンセルで終了（${editTexts.size}件）", autoDismissMs = 0)
        }
    }

    /** 選択済みEditTextにテキストを設定する */
    private fun performSetText(text: String) {
        val bounds = selectedEditTextBounds ?: return
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) {
            overlayText?.showText("画面情報を取得できません")
            exitInputMode()
            return
        }

        val success = ElementFinder.setTextByBounds(allWindows, bounds, text)
        exitInputMode()
        if (success) {
            overlayText?.showText("「$text」を入力しました")
            Log.d(TAG, "テキスト入力成功: $text")
        } else {
            overlayText?.showText("入力に失敗しました")
            Log.d(TAG, "テキスト入力失敗: $text")
        }
    }

    /** 入力モードを終了する */
    private fun exitInputMode() {
        inputMode = false
        pendingEditTexts = null
        selectedEditTextBounds = null
        overlayBadge?.hide()
        overlayText?.hide()
    }

    // 番号選択モード用
    private var pendingMatches: List<ElementFinder.FoundElement>? = null

    // 番号選択後に長押しかタップか判別するため保持
    private var pendingLongPress = false

    private fun executeElementGesture(query: String, longPress: Boolean, candidates: List<String> = listOf(query)) {
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) {
            overlayText?.showText("画面情報を取得できません")
            return
        }

        // 全候補からクエリを抽出し、要素にヒットする候補を探す
        val gestureRegex = Regex("(.+?)を?(タップ|タッチ|クリック|押して|押す|長押し|ロングタップ|ロングプレス)")
        val queries = candidates.map { candidate ->
            gestureRegex.find(candidate.lowercase())?.groupValues?.get(1)?.trim() ?: query
        }.distinct()

        // 各クエリで検索し、最初にヒットしたものを採用
        val actionLabel = if (longPress) "長押し" else "タップ"
        for (q in queries) {
            val elements = ElementFinder.findElementsAllWindows(allWindows, q)
            if (elements.isNotEmpty()) {
                Log.d(TAG, "要素ヒット: クエリ「$q」で${elements.size}件")
                when {
                    elements.size == 1 -> gestureElement(elements[0], longPress, "要素$actionLabel")
                    else -> {
                        pendingLongPress = longPress
                        showNumberSelection(elements)
                    }
                }
                return
            }
        }

        // 部分一致で見つからなかった場合、Gemma3で全要素から最適な候補を選ぶ
        val matcher = llmMatcher
        if (matcher != null && matcher.isAvailable) {
            val allElements = ElementFinder.findAllClickableElementsAllWindows(allWindows)
            if (allElements.isNotEmpty()) {
                Log.d(TAG, "LLMマッチング開始: クエリ「$query」, 候補${allElements.size}件")
                Executors.newSingleThreadExecutor().execute {
                    val matched = matcher.findBestMatch(query, allElements.map { it.text })
                    Handler(Looper.getMainLooper()).post {
                        if (matched != null) {
                            val element = allElements.first { it.text == matched }
                            Log.d(TAG, "LLMマッチ: 「$matched」")
                            gestureElement(element, longPress, "要素$actionLabel(LLM)")
                        } else {
                            overlayText?.showText("「$query」が見つかりません")
                        }
                    }
                }
                return
            }
        }

        overlayText?.showText("「$query」が見つかりません")
    }

    private fun showNumberSelection(elements: List<ElementFinder.FoundElement>) {
        val limited = elements.take(5)
        pendingMatches = limited
        overlayBadge?.show(limited)
        overlayText?.showText("番号で選択・キャンセルで終了（${limited.size}件）", autoDismissMs = 0)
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
            val actionLabel = if (pendingLongPress) "番号選択長押し" else "番号選択タップ"
            gestureElement(element, pendingLongPress, actionLabel)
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
        pendingLongPress = false
        overlayBadge?.hide()
        overlayText?.hide()
    }

    /** 要素の中心にタップまたは長押しを実行する */
    private fun gestureElement(element: ElementFinder.FoundElement, longPress: Boolean, label: String) {
        val x = element.bounds.exactCenterX()
        val y = element.bounds.exactCenterY()
        val gesture = if (longPress) {
            GestureExecutor.createLongPressAt(x, y)
        } else {
            GestureExecutor.createTapAt(x, y)
        }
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
