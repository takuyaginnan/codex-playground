package com.example.smsbatchsender

import com.example.smsbatchsender.util.BulkParser
import com.example.smsbatchsender.util.PhoneUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BulkParserTest {

    @Test
    fun parsesCommaSeparatedLines() {
        val text = "山田 太郎,09012345678,12000,先月分\n佐藤 花子,08011112222,8000"
        val result = BulkParser.parse(text)
        assertEquals(2, result.recipients.size)
        assertEquals(0, result.skipped)
        assertEquals("山田 太郎", result.recipients[0].name)
        assertEquals("09012345678", result.recipients[0].phone)
        assertEquals("12000", result.recipients[0].amount)
        assertEquals("先月分", result.recipients[0].memo)
        assertEquals("", result.recipients[1].memo)
    }

    @Test
    fun parsesTabSeparatedLines() {
        val text = "山田 太郎\t090-1234-5678\t12,000\t先月分"
        val result = BulkParser.parse(text)
        assertEquals(1, result.recipients.size)
        assertEquals("09012345678", result.recipients[0].phone)
        assertEquals("12000", result.recipients[0].amount)
        assertEquals("先月分", result.recipients[0].memo)
    }

    @Test
    fun skipsInvalidLines() {
        val text = "名前だけの行\n山田 太郎,12345\n佐藤 花子,08011112222"
        val result = BulkParser.parse(text)
        assertEquals(1, result.recipients.size)
        assertEquals(2, result.skipped)
    }

    @Test
    fun normalizesPhoneNumber() {
        assertEquals("09012345678", PhoneUtil.normalize("090-1234-5678"))
        assertEquals("09012345678", PhoneUtil.normalize("０９０１２３４５６７８"))
        assertEquals("09012345678", PhoneUtil.normalize("+81 90 1234 5678"))
        assertEquals("09012345678", PhoneUtil.normalize("+81 (0)90-1234-5678"))
        assertEquals("0312345678", PhoneUtil.normalize("(03) 1234-5678"))
    }

    @Test
    fun validatesPhoneNumber() {
        assertTrue(PhoneUtil.isValid("090-1234-5678"))
        assertTrue(PhoneUtil.isValid("03-1234-5678"))
        assertFalse(PhoneUtil.isValid("12345"))
        assertFalse(PhoneUtil.isValid("abcdefghij"))
    }

    @Test
    fun formatsMobileNumber() {
        assertEquals("090-1234-5678", PhoneUtil.format("09012345678"))
        assertEquals("0312345678", PhoneUtil.format("0312345678"))
    }
}
