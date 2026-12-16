package com.example.smsbatchsender.data

import java.util.UUID

/**
 * 送信先1件分のデータ。すべて端末内（SharedPreferences）にのみ保存する。
 */
data class Recipient(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "",
    var phone: String = "",
    var amount: String = "",
    var memo: String = "",
    var selected: Boolean = true
)
