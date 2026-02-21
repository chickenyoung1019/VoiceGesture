# VoiceGesture 開発ガイド

## 概要
音声コマンドでジェスチャー（スワイプ・タップ・ピンチ等）とシステム操作を実行するAndroidアプリ。
Google Voice Accessでは不可能なスワイプ・ピンチイン/アウト・長押しを音声で代替する。
画面上の要素を名前指定でタップする機能も搭載。

## プロジェクト情報

| 項目 | 値 |
|------|-----|
| アプリ名 | 音声ジェスチャー |
| パッケージ名 | `com.voicegesture.app` |
| SDK | minSdk 24 / targetSdk 34 / compileSdk 34 |
| 言語 | Kotlin 1.9.0 |

## 言語設定
- 常に日本語で会話・コメント・ドキュメント

## アーキテクチャ

```
[音声] → VoiceRecognizer → GestureService.handleVoiceResult(candidates)
  1. tLower = text.lowercase()
  2. オーバーレイ表示（pendingMatches/scrollMode/iconMode/inputMode/dumpMode 中はスキップ）
  3. タイムアウトリセット
  4. 停止コマンド判定（CommandParser外） → stopAndNotify() して return
  5. dumpMode 中 → handleDumpSelection() して return
  6. iconMode 中 → handleIconSelection() して return
  7. inputMode 中 → handleInputMode() して return
  8. 「要素モード」キーワード → showDumpOverlay() して return
  9. 「ボタンモード」キーワード → showIconOverlay() して return
 10. 「入力モード」キーワード → showInputOverlay() して return
 11. pendingMatches != null → handleNumberSelection() して return
 12. scrollMode 中 → handleScrollMode() して return
 13. CommandParser.parse(text) → ParseResult
 14. ブロードキャスト送信（MainActivity 向け）
 15. ParseResult.Command        → executeCommand()
     ParseResult.ElementGesture → executeElementGesture(query, longPress, candidates)
     ParseResult.ElementSwipe   → executeElementSwipe(query, direction, candidates)
     ParseResult.ElementPinch   → executeElementPinch(query, expand, candidates)
     ParseResult.ScrollMode     → enterScrollMode()
     null                       → 何もしない
```

## ファイル構成

| ファイル | 役割 |
|---------|------|
| `MainActivity.kt` | UI: ON/OFF・状態表示・権限管理・フローティングボタンON/OFF |
| `GestureService.kt` | AccessibilityService: コマンド実行・音声認識管理・モード管理・オーバーレイ・タイムアウト |
| `GestureExecutor.kt` | ジェスチャー生成（スワイプ/タップ/長押し/ピンチ、要素座標ベース） |
| `VoiceRecognizer.kt` | SpeechRecognizerラッパー（連続リスニング、オフライン優先） |
| `CommandParser.kt` | 音声テキスト → `ParseResult`（`Command`/`ElementGesture`/`ElementSwipe`/`ElementPinch`/`ScrollMode`）変換 |
| `FloatingButtonManager.kt` | フローティングボタン表示・ドラッグ・タップ（TYPE_ACCESSIBILITY_OVERLAY） |
| `OverlayTextManager.kt` | 認識テキスト・ガイドのオーバーレイ表示 |
| `OverlayBadgeManager.kt` | 番号バッジオーバーレイ表示（単一Canvas View、各種モードで共用） |
| `ElementFinder.kt` | AccessibilityNodeツリー検索・テキスト正規化（normalizeMap） |

## 音声コマンド一覧

### 通常コマンド（CommandParser.parse()が処理）

| コマンド | トリガーキーワード | 実装 |
|---------|-----------------|------|
| 上スワイプ | 上スワイプ | dispatchGesture |
| 下スワイプ | 下スワイプ | dispatchGesture |
| 左スワイプ | 左スワイプ | dispatchGesture |
| 右スワイプ | 右スワイプ | dispatchGesture |
| ピンチイン | ピンチイン | dispatchGesture（比率0.4f） |
| ピンチアウト | ピンチアウト | dispatchGesture（比率0.25f） |
| ホーム | ホーム | GLOBAL_ACTION_HOME |
| 戻る | 戻る / バック | GLOBAL_ACTION_BACK |
| 最近のアプリ | 履歴モード | GLOBAL_ACTION_RECENTS |
| 通知（トグル） | 通知モード | GLOBAL_ACTION_NOTIFICATIONS ↔ BACK |
| 要素タップ | 〇〇をタップ/タッチ/クリック/押して/押す | ElementFinder → dispatchGesture |
| 要素長押し | 〇〇を長押し/ロングタップ/ロングプレス | ElementFinder → dispatchGesture |
| 要素スワイプ | 〇〇を上/下/左/右にスワイプ | ElementFinder → createSwipeAt() |
| 要素ピンチ | 〇〇をピンチイン/ピンチアウト | ElementFinder → createPinchAt() |
| スクロールモード | スクロールモード | enterScrollMode() |

### CommandParser外で処理するコマンド

