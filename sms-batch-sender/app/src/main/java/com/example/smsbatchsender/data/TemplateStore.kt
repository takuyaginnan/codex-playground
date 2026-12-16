package com.example.smsbatchsender.data

import android.content.Context
import com.example.smsbatchsender.R

/**
 * 本文テンプレートを端末内に保存する。
 */
class TemplateStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(RecipientStore.PREF_NAME, Context.MODE_PRIVATE)

    val defaultTemplate: String
        get() = appContext.getString(R.string.default_template)

    fun load(): String {
        val saved = prefs.getString(KEY_TEMPLATE, null)
        return if (saved.isNullOrBlank()) defaultTemplate else saved
    }

    fun save(template: String) {
        prefs.edit().putString(KEY_TEMPLATE, template).apply()
    }

    fun reset() {
        prefs.edit().remove(KEY_TEMPLATE).apply()
    }

    companion object {
        private const val KEY_TEMPLATE = "template_body"
    }
}
