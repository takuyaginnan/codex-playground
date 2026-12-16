package com.example.smsbatchsender.util

/**
 * SMS本文を、端末に頼らずアプリ側だけで分割する予備の処理。
 *
 * `SmsManager.divideMessage()` は端末（メーカー独自の実装）によっては内部で
 * `TelephonyManager.getGroupIdLevel1()` を呼び、`READ_PHONE_STATE` 権限が無いと
 * `SecurityException: getGroupIdLevel1` で落ちる。権限を許可してもらえない場合や、
 * 端末側の分割処理が失敗した場合でも送信を止めないよう、ここで同じ規則で分割する。
 *
 * 分割の規則（Android の SmsMessage.fragmentText と同じ考え方）:
 * ・GSM 7ビットで表せる文字だけの本文 → 1通160文字まで、分割時は1通153文字まで
 * ・それ以外（日本語・絵文字などを含む）→ 1通70文字まで、分割時は1通67文字まで
 * ・拡張文字（€ { } [ ] ~ | ^ ＼ など）は7ビットでも2文字分として数える
 * ・絵文字などのサロゲートペアは途中で切らない
 */
object SmsDivider {

    /** GSM 7ビットで1通に収まる上限（7ビット単位） */
    const val GSM_SINGLE_LIMIT = 160

    /** GSM 7ビットで分割するときの1通あたりの上限（7ビット単位） */
    const val GSM_MULTI_LIMIT = 153

    /** それ以外（UCS-2）で1通に収まる上限（UTF-16の文字数） */
    const val UCS2_SINGLE_LIMIT = 70

    /** それ以外（UCS-2）で分割するときの1通あたりの上限（UTF-16の文字数） */
    const val UCS2_MULTI_LIMIT = 67

    /** GSM 03.38 の基本文字（1文字＝7ビット） */
    private const val GSM_BASIC_CHARS =
        "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡" +
            "ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"

    /** GSM 03.38 の拡張文字（エスケープ＋1文字＝2文字分） */
    private const val GSM_EXTENSION_CHARS = "\u000C^{}\\[~]|€"

    /** GSM 7ビットで送れる本文かどうか。 */
    fun isGsm7Bit(text: String): Boolean = text.all { septetCount(it) > 0 }

    /**
     * 本文を1通ずつに分割する。空文字なら空のリストを返す。
     * 分割が不要なら、元の本文をそのまま1件だけ返す。
     */
    fun divide(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        return if (isGsm7Bit(text)) divideGsm(text) else divideUcs2(text)
    }

    /** その文字が7ビットで送れるなら消費するビット数（7ビット単位）、送れなければ 0。 */
    private fun septetCount(c: Char): Int = when {
        GSM_EXTENSION_CHARS.indexOf(c) >= 0 -> 2
        GSM_BASIC_CHARS.indexOf(c) >= 0 -> 1
        else -> 0
    }

    private fun divideGsm(text: String): List<String> {
        var total = 0
        for (c in text) total += septetCount(c)
        if (total <= GSM_SINGLE_LIMIT) return listOf(text)

        val parts = ArrayList<String>()
        val current = StringBuilder()
        var currentSeptets = 0
        for (c in text) {
            val cost = septetCount(c)
            if (currentSeptets + cost > GSM_MULTI_LIMIT) {
                parts.add(current.toString())
                current.setLength(0)
                currentSeptets = 0
            }
            current.append(c)
            currentSeptets += cost
        }
        if (current.isNotEmpty()) parts.add(current.toString())
        return parts
    }

    private fun divideUcs2(text: String): List<String> {
        if (text.length <= UCS2_SINGLE_LIMIT) return listOf(text)

        val parts = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + UCS2_MULTI_LIMIT, text.length)
            // 絵文字などのサロゲートペアの途中で切ると文字化けするので、1つ手前で切る
            if (end < text.length && end - 1 > start && Character.isHighSurrogate(text[end - 1])) {
                end--
            }
            parts.add(text.substring(start, end))
            start = end
        }
        return parts
    }
}
