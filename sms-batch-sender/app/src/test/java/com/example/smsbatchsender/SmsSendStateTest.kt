package com.example.smsbatchsender

import com.example.smsbatchsender.send.SmsSendState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * v1.4 で追加した送信状態（SmsSendState）の動きを確かめる。
 * 画面と Service の両方がこの状態を見るため、件数の数え方や終わりの扱いが
 * ずれないことをここで押さえておく。
 */
class SmsSendStateTest {

    @Before
    fun setUp() {
        SmsSendState.reset()
    }

    private fun job(name: String) = SmsSendState.Job(name, "09012345678", "本文")

    @Test
    fun `開始すると全件が待機中で送信中になる`() {
        SmsSendState.begin(listOf(job("山田"), job("佐藤")), simConfigured = true)

        assertTrue(SmsSendState.isRunning)
        assertEquals(SmsSendState.RunState.RUNNING, SmsSendState.runState)
        assertEquals(2, SmsSendState.total)
        assertEquals(0, SmsSendState.successCount)
        assertEquals(0, SmsSendState.failedCount)
        assertEquals(SmsSendState.ItemState.WAITING, SmsSendState.items[0].state)
        assertEquals(SmsSendState.ItemState.WAITING, SmsSendState.items[1].state)
    }

    @Test
    fun `送り始めた件数が1から数えられる`() {
        SmsSendState.begin(listOf(job("山田"), job("佐藤")), simConfigured = true)

        SmsSendState.markSending(0)
        assertEquals(1, SmsSendState.currentNumber)
        assertEquals(SmsSendState.ItemState.SENDING, SmsSendState.items[0].state)

        SmsSendState.markSending(1)
        assertEquals(2, SmsSendState.currentNumber)
    }

    @Test
    fun `成功と失敗を別々に数える`() {
        SmsSendState.begin(listOf(job("山田"), job("佐藤"), job("鈴木")), simConfigured = true)

        SmsSendState.markResult(0, SmsSendState.ItemState.OK, "")
        SmsSendState.markResult(1, SmsSendState.ItemState.FAILED, "圏外")
        SmsSendState.markResult(2, SmsSendState.ItemState.TIMEOUT, "")

        assertEquals(1, SmsSendState.successCount)
        // 失敗とタイムアウトは失敗として数える
        assertEquals(2, SmsSendState.failedCount)
        assertEquals(SmsSendState.ItemState.OK, SmsSendState.items[0].state)
        assertEquals("圏外", SmsSendState.items[1].detail)
    }

    @Test
    fun `完了すると送信中でなくなり件数は残る`() {
        SmsSendState.begin(listOf(job("山田")), simConfigured = true)
        SmsSendState.markResult(0, SmsSendState.ItemState.OK, "")

        SmsSendState.finish(SmsSendState.RunState.FINISHED)

        assertFalse(SmsSendState.isRunning)
        assertEquals(SmsSendState.RunState.FINISHED, SmsSendState.runState)
        assertEquals(0, SmsSendState.currentNumber)
        assertEquals(1, SmsSendState.successCount)
        assertEquals(1, SmsSendState.total)
    }

    @Test
    fun `範囲外の件数を指定しても落ちない`() {
        SmsSendState.begin(listOf(job("山田")), simConfigured = true)

        SmsSendState.markSending(5)
        SmsSendState.markResult(5, SmsSendState.ItemState.OK, "")

        assertEquals(0, SmsSendState.currentNumber)
        assertEquals(0, SmsSendState.successCount)
    }

    @Test
    fun `状態が変わると画面に知らせる`() {
        var notified = 0
        val listener = object : SmsSendState.Listener {
            override fun onSendStateChanged() {
                notified++
            }
        }
        SmsSendState.addListener(listener)
        try {
            SmsSendState.begin(listOf(job("山田")), simConfigured = true)
            SmsSendState.markSending(0)
            SmsSendState.markResult(0, SmsSendState.ItemState.OK, "")
            SmsSendState.finish(SmsSendState.RunState.FINISHED)
        } finally {
            SmsSendState.removeListener(listener)
        }

        assertEquals(4, notified)
    }
}
