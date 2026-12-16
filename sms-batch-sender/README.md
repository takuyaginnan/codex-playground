# SMSまとめて送信（SmsBatchSender）

宛先リストを作り、**1件ずつ順番に・相手ごとの文面で**SMSを送るためのシンプルなAndroidアプリです。
文字とボタンを大きめにして、スマホに慣れていない方でも使えることを狙っています。

- 言語: Kotlin
- minSdk 26（Android 8.0）/ targetSdk 34（Android 14）
- UI: Material 3（大きな文字・大きなボタン・わかりやすい日本語）

## できること

1. **宛先リスト**（端末内にのみ保存）
   - 名前 / 電話番号 / 金額（任意）/ メモ（任意）/ 送信チェック（ON・OFF）
   - 1件ずつ追加・編集・削除
   - **📱 連絡先から読み込む**: 追加・編集画面のボタンを押すとAndroid標準の連絡先ピッカーが開き、
     選んだ連絡先の名前と電話番号を自動入力（ハイフン・全角数字・+81形式なども整形。`READ_CONTACTS` 権限は不要）
   - **まとめて登録（テキスト貼付）**: `名前,電話番号,金額,メモ` を1行1件で貼り付けて一括追加
     （カンマ・タブ区切り、金額の桁区切りカンマにも対応。金額とメモは省略可）
2. **本文テンプレート**（端末内にのみ保存）
   - `{名前}` `{金額}` `{メモ}` の差し込みタグが使えます（全角の `｛名前｝` も可）
   - 差し込みの結果が空になった行（例: メモ欄だけの行）は自動で送信文から除かれます
3. **送信前プレビュー**
   - 送信対象の宛先名・電話番号・差し込み後の本文を一覧で確認
   - 電話番号の形式、金額・本文の未入力、長文（分割送信）を注意表示
4. **安全な連続送信**
   - デュアルSIM端末では、既定のSMS用SIM（`SubscriptionManager.getDefaultSmsSubscriptionId()`）に紐づけた `SmsManager` で送信
     （`createForSubscriptionId` / `getSmsManagerForSubscriptionId`。追加の権限は不要）
   - `SmsManager.divideMessage` で分割し、1通に収まる本文は `sendTextMessage`、70文字を超える日本語SMSは
     `sendMultipartTextMessage` で送信
   - `divideMessage` が端末側の事情で使えない場合（後述の `SecurityException: getGroupIdLevel1` など）は、
     アプリ内の分割処理 `SmsDivider`（GSM 7ビット 160/153文字、それ以外 70/67文字、拡張文字は2文字分、
     絵文字のサロゲートペアは切らない）で分割して送信を続ける
   - 分割に失敗した場合も「本文が空です」と紛らわさず、原因（例外の種類と内容）をそのまま画面に出す
   - **1件送信するごとに約1.5秒あけて**次の宛先へ（送信の詰まり・スパム判定対策）
   - `Sent` の `PendingIntent` を `BroadcastReceiver`（`RECEIVER_NOT_EXPORTED`）で受け取り、**1件ずつの成功・失敗を画面にリアルタイム表示**
     - どの宛先・何番目の分割かは `PendingIntent` のデータURI（`smsbatch://sent/<requestCode>`）で渡し、
       `IntentFilter` 側にも同じスキーム（`addDataScheme("smsbatch")`）を設定しています。
       IntentFilter は Intent にデータURIがある場合、Filter 側にスキームが無いと1件もマッチしないため、
       両方を `util/SentIntentUri.kt` の同じ定数から作っています（1.2まで、ここが食い違って
       「結果が届きませんでした」になっていました）。
   - 結果が30秒届かない場合は「結果が届きませんでした」として次へ進み、止まらないようにしています
   - 戻るボタン・画面の「中止する」ボタンでは「中止しますか？」の確認をはさむ（停止の指示は Service へ送る）
5. **画面を消しても送りきる（v1.4〜 / Foreground Service）**
   - 送信の実処理は `SmsSendService`（Foreground Service / `foregroundServiceType="dataSync"`）が持つため、
     電源ボタンで画面を消したり、別のアプリに切り替えたりしても最後まで送信を続けます
   - 送信中は通知バーに「SMSを送信中（1/5件）」と進み具合を表示（通知から「中止」も可能）
   - `PARTIAL_WAKE_LOCK`（残り件数から見積もったタイムアウト付き・終了/中止/破棄で必ず解放）で、
     画面が消えても1.5秒間隔が止まらないようにしています
   - 進み具合は `send/SmsSendState`（アプリ内で1つだけの状態）に保持。画面を閉じても送信は続き、
     アプリを開き直すとメイン画面の「送信中です（1/5件）▶ 画面を開く」から現在の進み具合・結果を見られます

## 権限

- `android.permission.SEND_SMS` と `android.permission.READ_PHONE_STATE`。初回起動時に
  `RequestMultiplePermissions` でまとめて要求します。
  - `READ_PHONE_STATE` が必要な理由: `SmsMessage.fragmentText()`（`SmsManager.divideMessage` の内部）が
    メーカー独自実装で `TelephonyManager.getGroupIdLevel1()` を呼ぶ端末があり、権限が無いと
    `SecurityException: getGroupIdLevel1` で本文の分割に失敗します。
  - この権限を許可しなくても、`SmsDivider` の分割で送信できます（許可されなかった場合はその旨を画面に出します）。
- Android 13（API 33）以上では、同じタイミングで `POST_NOTIFICATIONS`（通知）も要求します。
  これは送信中の進み具合を通知バーに出すためだけのもので、**拒否されてもSMSの送信はそのまま行えます**
  （通知が出ないだけです）。
- 送信を裏で続けるために `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` / `WAKE_LOCK` を使用します。
- 連絡先の読み込みはAndroid標準の連絡先ピッカー（`ACTION_PICK`）経由のため、`READ_CONTACTS` 権限は追加していません（選んだ1件の名前と電話番号だけを読み取ります）。

## 構成（主なファイル）

- `SmsSendService.kt` … 送信本体（Foreground Service）。送信ループ・通知・WakeLock・停止処理
- `send/SmsSendState.kt` … 送信の進み具合を画面と Service で共有する状態（Activity が閉じても残る）
- `SendingActivity.kt` … 進み具合の表示、中止の確認、画面を閉じても続くことの案内
- `PreviewActivity.kt` / `MainActivity.kt` … 送信前確認／宛先一覧（送信中は上部に「画面を開く」バナー）

## ビルド

```bash
cd sms-batch-sender
./gradlew assembleDebug
# 出力: app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions（`.github/workflows/build-apk.yml`）でも同じコマンドでビルドし、
`app-debug.apk` をアーティファクトとして保存します（JDK 17 + Android SDK 34）。

## プライバシー

- 宛先・テンプレートは端末内の `SharedPreferences` にのみ保存します。
- 通信・アップロード・解析SDKはありません。
- アプリ内に個人情報や実在の取引先データは含めていません（初期テンプレートは汎用的な文面です）。

## 注意

- SMSの送信には通信事業者との契約（SMS送信可能なプラン）が必要です。
- 短時間に大量送信するとキャリア側で制限されることがあります。本アプリは既定で1件あたり約1.5秒の間隔を空けます。
- **デュアルSIM端末で「SMSの優先SIM」が「毎回確認」になっていると、アプリから送信できません。**
  「設定」＞「ネットワークとインターネット」＞「SIM」＞「SMSの優先SIM」で、SMSを送るSIMを選んでください
  （この状態のときは送信画面の上部に案内が出ます）。
