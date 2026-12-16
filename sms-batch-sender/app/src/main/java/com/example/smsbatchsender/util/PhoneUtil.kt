package com.example.smsbatchsender.util

/**
 * 電話番号の整形・検証。ハイフン、空白、全角数字などを受け付ける。
 */
object PhoneUtil {

    /** 数字（と先頭の +）だけを残す。全角数字は半角に直し、+81 は 0 始まりに直す。 */
    fun normalize(raw: String): String {
        val builder = StringBuilder()
        for (ch in raw) {
            val code = ch.code
            when {
                code in '0'.code..'9'.code -> builder.append(ch)
                code in 0xFF10..0xFF19 -> builder.append('0' + (code - 0xFF10))
                ch == '+' -> builder.append('+')
                else -> Unit
            }
        }
        var value = builder.toString()
        if (value.startsWith("+81")) {
            val rest = value.substring(3)
            // "+81 (0)90..." のように 0 が残っている連絡先データも 0 始まりに揃える
            value = if (rest.startsWith("0")) rest else "0" + rest
        }
        return value
    }

    fun isValid(raw: String): Boolean {
        val value = normalize(raw)
        if (value.startsWith("+")) {
            return value.length in 10..16
        }
        return value.length in 10..11 && value.startsWith("0")
    }

    /** 画面表示用。携帯番号（11桁）は 090-1234-5678 の形にする。 */
    fun format(raw: String): String {
        val value = normalize(raw)
        return if (value.length == 11 && value.startsWith("0")) {
            value.substring(0, 3) + "-" + value.substring(3, 7) + "-" + value.substring(7)
        } else {
            value
        }
    }
}
