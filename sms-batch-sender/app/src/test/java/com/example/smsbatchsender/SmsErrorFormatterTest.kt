package com.example.smsbatchsender

import com.example.smsbatchsender.util.SmsErrorFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class SmsErrorFormatterTest {

    private class NoMessageException : Exception()

    @Test
    fun showsClassNameAndMessage() {
        val text = SmsErrorFormatter.fromException(IllegalArgumentException("text is null"))
        assertEquals("IllegalArgumentException: text is null", text)
    }

    @Test
    fun showsClassNameOnlyWhenMessageIsMissing() {
        assertEquals("NoMessageException", SmsErrorFormatter.fromException(NoMessageException()))
    }

    @Test
    fun trimsBlankMessage() {
        assertEquals(
            "IllegalStateException",
            SmsErrorFormatter.fromException(IllegalStateException("   "))
        )
    }

    @Test
    fun keepsLocalizedMessageAsIs() {
        val text = SmsErrorFormatter.fromException(RuntimeException("この文字は送信できません"))
        assertEquals("RuntimeException: この文字は送信できません", text)
    }
}
