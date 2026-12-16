package com.example.smsbatchsender.data

/**
 * 送信前プレビューの1行分（宛先＋差し込み後の本文＋注意事項）。
 */
data class PreviewItem(
    val recipient: Recipient,
    val body: String,
    val warnings: List<String>
)
