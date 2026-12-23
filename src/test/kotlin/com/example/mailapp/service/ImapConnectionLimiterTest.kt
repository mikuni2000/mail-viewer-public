package com.example.mailapp.service

import com.example.mailapp.client.MailBusyException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

internal class ImapConnectionLimiterTest {

    @Test
    fun perUserLimitRejectsAfterTimeoutAndReleaseFreesSlot() {
        val limiter = ImapConnectionLimiter(2, 100, 50, 60_000)
        val l1 = limiter.acquire("h:993", "u")
        val l2 = limiter.acquire("h:993", "u")
        assertThrows(MailBusyException::class.java) { limiter.acquire("h:993", "u") }
        // 別ユーザーは影響を受けない
        val other = limiter.acquire("h:993", "v")
        l1.release()
        l1.release() // 冪等
        val l3 = limiter.acquire("h:993", "u")
        assertEquals(3, limiter.activeCount()) // l2, other, l3
        l2.release()
        other.release()
        l3.release()
        assertEquals(0, limiter.activeCount())
    }

    @Test
    fun perServerLimitAppliesAcrossUsersAndReleasesUserPermit() {
        val limiter = ImapConnectionLimiter(5, 1, 30, 60_000)
        val l1 = limiter.acquire("h:993", "a")
        assertThrows(MailBusyException::class.java) { limiter.acquire("h:993", "b") }
        l1.release()
        // サーバー枠で失敗した際にユーザー枠が漏れていないこと
        val l2 = limiter.acquire("h:993", "b")
        l2.release()
    }

    @Test
    fun expiredLeasesAreReclaimedWhenLimitReached() {
        val limiter = ImapConnectionLimiter(1, 0, 10, 20)
        limiter.acquire("h:993", "u") // 返却漏れ
        Thread.sleep(40)
        val l = limiter.acquire("h:993", "u") // 保持時間超過のリースが強制回収される
        assertNotNull(l)
        l.release()
    }

    @Test
    fun zeroLimitMeansUnlimited() {
        val limiter = ImapConnectionLimiter(0, 0, 10, 60_000)
        for (i in 0 until 50) limiter.acquire("h:993", "u")
        assertEquals(50, limiter.activeCount())
    }
}
