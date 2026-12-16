package com.example.smsbatchsender.util

/**
 * 送信結果（Sent）を受け取る BroadcastReceiver 用のデータURI。
 *
 * SmsManager に渡す PendingIntent の Intent には、どの宛先・何番目の分割かの
 * 情報をデータURI（例: smsbatch://sent/203 → 宛先2件目の3番目の分割）で持たせている。
 *
 * Android の IntentFilter は、Intent にデータURIがある場合、Filter 側にも
 * 同じスキーム（addDataScheme）が設定されていないと絶対にマッチしない。
 * そのため Intent 側と Filter 側でスキームを必ず同じ定数から取る（片方だけ直して
 * 食い違うと、送信結果が一度も届かずタイムアウトする）。
 */
object SentIntentUri {

    /** Intent と IntentFilter の両方で使うデータスキーム。 */
    const val SCHEME = "smsbatch"

    /** データURIの前置き。末尾の数字が requestCode。 */
    const val BASE = "$SCHEME://sent/"

    /** requestCode に対応するデータURI文字列を作る。 */
    fun of(requestCode: Int): String = BASE + requestCode
}
