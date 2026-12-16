package com.example.smsbatchsender

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.smsbatchsender.data.RecipientStore
import com.example.smsbatchsender.data.TemplateRenderer
import com.example.smsbatchsender.data.TemplateStore
import com.example.smsbatchsender.databinding.ActivitySendingBinding
import com.example.smsbatchsender.util.PhoneUtil
import com.example.smsbatchsender.util.SentIntentUri
import com.example.smsbatchsender.util.SmsDivider
import com.example.smsbatchsender.util.SmsErrorFormatter

/**
 * 実際に1件ずつ順番にSMSを送る画面。
 *
 * ・デュアルSIM端末でも送れるよう、既定のSMS用SIMに紐づけた SmsManager を使う
 * ・本文は divideMessage で分割し、1通なら sendTextMessage、複数なら sendMultipartTextMessage で送る
 * ・1件送るごとに 1.5 秒あけて次の宛先へ進む（送信の詰まり・スパム判定対策）
 * ・送信結果は Sent の PendingIntent を BroadcastReceiver で受け取り、1件ずつ画面に反映する
 */
class SendingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_IDS = "extra_ids"

        private const val ACTION_SMS_SENT = "com.example.smsbatchsender.action.SMS_SENT"
        private const val INTERVAL_MS = 1500L
        private const val RESULT_TIMEOUT_MS = 30000L
        private const val REQUEST_CODE_STEP = 100
    }

    private data class Job(
        val name: String,
        val phone: String,
        val body: String
    )

    private lateinit var binding: ActivitySendingBinding
    private lateinit var adapter: SendStatusAdapter
    private lateinit var smsManager: SmsManager

    /** 送信に使うSIM。決まっていない（「毎回確認」など）と INVALID_SUBSCRIPTION_ID になる。 */
    private var smsSubscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID

    private val handler = Handler(Looper.getMainLooper())
    private val jobs = mutableListOf<Job>()
    private val statuses = mutableListOf<SendStatusAdapter.StatusItem>()

    private var index = 0
    private var running = false
    private var stopped = false
    private var successCount = 0
    private var failedCount = 0
    private var receiverRegistered = false

    private var currentJobIndex = -1
    private var currentParts = 0
    private var currentDone = 0
    private var currentFailed = false
    private var currentError = ""
    private var lastSendAt = 0L

    private val sentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null || intent.action != ACTION_SMS_SENT) return
            val code = intent.data?.lastPathSegment?.toIntOrNull() ?: return
            val jobIndex = code / REQUEST_CODE_STEP
            if (currentJobIndex < 0 || jobIndex != currentJobIndex) return

            val rc = resultCode
            if (rc != Activity.RESULT_OK) {
                currentFailed = true
                currentError = describeResult(rc)
            }
            currentDone++
            if (currentDone >= currentParts) {
                if (currentFailed) {
                    completeCurrent(SendStatusAdapter.State.FAILED, currentError)
                } else {
                    completeCurrent(SendStatusAdapter.State.OK, "")
                }
            }
        }
    }

    private val resultTimeout = Runnable {
        if (currentJobIndex >= 0) {
            completeCurrent(
                SendStatusAdapter.State.TIMEOUT,
                getString(R.string.state_timeout)
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySendingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, R.string.permission_needed_short, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        // 電話（SIM情報）の権限が無いと divideMessage が SecurityException で落ちる端末がある。
        // その場合はアプリ側の分割で送るので、ここでは止めずに一言だけ出す。
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, R.string.permission_phone_denied_short, Toast.LENGTH_LONG).show()
        }

        smsSubscriptionId = defaultSmsSubscriptionId()
        smsManager = obtainSmsManager(smsSubscriptionId)
        // SMSに使うSIMが決まっていない端末では、送信しても失敗するので先に案内を出す
        binding.simHintText.visibility =
            if (smsSubscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                View.VISIBLE
            } else {
                View.GONE
            }

        adapter = SendStatusAdapter()
        binding.statusList.layoutManager = LinearLayoutManager(this)
        binding.statusList.adapter = adapter

        if (!loadJobs()) {
            finish()
            return
        }

        adapter.submitAll(statuses)
        binding.progressText.text = getString(R.string.sending_progress, 1, jobs.size)
        binding.closeButton.isEnabled = false
        binding.closeButton.setOnClickListener { finish() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                confirmStop()
            }
        })

        registerSentReceiver()
        running = true
        handler.postDelayed({ sendNext() }, 400L)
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
     *
     * getSystemService(SmsManager::class.java) だけでは既定の送信SIMが紐づかない端末があり、
     * その場合 divideMessage や送信が失敗する。既定のSMS用SIMが分かるときは、
     * そのSIMに紐づけた SmsManager を使う（createForSubscriptionId / getSmsManagerForSubscriptionId は権限不要）。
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
                    // SIMに紐づけできない端末では、端末の既定のSmsManagerで送る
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

    private fun loadJobs(): Boolean {
        val ids = intent.getStringArrayListExtra(EXTRA_IDS).orEmpty()
        val store = RecipientStore(this)
        val template = TemplateStore(this).load()
        val byId = store.load().associateBy { it.id }

        jobs.clear()
        statuses.clear()
        for (id in ids) {
            val recipient = byId[id] ?: continue
            val phone = PhoneUtil.normalize(recipient.phone)
            if (phone.isBlank()) continue
            jobs.add(Job(recipient.name, phone, TemplateRenderer.render(template, recipient)))
            statuses.add(
                SendStatusAdapter.StatusItem(
                    name = recipient.name,
                    phone = PhoneUtil.format(phone),
                    state = SendStatusAdapter.State.WAITING,
                    detail = ""
                )
            )
        }
        return jobs.isNotEmpty()
    }

    private fun registerSentReceiver() {
        if (receiverRegistered) return
        // Intent 側（sendNext）でデータURI（smsbatch://sent/…）を付けているので、
        // Filter 側にも同じスキームを必ず入れる。無いと IntentFilter は1件もマッチせず、
        // 送信は成功しているのに「結果が届きませんでした」のタイムアウトになっていた。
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
        if (stopped) return
        if (index >= jobs.size) {
            finishAll()
            return
        }

        val job = jobs[index]
        adapter.updateAt(index, SendStatusAdapter.State.SENDING, "")
        binding.progressText.text = getString(R.string.sending_progress, index + 1, jobs.size)
        binding.statusList.scrollToPosition(index)

        // 「本文が空です」は本文が本当に空のときだけ。分割の失敗を空と取り違えないようにする。
        if (job.body.isBlank()) {
            failAt(index, getString(R.string.preview_warn_empty))
            return
        }

        val parts: List<String> = divideBody(job.body)
        if (parts.isEmpty()) {
            failAt(index, getString(R.string.sms_divide_empty))
            return
        }

        currentJobIndex = index
        currentParts = parts.size
        currentDone = 0
        currentFailed = false
        currentError = ""

        val sentIntents = ArrayList<PendingIntent>(parts.size)
        for (partIndex in parts.indices) {
            val requestCode = index * REQUEST_CODE_STEP + partIndex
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
                // 1通に収まる場合は sendTextMessage の方が安定する端末がある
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
                index,
                getString(R.string.sms_send_error, SmsErrorFormatter.fromException(e))
            )
        }
    }

    /**
     * 本文を送れる形に分割する。
     *
     * まず端末の divideMessage を試し、SecurityException（getGroupIdLevel1 など）や
     * 空の結果で使えなかったときは、SmsDivider の分割で送信を続ける（エラーで止めない）。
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

    /** 1件を「送信失敗」にして理由を出し、次の宛先へ進む。 */
    private fun failAt(position: Int, detail: String) {
        failedCount++
        adapter.updateAt(position, SendStatusAdapter.State.FAILED, detail)
        advance()
    }

    /** 1件分の結果を画面に出し、1.5秒あけて次の宛先へ進む。 */
    private fun completeCurrent(state: SendStatusAdapter.State, detail: String) {
        if (currentJobIndex < 0) return
        handler.removeCallbacks(resultTimeout)

        val finishedIndex = currentJobIndex
        currentJobIndex = -1

        if (state == SendStatusAdapter.State.OK) {
            successCount++
        } else {
            failedCount++
        }
        adapter.updateAt(finishedIndex, state, detail)
        advance()
    }

    private fun advance() {
        val elapsed = SystemClock.elapsedRealtime() - lastSendAt
        val wait = (INTERVAL_MS - elapsed).coerceAtLeast(0L)
        handler.postDelayed({
            if (stopped) return@postDelayed
            index++
            sendNext()
        }, wait)
    }

    private fun finishAll() {
        running = false
        handler.removeCallbacks(resultTimeout)
        binding.progressText.text = getString(R.string.sending_done_progress, successCount, failedCount)
        binding.keepOpenText.visibility = View.GONE
        binding.closeButton.isEnabled = true
        unregisterSentReceiver()
    }

    private fun confirmStop() {
        if (!running) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.sending_stop_title)
            .setMessage(R.string.sending_stop_body)
            .setPositiveButton(R.string.sending_stop_yes) { _, _ -> stopSending() }
            .setNegativeButton(R.string.sending_stop_no, null)
            .show()
    }

    private fun stopSending() {
        stopped = true
        running = false
        handler.removeCallbacksAndMessages(null)
        currentJobIndex = -1
        binding.progressText.text =
            getString(R.string.sending_stopped_progress, successCount, failedCount)
        binding.keepOpenText.visibility = View.GONE
        binding.closeButton.isEnabled = true
        unregisterSentReceiver()
    }

    override fun onDestroy() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        unregisterSentReceiver()
        super.onDestroy()
    }

    private fun describeResult(rc: Int): String = when (rc) {
        SmsManager.RESULT_ERROR_RADIO_OFF -> "機内モードまたは電波がオフです"
        SmsManager.RESULT_ERROR_NO_SERVICE -> "圏外のため送信できませんでした"
        SmsManager.RESULT_ERROR_NULL_PDU -> "送信データに問題がありました"
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "送信できませんでした（通信事業者の設定をご確認ください）"
        else -> "送信できませんでした（コード $rc）"
    }
}
