# Haas Voice 自動整形（カスタム改造版）

Typelessのように、話した日本語をそのまま自然な文章へ整えて入力するための Android アプリ「Haas Voice 自動整形」の改造ソース（パッチ）です。

- ベース: [yebisu0529-ship-it/Haas-Voice](https://github.com/yebisu0529-ship-it/Haas-Voice) v0.3.5（Apache License 2.0）
- 改造日: 2026-12-16
- 配布APK: `downloads/haas-voice-custom.apk`（workspace 側。このリポジトリにはバイナリを入れていません）
- ソースパッチ: [`haas-voice-custom.patch`](./haas-voice-custom.patch)

## 変更内容

1. **自動整形ステップ**
   - `DictationSession` の結果確定直前に、非同期の LLM 整形を1か所だけ挟みました。フロート直接入力・音声キーボード・音声メモの3経路すべてに効きます。
   - 整形中は既存の「変換中」表示のまま待ちます。
   - タイムアウトは 2.8秒。通信エラー・タイムアウト・OFF・APIキー未設定・空レスポンスのときは、生の音声認識結果をそのまま使います。
   - 空白を除いて15文字未満の短い発話は整形APIに投げず、そのまま確定します。
   - **単語登録（個人辞書・専門辞書）の置き換えは、LLM整形の「後」に適用**します。
2. **整形プロンプト**
   - 日本語の音声認識結果からフィラー除去・句読点補完・文脈に合う誤変換補正を行い、意味や内容は変えない指示を組み込んでいます。
   - APIキーや個人情報はソースに含めていません。
3. **設定画面**
   - ホーム下部の「入力設定」→「自動整形（AI文章補正）」から開きます。
   - 自動整形の ON/OFF トグル
   - 接続先URL（OpenAI互換チャットAPI、デフォルト `https://api.groq.com/openai/v1/chat/completions`）
   - モデル名（デフォルト `llama-3.1-8b-instant`、変更可能）
   - APIキー入力欄（パスワードマスク表示、端末内のアプリ専用 SharedPreferences にのみ保存）
   - 接続先は `https://` のみ保存できます（アプリの manifest が平文 HTTP を禁止しているため）。
4. **フォーカス切れ対策**
   - 整形中に入力欄のフォーカスが外れた／画面が変わった場合は、結果をクリップボードへ退避し、Toast「クリップボードに保存しました」を出します。
   - フロート直接入力・音声キーボード・音声メモの3経路すべてに対応しています。
5. **別パッケージ化**
   - `applicationId`: `com.studioyebisu.haasandroid.custom`
   - `versionName`: `0.3.5-custom` / `versionCode`: `3501`
   - アプリ名: 「Haas Voice 自動整形」、IME名・ユーザー補助名にも「（自動整形）」を付けています。
   - 公式の Haas Voice とは別アプリとして共存できます（公式アプリを残したままインストール可能）。認識モデルは新しいアプリ側で改めてダウンロードが必要です。
   - ネイティブ認識エンジン `libhaas_android.so` は公式 v0.3.5 APK に同梱のものを無改変のまま利用しています。

## ビルド方法

前提: JDK 17、Gradle 8.11.1、Android SDK Platform 35、Build Tools 35.0.1（Rust/NDK は不要。ネイティブライブラリは公式APKから再利用）。

```sh
git clone --branch v0.3.5 --depth 1 https://github.com/yebisu0529-ship-it/Haas-Voice.git
cd Haas-Voice
git apply /path/to/haas-voice-custom.patch
# 公式 v0.3.5 の Haas-Voice-Android.apk から lib/arm64-v8a/libhaas_android.so を取り出して配置
mkdir -p source/android/app/src/main/jniLibs/arm64-v8a
# （unzip などで Haas-Voice-Android.apk 内の lib/arm64-v8a/libhaas_android.so を上記へ）
cd source
export ANDROID_HOME=/path/to/android-sdk
gradle -p android --no-daemon --max-workers=4 :app:testDebugUnitTest :app:assembleDebug
# 生成物: android/app/build/outputs/apk/debug/app-debug.apk
```

## テスト結果（2026-12-16 実行）

- `:app:testDebugUnitTest` 全 114 テスト成功（失敗 0・エラー 0）
  - `AutoFormatTest` 6件（短文スキップ境界、リクエストJSON・日本語プロンプト、OpenAI互換レスポンス解析、異常レスポンス時のフォールバック、整形後の辞書置換順序など）
  - `DictationSessionTest` 25件（うち新規8件: 長文整形、短文スキップ、タイムアウト時の生テキストフォールバックと遅延応答の無視、空応答フォールバック、例外フォールバック、整形中キャンセル・ロックで破棄、認識エラーは整形しない）
  - 既存テスト 83件もすべて成功
- `apksigner verify`: v2 署名で検証成功（Android Debug キー、CN=Android Debug）
- `zipalign -c -v 4`: 成功
- APK: `downloads/haas-voice-custom.apk` 7,542,780 バイト
  - SHA-256: `b9b9565acae6f33f40ca59789af97214d9cbd062802e4621237352c1d6ff702c`
  - package: `com.studioyebisu.haasandroid.custom` / versionName `0.3.5-custom` / versionCode `3501`
  - minSdk 26 / targetSdk 35 / arm64-v8a

## 使い方メモ

1. `downloads/haas-voice-custom.apk` をスマホに送ってインストール（公式 Haas Voice が入っていても別アプリとして入ります）。
2. アプリを開き、日本語モデル（約167 MiB）をダウンロード。
3. ホーム下部「自動整形（AI文章補正）」を開き、APIキーを入力して保存（デフォルトは Groq の OpenAI 互換 API、モデル `llama-3.1-8b-instant`）。キーが空でも OFF と同じ動きで、従来どおり端末内認識の結果をそのまま使えます。
4. フロートマイク／音声キーボード／音声メモのどれで話しても、15文字以上の発話は整形されてから入ります。失敗時は生テキストのままです。

## 注意

- APIキーは端末内のアプリ専用領域にのみ保存し、整形の通信先（設定したURL）以外には送りません。クラウドLLMに送るのは整形対象の認識テキストです（音声そのものは送信しません）。
- この APK は debug 署名です。将来このアプリを更新するときは、同じ debug キーで署名した APK を使ってください。
- 公式のアップデート確認機能は debug ビルドでは無効です（公式 APK とは署名もパッケージも別のため、公式アップデートの適用対象外）。
