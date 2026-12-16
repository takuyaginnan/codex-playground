package com.example.smsbatchsender

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.smsbatchsender.data.RecipientStore
import com.example.smsbatchsender.data.TemplateRenderer
import com.example.smsbatchsender.data.TemplateStore
import com.example.smsbatchsender.send.SmsSendState
import com.example.smsbatchsender.util.PhoneUtil
import com.example.smsbatchsender.util.SentIntentUri
import com.example.smsbatchsender.util.SmsDivider
import com.example.smsbatchsender.util.SmsErrorFormatter

/**
 * SMSを1件ずつ順番に送る本体（Foreground Service）。
 *
 * v1.3 までは送信ループを SendingActivity の Handler で回していたため、画面を消したり
 * 別のアプリへ移ったりすると送信が止まる恐れがあった。v1.4 からはこの Service が
 * 送信を持ち、画面（SendingActivity）はその進み具合を表示するだけにしている。
 *
 * ・送信開始と同時に startForeground で通知（進み具合）を出し、画面が閉じても動き続ける
 * ・PARTIAL_WAKE_LOCK（タイムアウト付き）で、画面が消えても 1.5 秒間隔が止まらないようにする
 * ・進み具合は SmsSendState（アプリ内で1つだけの状態）に書き、画面を開き直すと続きが見られる
 * ・既存の送信ロジック（SentIntentUri のスキーム、SmsDivider のフォールバック、
 *   既定のSMS用SIMへの接続、30秒タイムアウト、1.5秒間隔）はそのまま維持している
 */
class SmsSendService : Service() {

    companion object {
        const val ACTION_START = "com.example.smsbatchsender.action.START_SEND"
        const val ACTION_STOP = "com.example.smsbatchsender.action.STOP_SEND"
        const val EXTRA_IDS = "extra_ids"

        private const val ACTION_SMS_SENT = "com.example.smsbatchsender.action.SMS_SENT"
        private const val CHANNEL_ID = "sms_send_progress"
        private const val NOTIFICATION_ID = 1001
        private const val DONE_NOTIFICATION_ID = 1002
        private const val INTERVAL_MS = 1500L
        private const val RESULT_TIMEOUT_MS = 30000L
        private const val REQUEST_CODE_STEP = 100
        private const val START_DELAY_MS = 400L
        private const val WAKE_LOCK_MARGIN_MS = 60_000L
        private const val WAKE_LOCK_TAG = "SmsBatchSender:send"

        /** 送信を始める Intent を作る。 */
        fun startIntent(context: Context, ids: ArrayList<String>): Intent =
            Intent(context, SmsSendService::class.java)
                .setAction(ACTION_START)
                .putStringArrayListExtra(EXTRA_IDS, ids)

        /** 途中で止める Intent を作る。 */
        fun stopIntent(context: Context): Intent =
            Intent(context, SmsSendService::class.java).setAction(ACTION_STOP)
    }

    private data class Job(
        val name: String,
        val phone: String,
        val body: String
    )

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var smsManager: SmsManager

    /** 送信に使うSIM。決まっていない（「毎回確認」など）と INVALID_SUBSCRIPTION_ID になる。 */
    private var smsSubscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID

    private val jobs = mutableListOf<Job>()

    private var index = 0
    private var running = false
    private var stopped = false
    private var receiverRegistered = false

    private var currentJobIndex = -1
    private var currentParts = 0
    private var currentDone = 0
    private var currentFailed = false
    private var currentError = ""
    private var lastSendAt = 0L

    private var wakeLock: PowerManager.WakeLock? = null