| コマンド | トリガーキーワード | 処理 |
|---------|-----------------|------|
| 停止 | マイクオフ | stopAndNotify()（最優先、誤爆防止で複合語限定） |
| ボタンモード | ボタンモード | showIconOverlay() |
| 入力モード | 入力モード | showInputOverlay() |
| 要素モード | 要素モード | showDumpOverlay() |

## モード一覧

### スクロールモード（scrollMode）
- **発動**: 「スクロールモード」のみ（誤爆防止）
- **動作**: 上/下/左/右を繰り返し発話してスクロール。オーバーレイでガイド表示。
- **終了**: 「キャンセル」

### ボタンモード（iconMode）
- **発動**: 「ボタンモード」
- **対象**: `ElementFinder.findClickableIconsAllWindows()` — text なし + クリック可能/長押し可能/チェック可能（descはあってもOK）
- **動作**: 番号バッジを画面上に表示 → 番号を発話するとタップ → タップ後にdescをオーバーレイ表示（次回から直接descでタップ可能）
- **リアルタイム更新**: `onAccessibilityEvent`で画面変化を検知し300msデバウンスで自動更新
- **終了**: 「キャンセル」

### 入力モード（inputMode）
- **発動**: 「入力モード」
- **対象**: `ElementFinder.findEditTextsAllWindows()` — isEditable / ACTION_SET_TEXT / EditTextクラス / hintText持ちクリック可能
- **動作**:
  - 1件のみ → 即テキスト待ち
  - 複数件 → 番号バッジ表示 → 番号で欄選択 → テキスト待ち
  - テキスト入力: 発話するたびに追記（連結）、1分タイムアウトで自動確定
  - 「入力確定」で即確定
  - キャンセル: テキストありならやり直し、なしなら終了
  - テキスト確定: ACTION_FOCUS → ACTION_CLICK → ACTION_SET_TEXT
- **終了**: 「キャンセル」（テキストなし時）

### 番号選択モード（pendingMatches）
- **発動**: 要素タップ/長押しで複数件ヒット時に自動発動
- **動作**: 最大5件を番号バッジ表示 → 番号でタップ/長押し
- **終了**: 「キャンセル」

### 要素モード（dumpMode）※デバッグ用
- **発動**: 「要素モード」/ フローティングボタン長押し
- **対象**: `ElementFinder.findClickableIconsAllWindows()` — text なし + クリック可能
- **動作**: 番号バッジ表示 → 番号で詳細情報（desc・bounds）をオーバーレイ表示
- **リアルタイム更新**: ボタンモードと同様に300msデバウンス自動更新
- **終了**: 「キャンセル」

## バッジ表示（OverlayBadgeManager）

- 単一の全画面 `View`（Canvas描画）で全バッジをまとめて描画
- `WindowManager.addView()` は初回のみ、更新は `invalidate()` のみ（軽量）
- `refreshBadgeOverlay()` がボタンモード・要素モード共通のバッジ収集・更新関数
- `showIconOverlay()` / `showDumpOverlay()` はモード設定後に `refreshBadgeOverlay()` を呼ぶ
- バッジ位置: 要素の上端中央（`getLocationOnScreen()` でCanvas座標系を補正）

## 要素タップのマッチングロジック

```
executeElementGesture(query, longPress, candidates)
  1. 全候補（candidates）から gestureRegex でクエリを抽出（重複除去）
  2. 各クエリを ElementFinder.findElementsAllWindows(windows, query) で検索
  3. 最初にヒットしたクエリ・結果を採用
     - 1件   → gestureElement() で即タップ/長押し
     - 複数件 → showNumberSelection()（最大5件、番号選択モードへ）
     - 全クエリ0件 → 「〇〇が見つかりません」表示
```

### ElementFinder.findElementsAllWindows の動作
- 全ウィンドウ（ポップアップ等含む）のノードツリーを再帰探索
- `node.text` と `node.contentDescription` 両方を検索対象
- クエリ側・要素テキスト側の**双方**に `normalizeMap` を適用してから部分一致
- 同じboundsまたは包含関係のboundsは重複除外（親子ノードの重複対策）

### 数字パース（parseNumber）
- アラビア数字優先（1, 2, 3…）
- 漢数字: 一/二/三/四/五
- ひらがな: いち/に/さん/よん/し/ご

## GestureExecutorの座標計算

- `createSwipeAt(cx, cy, direction, screenHeight)` — 要素中心座標でスワイプ
- `createPinchAt(cx, cy, screenHeight, expand)` — 要素中心座標でピンチ（上下対称、画面端clamp）
- ピンチイン比率 0.4f / ピンチアウト比率 0.25f
- 全座標を `maxOf(0f, ...)` クランプ（Path bounds negative クラッシュ防止）

## 音声認識の誤変換対策（normalizeMap）

`ElementFinder.kt` の `normalizeMap` で同音異字・表記ゆれを正規化。
クエリ側とUI要素テキスト側の**双方**に適用される。

### ルール
- 音声認識の誤変換が見つかったら追加する
- 形式: `"音声認識側の誤変換/表記" to "UI要素側の表記"`
- 基本方針: ひらがなUI要素に合わせてひらがなに統一

