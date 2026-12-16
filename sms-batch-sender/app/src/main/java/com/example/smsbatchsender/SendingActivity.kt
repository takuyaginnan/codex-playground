package com.example.smsbatchsender

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.smsbatchsender.databinding.ActivitySendingBinding
import com.example.smsbatchsender.send.SmsSendState

/**
 * 送信の進み具合を表示する画面。
 *
 * v1.4 からは実際の送信は SmsSendService（Foreground Service）が行う。
 * この画面は SmsSendState の内容を表示するだけで、閉じても送信は続く。
 * もう一度開くと、そのときの進み具合・結果がそのまま見られる。
 */
class SendingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_IDS = "extra_ids"
    }

    private lateinit var binding: ActivitySendingBinding
    private lateinit var adapter: SendStatusAdapter

    /** この画面から送信を始めた直後か（Service が動き出すまでの一瞬の表示用）。 */
    private var startingSend = false

    private val listener = object : SmsSendState.Listener {
        override fun onSendStateChanged() {
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySendingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, R.string.permission_needed_short, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        adapter = SendStatusAdapter()
        binding.statusList.layoutManager = LinearLayoutManager(this)
        binding.statusList.adapter = adapter

        binding.closeButton.setOnClickListener { finish() }
        binding.stopButton.setOnClickListener { confirmStop() }
        binding.keepOpenText.setText(R.string.sending_keep_open)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                confirmLeave()
            }
        })

        // 画面が作り直されたとき（回転など）は、送信を二重に始めない
        if (savedInstanceState == null) {
            val ids = intent.getStringArrayListExtra(EXTRA_IDS) ?: arrayListOf()
            if (ids.isNotEmpty() && !SmsSendState.isRunning) {
                startSendService(ids)
            }
        }

        render()
    }

    override fun onStart() {
        super.onStart()
        SmsSendState.addListener(listener)
        render()
    }

    override fun onStop() {
        SmsSendState.removeListener(listener)
        super.onStop()
    }

    private fun startSendService(ids: ArrayList<String>) {
        startingSend = true
        ContextCompat.startForegroundService(this, SmsSendService.startIntent(this, ids))

        // 通知が許可されていなくても送信は続く（進み具合が通知に出ないだけ）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(
                this,
                R.string.permission_notification_denied_short,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** SmsSendState の内容を画面に出す。 */
    private fun render() {
        adapter.submit(SmsSendState.items)

        if (SmsSendState.runState != SmsSendState.RunState.IDLE) startingSend = false
        // 送信を始めた直後は、Service が動き出すまで「準備中」を出す
        val runState = if (startingSend) SmsSendState.RunState.RUNNING else SmsSendState.runState
        val total = SmsSendState.total
        when (runState) {
            SmsSendState.RunState.RUNNING -> {
                if (total == 0) {
                    binding.progressText.setText(R.string.sending_preparing_progress)
                } else {
                    val current = SmsSendState.currentNumber.coerceAtLeast(1).coerceAtMost(total)
                    binding.progressText.text = getString(R.string.sending_progress, current, total)
                }
                binding.keepOpenText.visibility = View.VISIBLE
                binding.stopButton.visibility = View.VISIBLE
                binding.stopButton.isEnabled = true
                binding.closeButton.text = getString(R.string.sending_close_background)
                binding.closeButton.isEnabled = true
                binding.simHintText.visibility =
                    if (SmsSendState.simConfigured) View.GONE else View.VISIBLE
            }
            SmsSendState.RunState.FINISHED -> {
                binding.progressText.text = getString(
                    R.string.sending_done_progress,
                    SmsSendState.successCount,
                    SmsSendState.failedCount
                )
                binding.keepOpenText.visibility = View.GONE
                binding.stopButton.visibility = View.GONE
                binding.closeButton.text = getString(R.string.sending_close)
                binding.closeButton.isEnabled = true
                binding.simHintText.visibility = View.GONE
            }
            SmsSendState.RunState.STOPPED -> {
                binding.progressText.text = getString(
                    R.string.sending_stopped_progress,
                    SmsSendState.successCount,
                    SmsSendState.failedCount
                )
                binding.keepOpenText.visibility = View.GONE
                binding.stopButton.visibility = View.GONE
                binding.closeButton.text = getString(R.string.sending_close)
                binding.closeButton.isEnabled = true
                binding.simHintText.visibility = View.GONE
            }
            SmsSendState.RunState.IDLE -> {
                binding.progressText.setText(R.string.sending_idle_progress)
                binding.keepOpenText.visibility = View.GONE
                binding.stopButton.visibility = View.GONE
                binding.closeButton.text = getString(R.string.sending_close)
                binding.closeButton.isEnabled = true
                binding.simHintText.visibility = View.GONE
            }
        }
    }

    /** 戻るボタン。送信中なら「閉じても続く」ことを伝えてから閉じる。 */
    private fun confirmLeave() {
        if (!SmsSendState.isRunning) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.sending_leave_title)
            .setMessage(R.string.sending_leave_body)
            .setPositiveButton(R.string.sending_leave_ok) { _, _ -> finish() }
            .setNeutralButton(R.string.sending_stop_yes) { _, _ -> stopSending() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** 中止ボタン。確認してから Service に停止を伝える。 */
    private fun confirmStop() {
        if (!SmsSendState.isRunning) {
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
        startService(SmsSendService.stopIntent(this))
        // 表示は Service からの状態通知で「中止しました」に変わる
    }
}
