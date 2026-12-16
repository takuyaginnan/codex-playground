package com.example.smsbatchsender

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.smsbatchsender.data.Recipient
import com.example.smsbatchsender.data.RecipientStore
import com.example.smsbatchsender.databinding.ActivityRecipientEditBinding
import com.example.smsbatchsender.util.PhoneUtil

/**
 * 宛先の追加・編集画面。
 * 「📱 連絡先から読み込む」で、スマホ標準の連絡先ピッカーから名前と電話番号を選んで入力できます。
 * ピッカー経由なら READ_CONTACTS 権限は不要です。
 */
class RecipientEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRecipientEditBinding
    private lateinit var store: RecipientStore
    private var editing: Recipient? = null

    private val contactPickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val uri = result.data?.data
                if (uri == null) {
                    toast(getString(R.string.contact_load_error))
                } else {
                    loadContact(uri)
                }
            }
        }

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
        binding.contactPickButton.setOnClickListener { pickContact() }
    }

    private fun pickContact() {
        try {
            val intent = Intent(
                Intent.ACTION_PICK,
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            )
            contactPickerLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            toast(getString(R.string.contact_app_missing))
        } catch (e: SecurityException) {
            toast(getString(R.string.contact_load_error))
        } catch (e: Exception) {
            toast(getString(R.string.contact_load_error))
        }
    }

    private fun loadContact(uri: Uri) {
        try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    toast(getString(R.string.contact_load_error))
                    return
                }
                val nameIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                )
                val numberIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                val name = if (nameIndex >= 0) {
                    cursor.getString(nameIndex)?.trim().orEmpty()
                } else {
                    ""
                }
                val rawNumber = if (numberIndex >= 0) {
                    cursor.getString(numberIndex)?.trim().orEmpty()
                } else {
                    ""
                }
                val phone = PhoneUtil.normalize(rawNumber)

                if (phone.isEmpty()) {
                    toast(getString(R.string.contact_no_phone))
                    return
                }

                if (name.isNotEmpty()) {
                    binding.nameInput.setText(name.take(40))
                    binding.nameInput.error = null
                }
                binding.phoneInput.setText(phone.take(20))
                binding.phoneInput.error = null
                toast(getString(R.string.contact_loaded))
            } ?: run {
                toast(getString(R.string.contact_load_error))
            }
        } catch (e: SecurityException) {
            toast(getString(R.string.contact_load_error))
        } catch (e: Exception) {
            toast(getString(R.string.contact_load_error))
        }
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

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_ID = "extra_recipient_id"
    }
}
