package com.example.smsbatchsender

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.smsbatchsender.data.PreviewItem
import com.example.smsbatchsender.data.RecipientStore
import com.example.smsbatchsender.data.TemplateRenderer
import com.example.smsbatchsender.data.TemplateStore
import com.example.smsbatchsender.databinding.ActivityPreviewBinding
import com.example.smsbatchsender.util.PhoneUtil

/**
 * 送信前の確認画面。宛先名・電話番号・差し込み後の本文を見せてから送信へ進む。
 */
class PreviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPreviewBinding
    private lateinit var adapter: PreviewAdapter
    private val items = mutableListOf<PreviewItem>()
    private var pendingSend = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            // 端末の返答に無い項目は、今の許可状態で判断する
            val smsGranted = result[Manifest.permission.SEND_SMS] ?: hasPermission(Manifest.permission.SEND_SMS)
            val phoneGranted = result[Manifest.permission.READ_PHONE_STATE]
                ?: hasPermission(Manifest.permission.READ_PHONE_STATE)

            if (smsGranted) {
                // 電話（SIM情報）が未許可でも、予備の分割方法で送信できるので止めない
                if (!phoneGranted) {
                    Toast.makeText(
                        this,
                        R.string.permission_read_phone_skipped,
                        Toast.LENGTH_LONG
                    ).show()
                }
                if (pendingSend) {
                    pendingSend = false
                    confirmAndSend()
                }
            } else {
                pendingSend = false
                binding.sendButton.isEnabled = true
                AlertDialog.Builder(this)
                    .setTitle(R.string.permission_title)
                    .setMessage(R.string.permission_denied)
                    .setPositiveButton(R.string.close, null)
                    .show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = PreviewAdapter()
        binding.previewList.layoutManager = LinearLayoutManager(this)
        binding.previewList.adapter = adapter

        buildItems()

        binding.backButton.setOnClickListener { finish() }
        binding.sendButton.setOnClickListener {
            binding.sendButton.isEnabled = false
            requestSend()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!pendingSend) binding.sendButton.isEnabled = items.isNotEmpty()
    }

    private fun buildItems() {
        val store = RecipientStore(this)
        val templateStore = TemplateStore(this)
        val template = templateStore.load()
        val usesAmount = TemplateRenderer.hasAmountTag(template)

        items.clear()
        for (recipient in store.load().filter { it.selected }) {
            val body = TemplateRenderer.render(template, recipient)
            val warnings = mutableListOf<String>()
            if (!PhoneUtil.isValid(recipient.phone)) {
                warnings.add(getString(R.string.preview_warn_phone))
            }
            if (usesAmount && recipient.amount.isBlank()) {
                warnings.add(getString(R.string.preview_warn_amount))
            }
            if (body.isBlank()) {
                warnings.add(getString(R.string.preview_warn_empty))
            }
            if (body.length > 400) {
                warnings.add(getString(R.string.preview_warn_long))
            }
            items.add(PreviewItem(recipient, body, warnings))
        }

        adapter.submit(items)
        binding.countText.text = if (items.isEmpty()) {
            getString(R.string.preview_none)
        } else {
            getString(R.string.preview_count, items.size)
        }
        binding.sendButton.isEnabled = items.isNotEmpty()
        binding.sendButton.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun requestSend() {
        if (items.isEmpty()) return
        if (hasSendPermissions()) {
            confirmAndSend()
        } else {
            pendingSend = true
            AlertDialog.Builder(this)
                .setTitle(R.string.permission_title)
                .setMessage(R.string.permission_body)
                .setPositiveButton(R.string.permission_allow) { _, _ -> requestPermissions() }
                .setNegativeButton(R.string.cancel) { _, _ ->
                    pendingSend = false
                    binding.sendButton.isEnabled = true
                }
                .show()
        }
    }

    /** SMSの送信と、SIM情報を見る権限（電話）をまとめて要求する。 */
    private fun requestPermissions() {
        permissionLauncher.launch(
            arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE)
        )
    }

    private fun confirmAndSend() {
        AlertDialog.Builder(this)
            .setTitle(R.string.preview_confirm_title)
            .setMessage(getString(R.string.preview_confirm_body, items.size))
            .setPositiveButton(R.string.preview_send) { _, _ -> startSending() }
            .setNegativeButton(R.string.cancel) { _, _ ->
                binding.sendButton.isEnabled = true
            }
            .show()
    }

    private fun startSending() {
        val ids = ArrayList<String>(items.size)
        for (item in items) ids.add(item.recipient.id)

        val intent = Intent(this, SendingActivity::class.java)
        intent.putStringArrayListExtra(SendingActivity.EXTRA_IDS, ids)
        startActivity(intent)
        finish()
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasSmsPermission(): Boolean = hasPermission(Manifest.permission.SEND_SMS)

    private fun hasPhonePermission(): Boolean =
        hasPermission(Manifest.permission.READ_PHONE_STATE)

    private fun hasSendPermissions(): Boolean = hasSmsPermission() && hasPhonePermission()
}
