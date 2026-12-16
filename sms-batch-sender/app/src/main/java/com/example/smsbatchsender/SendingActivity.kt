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

/**
 * 実際に1件ずつ順番にSMSを送る画面。
 *
 * ・本文は divideMessage で分割し、sendMultipartTextMessage で送る（70文字超の日本語SMS対応）
 * ・1件送るごとに 1.5 秒あけて次の宛先へ進む（送信の詰まり・スパム判定対策）
 * ・送信結果は Sent の PendingIntent を BroadcastReceiver で受け取り、1件ずつ画面に反映する
 */
class SendingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_IDS = "extra_ids"

        private const val ACTION_SMS_SENT = "com.example.smsbatchsender.action.SMS_SENT"
        private const val URI_BASE = "smsbatch://sent/"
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

        smsManager = obtainSmsManager()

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

    @Suppress("DEPRECATION")
    private fun obtainSmsManager(): SmsManager =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(SmsManager::class.java)
        } else {
            SmsManager.getDefault()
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
        ContextCompat.registerReceiver(
            this,
            sentReceiver,
            IntentFilter(ACTION_SMS_SENT),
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

        val parts: List<String>? = try {
            smsManager.divideMessage(job.body)
        } catch (e: Exception) {
            null
        }
        if (parts.isNullOrEmpty()) {
            failedCount++
            adapter.updateAt(
                index,
                SendStatusAdapter.State.FAILED,
                getString(R.string.preview_warn_empty)
            )
            advance()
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
                .setData(Uri.parse(URI_BASE + requestCode))
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags = flags or PendingIntent.FLAG_MUTABLE
            }
            sentIntents.add(PendingIntent.getBroadcast(this, requestCode, intent, flags))
        }

        try {
            smsManager.sendMultipartTextMessage(job.phone, null, ArrayList(parts), sentIntents, null)
            lastSendAt = SystemClock.elapsedRealtime()
            handler.postDelayed(resultTimeout, RESULT_TIMEOUT_MS)
        } catch (e: Exception) {
            currentJobIndex = -1
            handler.removeCallbacks(resultTimeout)
            failedCount++
            adapter.updateAt(
                index,
                SendStatusAdapter.State.FAILED,
                getString(R.string.sms_send_error, e.message ?: "")
            )
            advance()
        }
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
