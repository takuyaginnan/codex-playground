package com.example.smsbatchsender

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.smsbatchsender.data.Recipient
import com.example.smsbatchsender.data.RecipientStore
import com.example.smsbatchsender.databinding.ActivityRecipientEditBinding
import com.example.smsbatchsender.util.PhoneUtil

/**
 * 宛先の追加・編集画面。
 */
class RecipientEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRecipientEditBinding
    private lateinit var store: RecipientStore
    private var editing: Recipient? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRecipientEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = RecipientStore(this)

        val id = intent.getStringExtra(EXTRA_ID)
        if (id == null) {
            binding.sendTargetCheck.isChecked = true
        } else {
            val recipient = store.find(id)
            if (recipient != null) {
                editing = recipient
                binding.titleText.setText(R.string.edit_title_edit)
                binding.nameInput.setText(recipient.name)
                binding.phoneInput.setText(recipient.phone)
                binding.amountInput.setText(recipient.amount)
                binding.memoInput.setText(recipient.memo)
                binding.sendTargetCheck.isChecked = recipient.selected
            }
        }

        binding.backButton.setOnClickListener { finish() }
        binding.saveButton.setOnClickListener { save() }
    }

    private fun save() {
        val name = binding.nameInput.text?.toString()?.trim().orEmpty()
        val phoneRaw = binding.phoneInput.text?.toString()?.trim().orEmpty()

        if (name.isEmpty()) {
            binding.nameInput.error = getString(R.string.error_name_required)
            binding.nameInput.requestFocus()
            return
        }
        if (!PhoneUtil.isValid(phoneRaw)) {
            binding.phoneInput.error = getString(R.string.error_phone_invalid)
            binding.phoneInput.requestFocus()
            return
        }

        val phone = PhoneUtil.normalize(phoneRaw)
        val amount = binding.amountInput.text?.toString()?.trim().orEmpty()
        val memo = binding.memoInput.text?.toString()?.trim().orEmpty()
        val selected = binding.sendTargetCheck.isChecked

        val current = editing
        if (current == null) {
            store.add(
                Recipient(
                    name = name,
                    phone = phone,
                    amount = amount,
                    memo = memo,
                    selected = selected
                )
            )
        } else {
            current.name = name
            current.phone = phone
            current.amount = amount
            current.memo = memo
            current.selected = selected
            store.update(current)
        }

        Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        const val EXTRA_ID = "extra_recipient_id"
    }
}
