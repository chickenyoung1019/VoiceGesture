package com.voicegesture.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Rect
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
    private var overlayBadge: OverlayBadgeManager? = null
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
        KanaConverter.init { timeoutHandler.post { overlayText?.showText("kuromoji準備完了") } }
        Log.d(TAG, "サービス接続完了")
    }

    // ボタンモード・要素モード中の画面変化検知用デバウンス
    private val badgeRefreshHandler = Handler(Looper.getMainLooper())
    private val badgeRefreshRunnable = Runnable { refreshBadgeOverlay() }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!iconMode && !dumpMode) return
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            // 300msデバウンスでバッジを更新（連続イベントをまとめる）
            badgeRefreshHandler.removeCallbacks(badgeRefreshRunnable)
            badgeRefreshHandler.postDelayed(badgeRefreshRunnable, 300)
        }
    }

    /**
     * バッジ収集・表示の共通処理（ボタンモード・要素モード両方で使用）。
     * showIconOverlay/showDumpOverlayからの初回表示と、
     * onAccessibilityEventからのリアルタイム更新の両方で呼ばれる。
     */
    private fun refreshBadgeOverlay() {
        val allWindows = windows ?: return
        val icons = ElementFinder.findClickableIconsAllWindows(allWindows)
        when {
            iconMode -> {
                if (icons.isEmpty()) { exitIconMode(); return }
                pendingIcons = icons
            }
            dumpMode -> {
                if (icons.isEmpty()) { exitDumpMode(); return }
                pendingDumpElements = icons
            }
            else -> return
        }
        overlayBadge?.show(icons)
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
        cancelMacro()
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

    // 誤爆防止: 日常会話・UI要素に登場しにくい複合語のみ使用
    // 「停止」「終了」「ストップ」は文章中に頻出するため除外
    private val stopKeywords = listOf("マイクオフ")

    /** 停止キーワード判定 */
    private fun isStopCommand(text: String): Boolean =
        stopKeywords.any { text.contains(it) }

    // スクロールモード
    private var scrollMode = false

    // アイコン番号選択モード（「ボタン一覧」で発動）
    private var iconMode = false
    private var pendingIcons: List<ElementFinder.FoundElement>? = null

    // 入力モード（「入力モード」で発動）
    private var inputMode = false
    private var pendingEditTexts: List<ElementFinder.FoundElement>? = null
    private var selectedEditTextBounds: Rect? = null
    private var pendingInputText: String? = null  // 確定待ちテキスト

    // 入力確定タイマー（1分未入力で自動確定）
    private val inputConfirmHandler = Handler(Looper.getMainLooper())
    private val inputConfirmTimeoutMs = 60_000L
    private val inputConfirmRunnable = Runnable {
        Log.d(TAG, "入力モード: 1分タイムアウトで自動確定")
        confirmPendingInput()
    }

    private fun handleVoiceResult(candidates: List<String>) {
        val text = candidates.first()

        // モード中はオーバーレイ表示をスキップ
        if (pendingMatches == null && !scrollMode && !iconMode && !inputMode && !dumpMode) {
            overlayText?.showText("「$text」")
        }
        resetTimeout()

        val tLower = text.lowercase()

        // 停止コマンド判定（CommandParser前に処理）
        if (isStopCommand(text)) {
            overlayText?.showText("音声認識を停止しました")
            stopAndNotify()
            return
        }

        // 要素モード中の処理
        if (dumpMode) {
            handleDumpSelection(text)
            return
        }

        // ボタンモード中の処理
        if (iconMode) {
            handleIconSelection(text)
            return
        }

        // 入力モード中の処理
        if (inputMode) {
            handleInputMode(text)
            return
        }

        // 「要素モード」コマンド判定
        if (tLower.contains("要素モード")) {
            showDumpOverlay()
            return
        }

        // 「ボタンモード」コマンド判定
        if (tLower.contains("ボタンモード") || tLower.contains("ぼたんもーど")) {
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
            is ParseResult.ElementSwipe -> {
                commandName = "ELEMENT_SWIPE"
                commandDisplay = "「${result.query}」を${CommandParser.displayName(result.direction)}"
            }
            is ParseResult.ElementPinch -> {
                commandName = "ELEMENT_PINCH"
                commandDisplay = "「${result.query}」を${if (result.expand) "ピンチアウト" else "ピンチイン"}"
            }
            is ParseResult.ScrollMode -> {
                commandName = "SCROLL_MODE"
                commandDisplay = "スクロールモード"
            }
            is ParseResult.Macro -> {
                commandName = "MACRO"
                commandDisplay = "マクロ: ${result.name}"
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
            is ParseResult.ElementSwipe -> executeElementSwipe(result.query, result.direction, candidates)
            is ParseResult.ElementPinch -> executeElementPinch(result.query, result.expand, candidates)
            is ParseResult.ScrollMode -> enterScrollMode()
            is ParseResult.Macro -> executeMacro(result.name, result.steps)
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
        if (t.contains("キャンセル")) {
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
        if (windows.isNullOrEmpty()) { overlayText?.showText("画面情報を取得できません"); return }
        dumpMode = true
        refreshBadgeOverlay()
        if (!dumpMode) { overlayText?.showText("対象の要素がありません"); return }
        overlayText?.showText("番号で詳細表示・キャンセルで終了（${pendingDumpElements?.size}件）", autoDismissMs = 0)
        Log.d(TAG, "要素モード開始: ${pendingDumpElements?.size}件")
    }

    /** 要素一覧モード中の入力を処理する */
    private fun handleDumpSelection(text: String) {
        val t = text.lowercase()
        val icons = pendingDumpElements ?: return

        // キャンセル
        if (t.contains("キャンセル")) {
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

    // --- ボタンモード（「ボタンモード」） ---

    /** テキストなしのクリック可能要素を収集し、番号バッジを表示する */
    private fun showIconOverlay() {
        if (windows.isNullOrEmpty()) { overlayText?.showText("画面情報を取得できません"); return }
        iconMode = true
        refreshBadgeOverlay()
        if (!iconMode) { overlayText?.showText("対象のボタンがありません"); return }
        overlayText?.showText("番号でタップ・キャンセルで終了（${pendingIcons?.size}件）", autoDismissMs = 0)
        Log.d(TAG, "ボタンモード開始: ${pendingIcons?.size}件")
    }

    /** アイコン番号選択モード中の入力を処理する */
    private fun handleIconSelection(text: String) {
        val t = text.lowercase()
        val icons = pendingIcons ?: return

        // キャンセル
        if (t.contains("キャンセル")) {
            exitIconMode()
            overlayText?.showText("キャンセルしました")
            return
        }

        // 番号判定
        val number = parseNumber(t)
        if (number != null && number in 1..icons.size) {
            val element = icons[number - 1]
            gestureElement(element, longPress = false, "アイコンタップ")
            overlayText?.showText("「${element.text}」をタップしました")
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

        // テキスト入力待ち状態（EditText選択済み）
        if (selectedEditTextBounds != null) {
            // 確定トリガー（誤爆しにくい複合語）
            if (t.contains("入力確定")) {
                confirmPendingInput()
                return
            }
            // キャンセル: テキストありならやり直し、なしなら終了
            if (t.contains("キャンセル")) {
                if (pendingInputText != null) {
                    cancelInputConfirmTimer()
                    pendingInputText = null
                    overlayText?.showText("テキストを話してください・「入力確定」で入力・キャンセルで終了", autoDismissMs = 0)
                } else {
                    exitInputMode()
                    overlayText?.showText("キャンセルしました")
                }
                return
            }
            // 発話するたびに追記（上書きではなく連結）、タイマーリセット
            pendingInputText = if (pendingInputText.isNullOrEmpty()) text else "$pendingInputText $text"
            resetInputConfirmTimer()
            overlayText?.showText("「$pendingInputText」\n「入力確定」または1分で自動入力", autoDismissMs = 0)
            return
        }

        // 入力欄選択フェーズのキャンセル → 終了
        if (t.contains("キャンセル")) {
            exitInputMode()
            overlayText?.showText("キャンセルしました")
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
            overlayText?.showText("テキストを話してください・「入力確定」で入力・キャンセルで終了", autoDismissMs = 0)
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

    /** 確定待ちテキストを入力して入力モードを終了する */
    private fun confirmPendingInput() {
        cancelInputConfirmTimer()
        val text = pendingInputText
        pendingInputText = null
        if (text != null) {
            performSetText(text)
        } else {
            exitInputMode()
        }
    }

    private fun resetInputConfirmTimer() {
        inputConfirmHandler.removeCallbacks(inputConfirmRunnable)
        inputConfirmHandler.postDelayed(inputConfirmRunnable, inputConfirmTimeoutMs)
    }

    private fun cancelInputConfirmTimer() {
        inputConfirmHandler.removeCallbacks(inputConfirmRunnable)
    }

    /** 入力モードを終了する */
    private fun exitInputMode() {
        cancelInputConfirmTimer()
        inputMode = false
        pendingInputText = null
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

        overlayText?.showText("「$query」が見つかりません")
    }

    /** 要素を探してその位置でスワイプする */
    private fun executeElementSwipe(query: String, direction: GestureCommand, candidates: List<String>) {
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) { overlayText?.showText("画面情報を取得できません"); return }
        val gestureRegex = Regex("(.+?)を(上|下|左|右)に?スワイプ")
        val queries = candidates.map { gestureRegex.find(it.lowercase())?.groupValues?.get(1)?.trim() ?: query }.distinct()
        for (q in queries) {
            val elements = ElementFinder.findElementsAllWindows(allWindows, q)
            if (elements.isNotEmpty()) {
                val el = elements[0]
                val gesture = GestureExecutor.createSwipeAt(el.bounds.exactCenterX(), el.bounds.exactCenterY(), direction, screenHeight)
                dispatchGestureWithLog(gesture, "要素スワイプ: $q ${CommandParser.displayName(direction)}")
                return
            }
        }
        overlayText?.showText("「$query」が見つかりません")
    }

    /** 要素を探してその位置でピンチする */
    private fun executeElementPinch(query: String, expand: Boolean, candidates: List<String>) {
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) { overlayText?.showText("画面情報を取得できません"); return }
        val gestureRegex = Regex("(.+?)を(ピンチイン|ピンチアウト)")
        val queries = candidates.map { gestureRegex.find(it.lowercase())?.groupValues?.get(1)?.trim() ?: query }.distinct()
        for (q in queries) {
            val elements = ElementFinder.findElementsAllWindows(allWindows, q)
            if (elements.isNotEmpty()) {
                val el = elements[0]
                val gesture = GestureExecutor.createPinchAt(el.bounds.exactCenterX(), el.bounds.exactCenterY(), screenHeight, expand)
                val label = if (expand) "ピンチアウト" else "ピンチイン"
                dispatchGestureWithLog(gesture, "要素$label: $q")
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
        if (t.contains("キャンセル")) {
            clearPendingMatches()
            overlayText?.showText("キャンセルしました")
            return
        }

        // 番号判定
        val number = parseNumber(t)
        if (number != null && number in 1..matches.size) {
            val element = matches[number - 1]
            val isLongPress = pendingLongPress  // clearPendingMatches()より前に保存
            clearPendingMatches()
            val actionLabel = if (isLongPress) "番号選択長押し" else "番号選択タップ"
            gestureElement(element, isLongPress, actionLabel)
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

        // kuromoji経由でひらがなに変換してから数字判定
        val kana = KanaConverter.toHiragana(text)
        val numberMap = mapOf(
            "いち" to 1, "に" to 2, "さん" to 3, "よん" to 4, "し" to 4, "ご" to 5
        )
        for ((key, value) in numberMap) {
            if (kana.contains(key)) return value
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

    // --- マクロ実行 ---

    private var macroRunning = false
    private val macroHandler = Handler(Looper.getMainLooper())

    /** マクロのステップを順次実行する */
    private fun executeMacro(name: String, steps: List<MacroStep>) {
        if (macroRunning) {
            overlayText?.showText("マクロ実行中です")
            return
        }
        macroRunning = true
        overlayText?.showText("マクロ「$name」開始（${steps.size}ステップ）")
        Log.d(TAG, "マクロ開始: $name（${steps.size}ステップ）")
        executeMacroStep(name, steps, 0)
    }

    /** マクロの各ステップを遅延実行する */
    private fun executeMacroStep(name: String, steps: List<MacroStep>, index: Int) {
        if (index >= steps.size) {
            macroRunning = false
            overlayText?.showText("マクロ「$name」完了")
            Log.d(TAG, "マクロ完了: $name")
            return
        }

        val step = steps[index]
        val stepLabel = "マクロ[$name] ステップ${index + 1}/${steps.size}"
        Log.d(TAG, "$stepLabel: $step")

        // ステップ間のディレイ（初回は即実行、2回目以降はステップ定義のdelayMsを使用）
        val delayMs = if (index == 0) 0L else step.delayMs

        macroHandler.postDelayed({
            if (!macroRunning) return@postDelayed  // キャンセルされた場合

            when (step) {
                is MacroStep.LongPressCenter -> {
                    val cx = screenWidth / 2f
                    val cy = screenHeight / 2f
                    val gesture = GestureExecutor.createLongPressAt(cx, cy)
                    overlayText?.showText("$stepLabel: 画面中央を長押し")
                    dispatchGesture(gesture, object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            Log.d(TAG, "$stepLabel: 長押し完了")
                            executeMacroStep(name, steps, index + 1)
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            Log.d(TAG, "$stepLabel: 長押しキャンセル")
                            macroRunning = false
                            overlayText?.showText("マクロ「$name」失敗: 長押しキャンセル")
                        }
                    }, null)
                }

                is MacroStep.TapCenter -> {
                    val cx = screenWidth / 2f
                    val cy = screenHeight / 2f
                    val gesture = GestureExecutor.createTapAt(cx, cy)
                    overlayText?.showText("$stepLabel: 画面中央をタップ")
                    dispatchGesture(gesture, object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            Log.d(TAG, "$stepLabel: タップ完了")
                            executeMacroStep(name, steps, index + 1)
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            Log.d(TAG, "$stepLabel: タップキャンセル")
                            macroRunning = false
                            overlayText?.showText("マクロ「$name」失敗: タップキャンセル")
                        }
                    }, null)
                }

                is MacroStep.TapElement -> {
                    overlayText?.showText("$stepLabel: 「${step.query}」をタップ")
                    macroTapElement(name, steps, index, step.query, longPress = false)
                }

                is MacroStep.LongPressElement -> {
                    overlayText?.showText("$stepLabel: 「${step.query}」を長押し")
                    macroTapElement(name, steps, index, step.query, longPress = true)
                }

                is MacroStep.RunCommand -> {
                    overlayText?.showText("$stepLabel: ${CommandParser.displayName(step.command)}")
                    executeCommand(step.command)
                    // コマンド実行後に次ステップへ
                    executeMacroStep(name, steps, index + 1)
                }
            }
        }, delayMs)
    }

    /** マクロ用: 要素をタップ/長押しし、見つからなければリトライする */
    private fun macroTapElement(
        name: String, steps: List<MacroStep>, index: Int,
        query: String, longPress: Boolean, retryCount: Int = 0
    ) {
        val maxRetry = 3
        val allWindows = windows
        if (allWindows.isNullOrEmpty()) {
            if (retryCount < maxRetry) {
                Log.d(TAG, "マクロ[$name] 「$query」ウィンドウ取得待ち（リトライ${retryCount + 1}）")
                macroHandler.postDelayed({ macroTapElement(name, steps, index, query, longPress, retryCount + 1) }, 1000)
            } else {
                macroRunning = false
                overlayText?.showText("マクロ「$name」失敗: 画面情報を取得できません")
            }
            return
        }

        val elements = ElementFinder.findElementsAllWindows(allWindows, query)
        if (elements.isEmpty()) {
            if (retryCount < maxRetry) {
                Log.d(TAG, "マクロ[$name] 「$query」未検出（リトライ${retryCount + 1}）")
                macroHandler.postDelayed({ macroTapElement(name, steps, index, query, longPress, retryCount + 1) }, 1000)
            } else {
                macroRunning = false
                overlayText?.showText("マクロ「$name」失敗: 「$query」が見つかりません")
            }
            return
        }

        val el = elements[0]
        val gesture = if (longPress) {
            GestureExecutor.createLongPressAt(el.bounds.exactCenterX(), el.bounds.exactCenterY())
        } else {
            GestureExecutor.createTapAt(el.bounds.exactCenterX(), el.bounds.exactCenterY())
        }
        val actionLabel = if (longPress) "長押し" else "タップ"
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                Log.d(TAG, "マクロ[$name] 「$query」$actionLabel 完了")
                executeMacroStep(name, steps, index + 1)
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                Log.d(TAG, "マクロ[$name] 「$query」$actionLabel キャンセル")
                macroRunning = false
                overlayText?.showText("マクロ「$name」失敗: $actionLabel キャンセル")
            }
        }, null)
    }

    /** マクロ実行をキャンセルする */
    private fun cancelMacro() {
        if (macroRunning) {
            macroRunning = false
            macroHandler.removeCallbacksAndMessages(null)
            overlayText?.showText("マクロをキャンセルしました")
            Log.d(TAG, "マクロキャンセル")
        }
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
