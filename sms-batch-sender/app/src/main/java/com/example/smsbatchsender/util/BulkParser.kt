package com.example.smsbatchsender.util

import com.example.smsbatchsender.data.Recipient

/**
 * 「名前,電話番号,金額,メモ」形式のテキストをまとめて宛先に変換する。
 * 区切りはカンマ・全角カンマ・読点・タブに対応。
 */
object BulkParser {

    data class Result(
        val recipients: List<Recipient>,
        val skipped: Int
    )

    fun parse(text: String): Result {
        val recipients = mutableListOf<Recipient>()
        var skipped = 0

        for (rawLine in text.split("\n")) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val fields = split(line)
            if (fields.size < 2) {
                skipped++
                continue
            }

            val name = fields[0].trim()
            val phoneRaw = fields[1].trim()
            if (name.isEmpty() || !PhoneUtil.isValid(phoneRaw)) {
                skipped++
                continue
            }

            // 3列目以降：数字だけが続く間は金額の桁区切りとみなして連結する
            val amountBuilder = StringBuilder()
            var cursor = 2
            while (cursor < fields.size) {
                val token = fields[cursor].trim()
                if (token.isEmpty()) {
                    cursor++
                    continue
                }
                if (token.all { it.isDigit() || it == ',' || it == '，' || it == ' ' }) {
                    amountBuilder.append(token.filter { it.isDigit() })
                    cursor++
                } else {
                    break
                }
            }
            val amount = amountBuilder.toString()
            val memo = if (cursor < fields.size) {
                fields.subList(cursor, fields.size).joinToString(",") { it.trim() }
            } else {
                ""
            }

            recipients.add(
                Recipient(
                    name = name,
                    phone = PhoneUtil.normalize(phoneRaw),
                    amount = amount,
                    memo = memo,
                    selected = true
                )
            )
        }

        return Result(recipients, skipped)
    }

    private fun split(line: String): List<String> = when {
        line.contains('\t') -> line.split('\t')
        line.contains(',') -> line.split(',')
        line.contains('，') -> line.split('，')
        line.contains('、') -> line.split('、')
        else -> listOf(line)
    }
}
