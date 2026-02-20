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
  1. オーバーレイ表示（pendingMatches/scrollMode/iconMode/inputMode/dumpMode 中はスキップ）
  2. タイムアウトリセット
  3. 停止コマンド判定（CommandParser外） → stopAndNotify() して return
  4. 「要素一覧/要素リスト」 → showDumpOverlay() して return
  5. dumpMode 中 → handleDumpSelection() して return
  6. iconMode 中 → handleIconSelection() して return
  7. inputMode 中 → handleInputMode() して return
  8. 「ボタン一覧」系キーワード → showIconOverlay() して return
  9. 「入力モード」キーワード → showInputOverlay() して return
 10. pendingMatches != null → handleNumberSelection() して return
 11. scrollMode 中 → handleScrollMode() して return
 12. CommandParser.parse(text) → ParseResult
 13. ブロードキャスト送信（MainActivity 向け）
 14. ParseResult.Command       → executeCommand()
     ParseResult.ElementGesture → executeElementGesture(query, longPress, candidates)
     ParseResult.ScrollMode     → enterScrollMode()
     null                       → 何もしない
```

## ファイル構成

| ファイル | 役割 |
|---------|------|
| `MainActivity.kt` | UI: ON/OFF・状態表示・権限管理・フローティングボタンON/OFF |
| `GestureService.kt` | AccessibilityService: コマンド実行・音声認識管理・モード管理・オーバーレイ・タイムアウト |
| `GestureExecutor.kt` | ジェスチャー生成（スワイプ/タップ/長押し/ピンチ） |
| `VoiceRecognizer.kt` | SpeechRecognizerラッパー（連続リスニング、オフライン優先） |
| `CommandParser.kt` | 音声テキスト → `ParseResult`（`Command` / `ElementGesture` / `ScrollMode`）変換 |
| `FloatingButtonManager.kt` | フローティングボタン表示・ドラッグ・タップ（TYPE_ACCESSIBILITY_OVERLAY） |
| `OverlayTextManager.kt` | 認識テキスト・ガイドのオーバーレイ表示 |
| `OverlayBadgeManager.kt` | 番号バッジオーバーレイ表示（各種モードで共用） |
| `ElementFinder.kt` | AccessibilityNodeツリー検索・テキスト正規化（normalizeMap） |

## 音声コマンド一覧

### 通常コマンド（CommandParser.parse()が処理）

| コマンド | トリガーキーワード | 実装 |
|---------|-----------------|------|
| 上スワイプ | 上 + スワイプ/スクロール/フリック | dispatchGesture |
| 下スワイプ | 下 + スワイプ/スクロール/フリック | dispatchGesture |
| 左スワイプ | 左 + スワイプ/スクロール/フリック | dispatchGesture |
| 右スワイプ | 右 + スワイプ/スクロール/フリック | dispatchGesture |
| ピンチイン | ピンチイン / 縮小 | dispatchGesture |
| ピンチアウト | ピンチアウト / 拡大 | dispatchGesture |
| ホーム | ホーム | GLOBAL_ACTION_HOME |
| 戻る | 戻る / バック | GLOBAL_ACTION_BACK |
| 最近のアプリ | 進む / 履歴 / 最近 | GLOBAL_ACTION_RECENTS |
| 通知（トグル） | 通知 | GLOBAL_ACTION_NOTIFICATIONS ↔ BACK |
| 要素タップ | 〇〇をタップ/タッチ/クリック/押して/押す | ElementFinder → dispatchGesture |
| 要素長押し | 〇〇を長押し/ロングタップ/ロングプレス | ElementFinder → dispatchGesture |
| スクロールモード開始 | スワイプ/スクロール/フリック（方向なし） | enterScrollMode() |

### CommandParser外で処理するコマンド

| コマンド | トリガーキーワード | 処理 |
|---------|-----------------|------|
| 停止 | 停止 / 終了 / ストップ | stopAndNotify()（最優先） |
| ボタン一覧 | ボタン一覧 / ぼたん一覧 / ぼたんいちらん 等 | showIconOverlay() |
| 入力モード | 入力モード | showInputOverlay() |
| 要素一覧（デバッグ） | 要素一覧 / 要素リスト | showDumpOverlay() |

## モード一覧

### スクロールモード（scrollMode）
- **発動**: スワイプ/スクロール/フリック（方向なし）
- **動作**: 上/下/左/右を繰り返し発話してスクロール。オーバーレイでガイド表示。
- **終了**: 「キャンセル」「やめ」

### ボタン一覧モード（iconMode）
- **発動**: 「ボタン一覧」系キーワード
- **対象**: `ElementFinder.findNoDescIconsAllWindows()` — text/desc なし + クリック可能/長押し可能/チェック可能な要素
- **動作**: 番号バッジを画面上に表示 → 番号を発話するとタップ
- **終了**: 「キャンセル」「やめ」

### 入力モード（inputMode）
- **発動**: 「入力モード」
- **対象**: `ElementFinder.findEditTextsAllWindows()` — isEditable / ACTION_SET_TEXT / EditTextクラス / hintText持ちクリック可能
- **動作**:
  - 1件のみ → 即テキスト待ち（次の発話がそのままテキスト入力）
  - 複数件 → 番号バッジ表示 → 番号で欄選択 → テキスト待ち
  - テキスト入力: ACTION_FOCUS → ACTION_CLICK → ACTION_SET_TEXT
- **終了**: 「キャンセル」「やめ」

### 番号選択モード（pendingMatches）
- **発動**: 要素タップ/長押しで複数件ヒット時に自動発動
- **動作**: 最大5件を番号バッジ表示 → 番号でタップ/長押し
- **終了**: 「キャンセル」「やめ」

### 要素一覧モード（dumpMode）※デバッグ用
- **発動**: 「要素一覧」「要素リスト」/ フローティングボタン長押し
- **対象**: `ElementFinder.findClickableIconsAllWindows()` — text なし + クリック可能
- **動作**: 番号バッジ表示 → 番号で詳細情報（クラス・bounds）をオーバーレイ表示
- **終了**: 「キャンセル」「やめ」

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

### 数字パース（parseNumber）
- アラビア数字優先（1, 2, 3…）
- 漢数字: 一/二/三/四/五
- ひらがな: いち/に/さん/よん/し/ご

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
