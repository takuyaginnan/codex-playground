package com.example.smsbatchsender.data

/**
 * テンプレート本文に宛先ごとの値を差し込む。
 * 差し込みタグは半角・全角の両方の波かっこに対応する。
 */
object TemplateRenderer {

    const val TAG_NAME = "{名前}"
    const val TAG_AMOUNT = "{金額}"
    const val TAG_MEMO = "{メモ}"

    private val NAME_TAGS = listOf("{名前}", "｛名前｝")
    private val AMOUNT_TAGS = listOf("{金額}", "｛金額｝")
    private val MEMO_TAGS = listOf("{メモ}", "｛メモ｝")

    fun render(template: String, recipient: Recipient): String {
        val kept = mutableListOf<String>()
        for (line in template.split("\n")) {
            var text = line
            for (tag in NAME_TAGS) text = text.replace(tag, recipient.name)
            for (tag in AMOUNT_TAGS) text = text.replace(tag, recipient.amount)
            for (tag in MEMO_TAGS) text = text.replace(tag, recipient.memo)

            val hadBlankTag =
                (AMOUNT_TAGS.any { line.contains(it) } && recipient.amount.isBlank()) ||
                    (MEMO_TAGS.any { line.contains(it) } && recipient.memo.isBlank())

            // 差し込みが空になった行（例：「金額：円」「｛メモ｝」だけの行）は送らない
            if (hadBlankTag && isOnlyDecoration(text)) continue
            kept.add(text)
        }
        var result = kept.joinToString("\n")
        while (result.endsWith("\n\n")) {
            result = result.dropLast(1)
        }
        return result
    }

    fun hasAmountTag(template: String): Boolean = AMOUNT_TAGS.any { template.contains(it) }

    fun hasMemoTag(template: String): Boolean = MEMO_TAGS.any { template.contains(it) }

    private fun isOnlyDecoration(text: String): Boolean {
        var t = text
        for (d in DECORATIONS) {
            t = t.replace(d, "")
        }
        return t.isBlank()
    }

    private val DECORATIONS = listOf(
        "金額", "円", "：", ":", " ", "　", "【", "】", "（", "）", "(", ")", "・", "-", "ー"
    )
}
