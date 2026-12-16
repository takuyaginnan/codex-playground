package com.example.smsbatchsender

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.smsbatchsender.data.TemplateStore
import com.example.smsbatchsender.databinding.ActivityTemplateBinding

/**
 * 本文テンプレートの編集画面。｛名前｝｛金額｝｛メモ｝が差し込みタグ。
 */
class TemplateActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTemplateBinding
    private lateinit var store: TemplateStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTemplateBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = TemplateStore(this)
        binding.templateInput.setText(store.load())

        binding.backButton.setOnClickListener { finish() }

        binding.resetButton.setOnClickListener {
            store.reset()
            binding.templateInput.setText(store.defaultTemplate)
            binding.templateInput.setSelection(binding.templateInput.text?.length ?: 0)
            Toast.makeText(this, R.string.template_reset_done, Toast.LENGTH_SHORT).show()
        }

        binding.saveButton.setOnClickListener {
            val text = binding.templateInput.text?.toString().orEmpty()
            if (text.isBlank()) {
                Toast.makeText(this, R.string.template_empty, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            store.save(text)
            Toast.makeText(this, R.string.template_saved, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
