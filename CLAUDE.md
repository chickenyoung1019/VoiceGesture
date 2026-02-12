# VoiceGesture 開発ガイド

## 概要
音声コマンドでジェスチャー（スワイプ・タップ・ピンチ等）とシステム操作を実行するAndroidアプリ。
Google Voice Accessでは不可能なスワイプ・ピンチイン/アウト・長押しを音声で代替する。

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
[音声] → VoiceRecognizer → CommandParser → GestureCommand
    → ジェスチャー系: GestureExecutor → GestureService.dispatchGesture()
    → グローバルアクション系: GestureService.performGlobalAction()
```

## ファイル構成

| ファイル | 役割 |
|---------|------|
| `MainActivity.kt` | UI: ON/OFF・状態表示・権限管理・フローティングボタンON/OFF |
| `GestureService.kt` | AccessibilityService: コマンド実行 + 音声認識管理 + フローティングボタン管理 |
| `GestureExecutor.kt` | ジェスチャー生成（スワイプ/タップ/長押し/ピンチ） |
| `VoiceRecognizer.kt` | SpeechRecognizerラッパー（連続リスニング） |
| `CommandParser.kt` | 音声テキスト → GestureCommand変換 |
| `FloatingButtonManager.kt` | フローティングボタン表示・ドラッグ・タップ（TYPE_ACCESSIBILITY_OVERLAY） |

## 音声コマンド一覧

| コマンド | キーワード | 実装方式 |
|---------|-----------|---------|
| 上/下/左/右スワイプ | 方向 + スワイプ/スクロール/フリック | dispatchGesture |
| タップ | タップ/タッチ/クリック | dispatchGesture |
| 長押し | 長押し/ロングタップ/ロングプレス | dispatchGesture |
| ピンチイン | ピンチイン/縮小 | dispatchGesture |
| ピンチアウト | ピンチアウト/拡大 | dispatchGesture |
| ホーム | ホーム | GLOBAL_ACTION_HOME |
| 戻る | 戻る/バック | GLOBAL_ACTION_BACK |
| 最近のアプリ | 進む/履歴/最近 | GLOBAL_ACTION_RECENTS |
| 通知(トグル) | 通知 | GLOBAL_ACTION_NOTIFICATIONS ↔ BACK |

## 権限

| 権限 | 用途 |
|------|------|
| `RECORD_AUDIO` | マイク（ランタイム権限） |
| `BIND_ACCESSIBILITY_SERVICE` | ジェスチャー実行 + オーバーレイ表示 |
