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
[音声] → VoiceRecognizer → GestureService.handleVoiceResult()
  1. オーバーレイ表示（番号選択モード中はスキップ）
  2. タイムアウトリセット
  3. 停止コマンド判定 → 停止して return
  4. アイコン番号選択モード中 → handleIconSelection() → return
  4b. 「ボタン一覧」→ showIconOverlay() → return
  5. 番号選択モード中 → handleNumberSelection() → return
  6. CommandParser.parse() → ParseResult
  7. ParseResult.Command → GestureExecutor / performGlobalAction
     ParseResult.ElementTap → ElementFinder → dispatchGesture
```

## ファイル構成

| ファイル | 役割 |
|---------|------|
| `MainActivity.kt` | UI: ON/OFF・状態表示・権限管理・フローティングボタンON/OFF |
| `GestureService.kt` | AccessibilityService: コマンド実行 + 音声認識管理 + フローティングボタン管理 + オーバーレイ + タイムアウト + 番号選択 |
| `GestureExecutor.kt` | ジェスチャー生成（スワイプ/タップ/長押し/ピンチ） + `createTapAt()` |
| `VoiceRecognizer.kt` | SpeechRecognizerラッパー（連続リスニング） |
| `CommandParser.kt` | 音声テキスト → `ParseResult`（`Command` / `ElementTap`）変換 |
| `FloatingButtonManager.kt` | フローティングボタン表示・ドラッグ・タップ（TYPE_ACCESSIBILITY_OVERLAY） |
| `OverlayTextManager.kt` | 認識テキスト・番号選択リストのオーバーレイ表示 |
| `OverlayBadgeManager.kt` | 番号バッジオーバーレイ表示（「ボタン一覧」用） |
| `ElementFinder.kt` | AccessibilityNodeツリー検索 + 誤変換正規化（normalizeMap） |

## 音声コマンド一覧

| コマンド | キーワード | 実装方式 |
|---------|-----------|---------|
| 上/下/左/右スワイプ | 方向 + スワイプ/スクロール/フリック | dispatchGesture |
| タップ | タップ/タッチ/クリック | dispatchGesture（画面中央） |
| 長押し | 長押し/ロングタップ/ロングプレス | dispatchGesture |
| ピンチイン | ピンチイン/縮小 | dispatchGesture |
| ピンチアウト | ピンチアウト/拡大 | dispatchGesture |
| 要素タップ | 「〇〇をタップ/タッチ/クリック/押して/押す」 | ElementFinder → dispatchGesture |
| ホーム | ホーム | GLOBAL_ACTION_HOME |
| 戻る | 戻る/バック | GLOBAL_ACTION_BACK |
| 最近のアプリ | 進む/履歴/最近 | GLOBAL_ACTION_RECENTS |
| 通知(トグル) | 通知 | GLOBAL_ACTION_NOTIFICATIONS ↔ BACK |
| 停止 | 停止/終了/ストップ | stopListening()（CommandParser外で判定） |
| ボタン一覧 | ボタン一覧 | 番号バッジオーバーレイ → 番号でタップ |

## 要素タップの仕組み

- `CommandParser` が「〇〇をタップ」パターンを `ParseResult.ElementTap(query)` として返す
- `GestureService` が `windows`（全ウィンドウ）からノードツリーを取得し `ElementFinder` で検索
- 0件: 「見つかりません」表示
- 1件: 即座にタップ
- 複数件: 番号選択モード（最大5件表示、番号/キャンセルで操作）

## 音声認識の誤変換対策（normalizeMap）

`ElementFinder.kt` の `normalizeMap` で、音声認識の同音異字・表記ゆれを正規化してからマッチングする。
クエリ側とUI要素テキスト側の**双方**に適用される。

### ルール
- **音声認識で頻出する誤変換が見つかったら `normalizeMap` に追加する**
- 形式: `"誤変換" to "正しい表記"` — UI要素側のテキストに合わせる
- 同音異字（例: `"洗濯" to "選択"`）と表記ゆれ（例: `"全て" to "すべて"`）の両方を扱う
- UI要素のテキストがひらがなならひらがなに、漢字なら漢字に統一する

### 現在の登録例
```
"洗濯" to "選択"   // せんたく: 同音異字
"全て" to "すべて"  // 漢字→ひらがな統一
"全部" to "すべて"  // 同義語統一
"貼り付け" to "はりつけ"
"切り取り" to "きりとり"
```

## 自動タイムアウト
- 音声認識開始から1分間無操作で自動停止（バッテリー節約）
- 音声入力があるたびにタイマーリセット

## 権限

| 権限 | 用途 |
|------|------|
| `RECORD_AUDIO` | マイク（ランタイム権限） |
| `BIND_ACCESSIBILITY_SERVICE` | ジェスチャー実行 + オーバーレイ表示 + ウィンドウ情報取得 |

## AccessibilityService設定（accessibility_service_config.xml）
- `canPerformGestures="true"` — ジェスチャー実行
- `canRetrieveWindowContent="true"` — ノードツリー取得
- `flagRetrieveInteractiveWindows` — 全ウィンドウ（ポップアップ含む）のノード取得