    private val sentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null || intent.action != ACTION_SMS_SENT) return
            val code = intent.data?.lastPathSegment?.toIntOrNull() ?: return
            val jobIndex = code / REQUEST_CODE_STEP
            if (currentJobIndex < 0 || jobIndex != currentJobIndex) return

            val rc = resultCode
            if (rc != android.app.Activity.RESULT_OK) {
                currentFailed = true
                currentError = describeResult(rc)
            }
            currentDone++
            if (currentDone >= currentParts) {
                if (currentFailed) {
                    completeCurrent(SmsSendState.ItemState.FAILED, currentError)
                } else {
                    completeCurrent(SmsSendState.ItemState.OK, "")
                }
            }
        }
    }

    private val resultTimeout = Runnable {
        if (currentJobIndex >= 0) {
            completeCurrent(
                SmsSendState.ItemState.TIMEOUT,
                getString(R.string.state_timeout)
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // すでに送信中なら何もしない（二重に送らない）
                if (!running) startSending(intent)
            }
            ACTION_STOP -> {
                if (running) {
                    stopSending()
                } else {
                    stopForegroundCompat()
                    stopSelf()
                }
            }
            else -> {
                // システムに再起動された場合（Intent が null）。二重送信を避けるため再開しない。
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startSending(intent: Intent) {
        createNotificationChannel()
        startForegroundCompat(buildProgressNotification())

        smsSubscriptionId = defaultSmsSubscriptionId()
        smsManager = obtainSmsManager(smsSubscriptionId)

        if (!loadJobs(intent)) {
            // 送る宛先が無い（消された等）。通知を消して静かに終わる。
            SmsSendState.reset()
            stopForegroundCompat()
            stopSelf()
            return
        }

        SmsSendState.begin(
            jobs.map { SmsSendState.Job(it.name, it.phone, it.body) },
            simConfigured = smsSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
        updateProgressNotification()
        acquireWakeLock()

        registerSentReceiver()
        index = 0
        stopped = false
        running = true
        handler.postDelayed({ sendNext() }, START_DELAY_MS)
    }

    /** 既定のSMS用SIMのID。取得できなければ INVALID_SUBSCRIPTION_ID（権限は不要）。 */
    @Suppress("DEPRECATION")
    private fun defaultSmsSubscriptionId(): Int = try {
        SubscriptionManager.getDefaultSmsSubscriptionId()
    } catch (e: Exception) {
        SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    /**
     * デュアルSIM端末でも送信できる SmsManager を作る。
     * （v1.1 までの不具合対応をそのまま引き継いでいる）
     */
    @Suppress("DEPRECATION")
    private fun obtainSmsManager(subId: Int): SmsManager {
        val hasDefaultSub = subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
            if (hasDefaultSub) {
                try {
                    base.createForSubscriptionId(subId)
                } catch (e: Exception) {
                    base
                }
            } else {
                base
            }
        } else {
            if (hasDefaultSub) {
                try {
                    SmsManager.getSmsManagerForSubscriptionId(subId)
                } catch (e: Exception) {
                    SmsManager.getDefault()
                }
            } else {
                SmsManager.getDefault()
            }
        }
    }

    private fun loadJobs(intent: Intent): Boolean {
        val ids = intent.getStringArrayListExtra(EXTRA_IDS).orEmpty()
        val store = RecipientStore(this)
        val template = TemplateStore(this).load()
        val byId = store.load().associateBy { it.id }

        jobs.clear()
        for (id in ids) {
            val recipient = byId[id] ?: continue
            val phone = PhoneUtil.normalize(recipient.phone)
            if (phone.isBlank()) continue
            jobs.add(Job(recipient.name, phone, TemplateRenderer.render(template, recipient)))
        }
        return jobs.isNotEmpty()
    }

    private fun registerSentReceiver() {
        if (receiverRegistered) return
        // Intent 側（sendNext）でデータURI（smsbatch://sent/…）を付けているので、
        // Filter 側にも同じスキームを必ず入れる。無いと1件もマッチしない。
        val filter = IntentFilter(ACTION_SMS_SENT).apply {
            addDataScheme(SentIntentUri.SCHEME)
        }
        ContextCompat.registerReceiver(
            this,
            sentReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    private fun unregisterSentReceiver() {
        if (!receiverRegistered) return
        try {
            unregisterReceiver(sentReceiver)
        } catch (e: Exception) {
            // 未登録でも無視してよい
        }
        receiverRegistered = false
    }

    private fun sendNext() {
        if (!running || stopped) return
        if (index >= jobs.size) {
            finishAll()
            return
        }

        val position = index
        val job = jobs[position]
        SmsSendState.markSending(position)
        updateProgressNotification()

        // 画面が消えていても止まらないよう、必要なら起こしておく時間を延ばす
        if (wakeLock?.isHeld != true) acquireWakeLock()

        // 「本文が空です」は本文が本当に空のときだけ。
        if (job.body.isBlank()) {
            failAt(position, getString(R.string.preview_warn_empty))
            return
        }

        val parts: List<String> = divideBody(job.body)
        if (parts.isEmpty()) {
            failAt(position, getString(R.string.sms_divide_empty))
            return
        }

        currentJobIndex = position
        currentParts = parts.size
        currentDone = 0
        currentFailed = false
        currentError = ""

        val sentIntents = ArrayList<PendingIntent>(parts.size)
        for (partIndex in parts.indices) {
            val requestCode = position * REQUEST_CODE_STEP + partIndex
            val intent = Intent(ACTION_SMS_SENT)
                .setPackage(packageName)
                .setData(Uri.parse(SentIntentUri.of(requestCode)))
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags = flags or PendingIntent.FLAG_MUTABLE
            }
            sentIntents.add(PendingIntent.getBroadcast(this, requestCode, intent, flags))
        }

        try {
            if (parts.size == 1) {
                smsManager.sendTextMessage(job.phone, null, parts[0], sentIntents[0], null)
            } else {
                smsManager.sendMultipartTextMessage(
                    job.phone,
                    null,
                    ArrayList(parts),
                    sentIntents,
                    null
                )
            }
            lastSendAt = SystemClock.elapsedRealtime()
            handler.postDelayed(resultTimeout, RESULT_TIMEOUT_MS)
        } catch (e: Exception) {
            currentJobIndex = -1
            handler.removeCallbacks(resultTimeout)
            failAt(
                position,
                getString(R.string.sms_send_error, SmsErrorFormatter.fromException(e))
            )
        }
    }

    /**
     * 本文を送れる形に分割する。
     * 端末の divideMessage が使えない端末では SmsDivider の分割で送信を続ける。
     */
    private fun divideBody(body: String): List<String> {
        val fromSystem: List<String>? = try {
            smsManager.divideMessage(body)
        } catch (e: Exception) {
            null
        }
        if (!fromSystem.isNullOrEmpty()) return fromSystem
        return SmsDivider.divide(body)
    }

    private fun failAt(position: Int, detail: String) {
        SmsSendState.markResult(position, SmsSendState.ItemState.FAILED, detail)
        updateProgressNotification()
        advance()
    }

    private fun completeCurrent(state: SmsSendState.ItemState, detail: String) {
        if (currentJobIndex < 0) return
        handler.removeCallbacks(resultTimeout)

        val finishedIndex = currentJobIndex
        currentJobIndex = -1

        SmsSendState.markResult(finishedIndex, state, detail)
        updateProgressNotification()
        advance()
    }

    private fun advance() {
        val elapsed = SystemClock.elapsedRealtime() - lastSendAt
        val wait = (INTERVAL_MS - elapsed).coerceAtLeast(0L)
        handler.postDelayed({
            if (!running || stopped) return@postDelayed
            index++
            sendNext()
        }, wait)
    }

    /** 全件おわり。通知を完了の内容に切り替えて Service を終える。 */
    private fun finishAll() {
        running = false
        handler.removeCallbacksAndMessages(null)
        unregisterSentReceiver()
        releaseWakeLock()
        SmsSendState.finish(SmsSendState.RunState.FINISHED)
        stopForegroundCompat()
        notifyCompletion(SmsSendState.RunState.FINISHED)
        stopSelf()
    }

    /** 途中で止めた（画面の「中止する」または通知の「中止」から）。 */
    private fun stopSending() {
        stopped = true
        running = false
        handler.removeCallbacksAndMessages(null)
        currentJobIndex = -1
        unregisterSentReceiver()
        releaseWakeLock()
        SmsSendState.finish(SmsSendState.RunState.STOPPED)
        stopForegroundCompat()
        notifyCompletion(SmsSendState.RunState.STOPPED)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        unregisterSentReceiver()
        releaseWakeLock()
        // 送信中に Service が落ちた場合は、画面が「送信中」のまま残らないようにする
        if (SmsSendState.isRunning) SmsSendState.finish(SmsSendState.RunState.STOPPED)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- 通知

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildProgressNotification(): Notification {
        val total = SmsSendState.total
        val current = SmsSendState.currentNumber
        val title = if (total == 0) {
            getString(R.string.notif_preparing_title)
        } else {
            getString(R.string.notif_sending_title, current.coerceAtMost(total), total)
        }
        val text = if (total == 0) {
            getString(R.string.notif_preparing_text)
        } else {
            getString(
                R.string.notif_sending_text,
                current.coerceAtMost(total),
                total,
                SmsSendState.successCount,
                SmsSendState.failedCount
            )
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openSendingScreenIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, getString(R.string.notif_stop_action), stopServiceIntent())
        if (total == 0) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(total, current.coerceIn(0, total), false)
        }
        return builder.build()
    }

    private fun updateProgressNotification() {
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildProgressNotification())
    }

    private fun notifyCompletion(state: SmsSendState.RunState) {
        val title = if (state == SmsSendState.RunState.STOPPED) {
            getString(R.string.notif_stopped_title)
        } else {
            getString(R.string.notif_done_title)
        }
        val text = getString(
            R.string.notif_result_text,
            SmsSendState.successCount,
            SmsSendState.failedCount
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openSendingScreenIntent())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        NotificationManagerCompat.from(this).notify(DONE_NOTIFICATION_ID, notification)
    }

    private fun openSendingScreenIntent(): PendingIntent {
        val intent = Intent(this, SendingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopServiceIntent(): PendingIntent {
        val intent = Intent(this, SmsSendService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(
            this,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    // ------------------------------------------------------------ スリープ対策

    /**
     * 画面が消えても処理が止まらないようにするための PARTIAL_WAKE_LOCK。
     * 残りの件数から最大時間を見積もってタイムアウトを付け、終了・中止・破棄で必ず解放する。
     */
    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val remaining = (jobs.size - index).coerceAtLeast(1)
        val timeout = remaining * (RESULT_TIMEOUT_MS + INTERVAL_MS) + WAKE_LOCK_MARGIN_MS
        val lock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
        }
        try {
            lock.acquire(timeout)
        } catch (e: Exception) {
            return
        }
        wakeLock = lock
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        wakeLock = null
        try {
            if (lock.isHeld) lock.release()
        } catch (e: Exception) {
            // 解放済みでも無視してよい
        }
    }

    private fun describeResult(rc: Int): String = when (rc) {
        SmsManager.RESULT_ERROR_RADIO_OFF -> "機内モードまたは電波がオフです"
        SmsManager.RESULT_ERROR_NO_SERVICE -> "圏外のため送信できませんでした"
        SmsManager.RESULT_ERROR_NULL_PDU -> "送信データに問題がありました"
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "送信できませんでした（通信事業者の設定をご確認ください）"
        else -> "送信できませんでした（コード $rc）"
    }
}
