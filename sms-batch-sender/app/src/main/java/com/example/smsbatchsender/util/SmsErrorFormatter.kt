package com.example.smsbatchsender.util

/**
 * 送信まわりで起きた例外を、画面（ステータス欄）に出せる短い文言にする。
 *
 * 原因が分からないまま「送信失敗」だけ出すと、どこを直せばよいか分からないため、
 * 「例外の種類: 内容」の形でそのまま添える。内容が空のときは種類だけを返す。
 */
object SmsErrorFormatter {

    /** 例: IllegalArgumentException: text is null */
    fun fromException(e: Throwable): String {
        val name = e.javaClass.simpleName.ifBlank { "Exception" }
        val message = (e.localizedMessage ?: e.message).orEmpty().trim()
        return if (message.isEmpty()) name else "$name: $message"
    }
}
