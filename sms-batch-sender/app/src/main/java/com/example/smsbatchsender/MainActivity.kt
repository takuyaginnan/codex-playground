package com.example.smsbatchsender

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.smsbatchsender.data.Recipient
import com.example.smsbatchsender.data.RecipientStore
import com.example.smsbatchsender.databinding.ActivityMainBinding
import com.example.smsbatchsender.databinding.DialogBulkImportBinding
import com.example.smsbatchsender.send.SmsSendState
import com.example.smsbatchsender.util.BulkParser
import com.example.smsbatchsender.util.PhoneUtil

/**
 * 宛先リストの画面。追加・編集・削除・まとめて登録・テンプレート編集・プレビューへの入口。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: RecipientStore
    private lateinit var adapter: RecipientAdapter

    private val recipients = mutableListOf<Recipient>()
    private var pendingOpenPreview = false

    private val sendStateListener = object : SmsSendState.Listener {
        override fun onSendStateChanged() {
            updateSendingBanner()
        }
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            // 端末の返答に無い項目は、今の許可状態で判断する
            val smsGranted = result[Manifest.permission.SEND_SMS] ?: hasSmsPermission()
            val phoneGranted = result[Manifest.permission.READ_PHONE_STATE] ?: hasPhonePermission()
            // 通知は「送信中の進み具合を出す」ためだけのもの。拒否されても送信は止めない。
            val notificationDenied = wantsNotificationPermission() &&
                !(result[Manifest.permission.POST_NOTIFICATIONS] ?: hasNotificationPermission())

            if (smsGranted) {
                toast(getString(R.string.permission_granted))
                if (!phoneGranted) {
                    toast(getString(R.string.permission_read_phone_skipped))
                }
                if (notificationDenied) {
                    toast(getString(R.string.permission_notification_denied))
                }
                if (pendingOpenPreview) {
                    pendingOpenPreview = false
                    openPreview()
                }
            } else {
                pendingOpenPreview = false
                showPermissionSettingsDialog()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = RecipientStore(this)

        adapter = RecipientAdapter(
            onCheckedChange = { recipient, checked ->
                recipient.selected = checked
                store.save(recipients)
                updateCount()
            },
            onEdit = { recipient -> openEdit(recipient.id) },
            onDelete = { recipient -> confirmDelete(recipient) }
        )

        binding.recipientList.layoutManager = LinearLayoutManager(this)
        binding.recipientList.adapter = adapter

        binding.addButton.setOnClickListener { openEdit(null) }
        binding.bulkButton.setOnClickListener { showBulkDialog() }
        binding.templateButton.setOnClickListener {
            startActivity(Intent(this, TemplateActivity::class.java))
        }
        binding.previewButton.setOnClickListener { requestPreview() }
        binding.selectAllButton.setOnClickListener { setAllSelected(true) }
        binding.clearAllButton.setOnClickListener { setAllSelected(false) }
        binding.sendingBannerButton.setOnClickListener {
            startActivity(Intent(this, SendingActivity::class.java))
        }

        askPermissionOnFirstLaunch()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onStart() {
        super.onStart()
        SmsSendState.addListener(sendStateListener)
        updateSendingBanner()
    }

    override fun onStop() {
        SmsSendState.removeListener(sendStateListener)
        super.onStop()
    }

    /** 送信中なら、一覧の上に「送信中です（1/5件）▶ 画面を開く」を出す。 */
    private fun updateSendingBanner() {
        if (!::binding.isInitialized) return
        val running = SmsSendState.isRunning
        binding.sendingBannerButton.visibility = if (running) View.VISIBLE else View.GONE
        if (running) {
            val current = SmsSendState.currentNumber.coerceAtLeast(1)
            binding.sendingBannerButton.text =
                getString(R.string.sending_banner, current, SmsSendState.total)
        }
    }

    private fun reload() {
        recipients.clear()
        recipients.addAll(store.load())
        adapter.submit(recipients)
        updateCount()
    }

    private fun updateCount() {
        binding.countText.text =
            getString(R.string.count_format, recipients.size, recipients.count { it.selected })
        binding.emptyText.visibility = if (recipients.isEmpty()) View.VISIBLE else View.GONE
        binding.previewButton.isEnabled = recipients.any { it.selected }
    }

    private fun setAllSelected(selected: Boolean) {
        for (recipient in recipients) recipient.selected = selected
        store.save(recipients)
        adapter.submit(recipients)
        updateCount()
    }

    private fun openEdit(id: String?) {
        val intent = Intent(this, RecipientEditActivity::class.java)
        if (id != null) intent.putExtra(RecipientEditActivity.EXTRA_ID, id)
        startActivity(intent)
    }

    private fun confirmDelete(recipient: Recipient) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_confirm_title)
            .setMessage(
                getString(
                    R.string.delete_confirm_body,
                    recipient.name,
                    PhoneUtil.format(recipient.phone)
                )
            )
            .setPositiveButton(R.string.delete) { _, _ ->
                store.remove(recipient.id)
                reload()
                toast(getString(R.string.deleted))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBulkDialog() {
        val dialogBinding = DialogBulkImportBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.bulk_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.bulk_add_action, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = dialogBinding.bulkInput.text?.toString().orEmpty()
                val result = BulkParser.parse(text)
                if (result.recipients.isEmpty()) {
                    toast(getString(R.string.bulk_nothing))
                    return@setOnClickListener
                }
                val list = store.load()
                list.addAll(result.recipients)
                store.save(list)
                reload()
                if (result.skipped > 0) {
                    toast(getString(R.string.bulk_result, result.recipients.size, result.skipped))
                } else {
                    toast(getString(R.string.bulk_result_ok, result.recipients.size))
                }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun requestPreview() {
        val selectedCount = recipients.count { it.selected }
        if (selectedCount == 0) {
            toast(getString(R.string.preview_none))
            return
        }
        if (hasSmsPermission()) {
            openPreview()
        } else {
            pendingOpenPreview = true
            AlertDialog.Builder(this)
                .setTitle(R.string.permission_title)
                .setMessage(R.string.permission_body)
                .setPositiveButton(R.string.permission_allow) { _, _ -> requestPermissions() }
                .setNegativeButton(R.string.cancel) { _, _ -> pendingOpenPreview = false }
                .show()
        }
    }

    /** SMSの送信と、SIM情報を見る権限（電話）、通知（進み具合の表示）をまとめて要求する。 */
    private fun requestPermissions() {
        permissionLauncher.launch(permissionList())
    }

    /** 通知の権限は Android 13（API 33）以上でだけ聞く。 */
    private fun wantsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasNotificationPermission()

    private fun permissionList(): Array<String> {
        val list = mutableListOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE)
        if (wantsNotificationPermission()) list.add(Manifest.permission.POST_NOTIFICATIONS)
        return list.toTypedArray()
    }

    private fun openPreview() {
        if (!hasSmsPermission()) {
            showPermissionSettingsDialog()
            return
        }
        startActivity(Intent(this, PreviewActivity::class.java))
    }

    private fun askPermissionOnFirstLaunch() {
        if (hasSmsPermission() && hasPhonePermission()) return
        val prefs = getSharedPreferences(RecipientStore.PREF_NAME, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PERMISSION_PROMPTED, false)) return
        prefs.edit().putBoolean(KEY_PERMISSION_PROMPTED, true).apply()

        AlertDialog.Builder(this)
            .setTitle(R.string.permission_title)
            .setMessage(R.string.permission_body)
            .setPositiveButton(R.string.permission_allow) { _, _ -> requestPermissions() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showPermissionSettingsDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.permission_title)
            .setMessage(R.string.permission_denied)
            .setPositiveButton(R.string.permission_settings) { _, _ ->
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
                startActivity(intent)
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun hasSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasPhonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val KEY_PERMISSION_PROMPTED = "permission_prompted"
    }
}
