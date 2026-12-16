package com.example.smsbatchsender

import com.example.smsbatchsender.util.SmsDivider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 端末の divideMessage が使えないときの予備の分割処理のテスト。
 */
class SmsDividerTest {

    /** 7ビットで数えたときの長さ（拡張文字は2） */
    private fun septets(text: String): Int {
        var total = 0
        for (c in text) {
            total += if (c in "\u000C^{}\\[~]|€") 2 else 1
        }
        return total
    }

    @Test
    fun emptyTextReturnsNoPart() {
        assertEquals(emptyList<String>(), SmsDivider.divide(""))
    }

    @Test
    fun shortJapaneseTextStaysOnePart() {
        val text = "こんにちは。ご請求の件でご連絡しました。"
        assertEquals(listOf(text), SmsDivider.divide(text))
    }

    @Test
    fun japaneseTextOf70CharsStaysOnePart() {
        val text = "あ".repeat(SmsDivider.UCS2_SINGLE_LIMIT)
        assertEquals(listOf(text), SmsDivider.divide(text))
    }

    @Test
    fun japaneseTextOf71CharsSplitsInto67And4() {
        val text = "あ".repeat(71)
        val parts = SmsDivider.divide(text)
        assertEquals(2, parts.size)
        assertEquals(67, parts[0].length)
        assertEquals(4, parts[1].length)
        assertEquals(text, parts.joinToString(""))
    }

    @Test
    fun gsmTextOf160CharsStaysOnePart() {
        val text = "a".repeat(SmsDivider.GSM_SINGLE_LIMIT)
        assertEquals(listOf(text), SmsDivider.divide(text))
    }

    @Test
    fun gsmTextOf161CharsSplitsInto153And8() {
        val text = "a".repeat(161)
        val parts = SmsDivider.divide(text)
        assertEquals(2, parts.size)
        assertEquals(153, parts[0].length)
        assertEquals(8, parts[1].length)
        assertEquals(text, parts.joinToString(""))
    }

    @Test
    fun gsmPartsNeverExceed153Septets() {
        val text = "0123456789".repeat(40) // 400文字
        val parts = SmsDivider.divide(text)
        assertTrue(parts.size > 1)
        for (part in parts) {
            assertTrue("part too long: ${part.length}", septets(part) <= SmsDivider.GSM_MULTI_LIMIT)
        }
        assertEquals(text, parts.joinToString(""))
    }

    @Test
    fun extensionCharacterCountsAsTwoSeptets() {
        // € は2文字分なので、80個でちょうど160
        val single = "€".repeat(80)
        assertEquals(listOf(single), SmsDivider.divide(single))

        // 81個（162）になると分割される。1通あたり152（76個）まで
        val parts = SmsDivider.divide("€".repeat(81))
        assertEquals(2, parts.size)
        assertEquals(76, parts[0].length)
        assertEquals(5, parts[1].length)
    }

    @Test
    fun longJapaneseTextIsSplitWithin67Chars() {
        val text = "本日はご請求の件でご連絡いたしました。ご確認のほどよろしくお願いいたします。" +
            "金額につきましては、下記のとおりです。何かご不明な点がございましたらご連絡ください。"
        val parts = SmsDivider.divide(text)
        assertTrue(parts.size > 1)
        for (part in parts) {
            assertTrue("part too long: ${part.length}", part.length <= SmsDivider.UCS2_MULTI_LIMIT)
        }
        assertEquals(text, parts.joinToString(""))
    }

    @Test
    fun emojiSurrogatePairIsNotSplitAcrossParts() {
        // 66文字 + 絵文字（2文字分） + 66文字。67文字目で切ると絵文字が壊れる
        val text = "a".repeat(66) + "\uD83D\uDE00" + "a".repeat(66)
        val parts = SmsDivider.divide(text)
        assertEquals(66, parts[0].length)
        for (part in parts) {
            assertTrue(part.length <= SmsDivider.UCS2_MULTI_LIMIT)
            assertFalse(Character.isHighSurrogate(part.last()))
            if (part !== parts.first()) {
                assertFalse(Character.isLowSurrogate(part.first()))
            }
        }
        assertEquals(text, parts.joinToString(""))
    }

    @Test
    fun detectsGsmSevenBitText() {
        assertTrue(SmsDivider.isGsm7Bit("Hello, world! 123"))
        assertTrue(SmsDivider.isGsm7Bit("a\nb\rc"))
        assertTrue(SmsDivider.isGsm7Bit("100€"))
        assertFalse(SmsDivider.isGsm7Bit("こんにちは"))
        assertFalse(SmsDivider.isGsm7Bit("金額：1,000円"))
        assertFalse(SmsDivider.isGsm7Bit("\uD83D\uDE00"))
    }

    @Test
    fun gsmBodyWithJapaneseLikeWideCharsUsesSevenBitAlphabet() {
        // 全角記号はGSM7ビットに無いのでUCS-2扱いになる
        assertFalse(SmsDivider.isGsm7Bit("￥１００"))
    }
}