### 現在の登録内容（ElementFinder.kt）
```kotlin
"全て" to "すべて"
"全部" to "すべて"
"貼り付け" to "はりつけ"
"切り取り" to "きりとり"
"探す" to "さがす"
```

### 今後の実装: kanaファジーマッチング（設計済み・未実装）

normalizeMapの個別対応を廃止し、kuromoji + Levenshteinによるkana変換ファジーマッチングに根本変更する。

#### 既存との比較

| ケース | 既存 | 新ロジック |
|--------|------|-----------|
| `探す`(ASR) ↔ `さがす`(UI) | ❌ normalizeMap必須 | ✅ kana変換で両方`さがす` |
| `ホーム` ↔ `ほーむ` | ❌ lowercase()はカタカナ変換しない | ✅ kana変換で両方`ほーむ` |
| `アクション` ↔ `オークション` | ❌ 部分一致なし | ✅ 窓i=1でscore 0.8 |
| `アクション` ↔ `さがす` | ✅ 正しく除外 | ✅ score 0.0で除外 |
| マッチング方式 | 二値（ヒット/ミス） | スコア（0〜1.0） |
| 候補処理 | 順番に試して最初のヒットで打ち切り | 全候補を並列スコアリング |

#### ライブラリ
- `com.atilika.kuromoji:kuromoji-ipadic:0.9.0`（~20MB、APKサイズ増加を許容）

#### スコアリング設計

```
extractedQueries = 全ASR候補からgestureRegexで抽出（重複除去）

kanaQuery = KanaConverter.toHiragana(extractedQueries[0])  // ASR第1候補のみkana変換（音ベース）
fallback  = extractedQueries[1..9]                         // ASR第2〜10候補は原本のまま

score(node) = max(
  fallback.any { normalize(node.text).contains(it) } → 1.0   // 既存の部分一致（そのまま引き継ぎ）
  kana(node).contains(kanaQuery)                      → 1.0   // kana部分一致
  slidingWindowFuzzy(kanaQuery, kana(node))           → 0〜1  // kanaファジー（部分一致ベース）
)

threshold = 0.7
score >= 0.7 の全ノード → 0件:見つからない / 1件:即タップ / 複数:番号選択（既存）
```

#### slidingWindowFuzzy

- `kanaQuery.length ≤ nodeKana.length`: kanaQueryサイズの窓をnodeKanaでスライドし最大類似度
- `kanaQuery.length > nodeKana.length`: 直接比較
- `stringSimilarity(a,b) = 1 - levenshtein(a,b) / max(a.length, b.length)`

#### シミュレーション例（ASR: `"アクション"` → kanaQuery: `"あくしょん"`）

| ノード | nodeKana | 最高スコア | 採否 |
|--------|----------|-----------|------|
| `さがす` | `さがす` | 0.0（全置換） | 除外 ✅ |
| `オークション` | `おーくしょん` | 0.8（窓i=1: `ーくしょん` vs `あくしょん`、差1文字） | 採用 ✅ |
| `リアクション` | `りあくしょん` | 1.0（窓i=1: `あくしょん` 完全一致） | 採用→番号選択 ✅ |

#### 実装ファイル計画

| ファイル | 変更内容 |
|---------|---------|
| `build.gradle.kts` | `kuromoji-ipadic:0.9.0` 追加 |
| `KanaConverter.kt` (新規) | kuromorjiラッパー。`init()`でBGスレッド辞書ロード、`toHiragana(text)`、カタカナ→ひらがなフォールバック |
| `ElementFinder.kt` | `FoundElement`に`score: Float = 1.0f`追加。`findElementsScored(windows, kanaQuery, fallbackQueries, threshold=0.7f)`追加（既存メソッド維持） |
| `GestureService.kt` | `onServiceConnected()`で`KanaConverter.init()`呼び出し。`executeElementGesture()`を`findElementsScored`使用に変更 |

## 音声認識（VoiceRecognizer.kt）

- エンジン: Android SpeechRecognizer（Google）
- `EXTRA_PREFER_OFFLINE = true` — オフライン優先（機内モードと同等速度）
- `EXTRA_MAX_RESULTS = 20` — 最大20候補取得（要素マッチングに活用）
- `EXTRA_PARTIAL_RESULTS = true` — 途中経過をリアルタイムオーバーレイ表示
- エラー後200ms遅延で自動再開（連続リスニング）

## 自動タイムアウト
- 音声入力から1分間無操作で自動停止（バッテリー節約）
- 音声入力があるたびにタイマーリセット

## 権限

| 権限 | 用途 |
|------|------|
| `RECORD_AUDIO` | マイク（ランタイム権限） |
| `BIND_ACCESSIBILITY_SERVICE` | ジェスチャー実行・オーバーレイ表示・ウィンドウ情報取得 |

## AccessibilityService設定（accessibility_service_config.xml）
- `canPerformGestures="true"` — ジェスチャー実行
- `canRetrieveWindowContent="true"` — ノードツリー取得
- `flagRetrieveInteractiveWindows` — 全ウィンドウ（ポップアップ含む）のノード取得
