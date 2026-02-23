# Gemma 3 1B オンデバイス推論 セットアップガイド

## 概要

音声認識結果をGemma 3 1Bで解釈し、オーバーレイに表示する実装。
CommandParserで認識できなかった入力（`null`）をGemmaにフォールバックする。

## モデルについて

### ❌ Kaggle版は使わない

KaggleのGemma 3モデルは**MediaPipe専用の古い`.task`形式**で配布されており、
MediaPipe `tasks-genai:0.10.14` 以前との互換性問題でネイティブクラッシュが発生する。

### ✅ HuggingFace（litert-community）を使う

`litert-community/Gemma3-1B-IT` リポジトリの `gemma3-1b-it-int4.task` を使用する。

| 項目 | 値 |
|------|-----|
| リポジトリ | https://huggingface.co/litert-community/Gemma3-1B-IT |
| ファイル | `gemma3-1b-it-int4.task` |
| サイズ | 529MB |
| 量子化 | dynamic int4 QAT |
| バックエンド | CPU / GPU |

## セットアップ手順

### 1. Kaggle API設定（Python / pip が必要）

```powershell
pip install kaggle huggingface_hub
```

> ※ モデルはHuggingFaceからDLするのでkaggleは不要だが、念のため記載。

### 2. モデルのダウンロード

```powershell
python -c "from huggingface_hub import hf_hub_download; hf_hub_download('litert-community/Gemma3-1B-IT', filename='gemma3-1b-it-int4.task', local_dir=r'C:\Users\<ユーザー名>\Downloads\gemma')"
```

### 3. デバイスに転送

```powershell
# adbフルパスで実行（PATHが通っていない場合）
& "C:\Users\<ユーザー名>\AppData\Local\Android\Sdk\platform-tools\adb.exe" push C:\Users\<ユーザー名>\Downloads\gemma\gemma3-1b-it-int4.task /sdcard/Download/gemma3.task
```

### 4. デバイス内でアプリがアクセスできる場所にコピー

`/sdcard/` はAndroid 10以降アプリから読み取り不可のため、`/data/local/tmp/` に移動する。

```powershell
& "C:\Users\<ユーザー名>\AppData\Local\Android\Sdk\platform-tools\adb.exe" shell "cp /sdcard/Download/gemma3.task /data/local/tmp/gemma3.task"
& "C:\Users\<ユーザー名>\AppData\Local\Android\Sdk\platform-tools\adb.exe" shell "chmod 644 /data/local/tmp/gemma3.task"
```

> **重要**: `chmod 644` を忘れると「unable to open file」エラーになる。
> デフォルトのパーミッションは `-rw-rw----`（shell:shell所有）でアプリから読めない。

## コード構成

### build.gradle.kts

```kotlin
implementation("com.google.mediapipe:tasks-genai:0.10.27")
```

> **重要**: `0.10.14` 以前はGemma 3でネイティブクラッシュ（SIGABRT）が発生する。
> `0.10.27` 以上を使うこと。

### GemmaHelper.kt

音声入力テキストを受け取りGemmaで推論するラッパークラス。

- モデルパス: `/data/local/tmp/gemma3.task`
- 推論はバックグラウンドスレッド（`Dispatchers.IO`）で実行
- 結果はメインスレッドでコールバック
- エラーは `Throwable` でキャッチ（`Exception` では不十分、ネイティブエラーが素通りする）

### GestureService.kt での使い方

- `onServiceConnected()` でモデルをロード開始（バックグラウンドで非同期）
- `handleVoiceResult()` の `null ->` ブランチ（CommandParserに非該当）でGemmaを呼び出す
- `onDestroy()` で `gemmaHelper?.close()` を呼んでリソース解放

## ハマりポイントまとめ

| 問題 | 原因 | 解決策 |
|------|------|--------|
| 「Gemma未初期化」 | init()が完了前にgenerate()が呼ばれた、またはinit()が失敗 | オーバーレイにエラー表示して確認 |
| `unable to open file` | ファイルが存在しないかパーミッション不足 | `chmod 644` を実行 |
| ネイティブクラッシュ（SIGABRT） | tasks-genaiのバージョンが古い（0.10.14以前） | `0.10.27` 以上に更新 |
| `catch (e: Exception)` でエラーが捕まらない | ネイティブ起因のエラーはThrowableのサブクラス | `catch (e: Throwable)` に変更 |
| `/sdcard/` が読めない | Android 10以降の外部ストレージ制限 | `/data/local/tmp/` を使う |

## プロンプト設計

Gemma 3 IT（Instruction Tuned）モデルはGemmaの会話フォーマットを使用する。

```
<start_of_turn>user
[システムプロンプト]

音声入力: 「[テキスト]」<end_of_turn>
<start_of_turn>model
```

## 今後の拡張方針

現状はCommandParserに非該当の入力をGemmaに渡して返答をオーバーレイ表示するだけ。
将来的には：

1. Gemmaの返答をJSON形式にしてコマンドとして実行
2. 複数コマンドの連鎖実行（「〇〇してから△△して」）
3. CommandParser自体をGemmaに置き換えて自然言語で全操作
