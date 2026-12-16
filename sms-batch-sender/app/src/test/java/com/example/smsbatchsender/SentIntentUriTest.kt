package com.example.smsbatchsender

import com.example.smsbatchsender.util.SentIntentUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 送信結果（Sent）の受け取りで使うデータURIの確認。
 *
 * v1.2 までは Intent 側にだけデータURI（smsbatch://sent/…）を付けていて、
 * IntentFilter 側にスキームを付けていなかったため、送信結果が一度も届かず
 * 「結果が届きませんでした（タイムアウト）」になっていた。
 * Intent と Filter のスキームが同じ定数から作られていることを固定しておく。
 */
class SentIntentUriTest {

    @Test
    fun schemeIsSmsbatch() {
        assertEquals("smsbatch", SentIntentUri.SCHEME)
    }

    @Test
    fun uriStartsWithScheme() {
        assertTrue(SentIntentUri.of(0).startsWith(SentIntentUri.SCHEME + "://"))
    }

    @Test
    fun uriIsBasePlusRequestCode() {
        assertEquals("smsbatch://sent/0", SentIntentUri.of(0))
        assertEquals("smsbatch://sent/203", SentIntentUri.of(203))
        assertEquals("smsbatch://sent/1601", SentIntentUri.of(1601))
    }

    @Test
    fun lastPathSegmentIsRequestCode() {
        // 受信側は intent.data?.lastPathSegment を requestCode として読む
        listOf(0, 7, 203, 1601).forEach { requestCode ->
            val uri = SentIntentUri.of(requestCode)
            assertEquals(requestCode.toString(), uri.substringAfterLast('/'))
        }
    }
}
