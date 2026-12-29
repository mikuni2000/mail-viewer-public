package com.example.mailapp.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

internal class LoginRateLimiterTest {

    @Test
    fun blocksAccountAfterMaxFailuresAndClearsOnSuccess() {
        val l = LoginRateLimiter(3, 100, Duration.ofMinutes(10))
        for (i in 0 until 3) {
            assertEquals(0, l.retryAfterSeconds("1.1.1.$i", "default", "User@example.com"))
            l.recordFailure("1.1.1.$i", "default", "User@example.com")
        }
        assertTrue(l.retryAfterSeconds("9.9.9.9", "default", "user@example.com") > 0, "大文字小文字を区別しない")
        assertEquals(0, l.retryAfterSeconds("9.9.9.9", "default", "other@example.com"))
        l.recordSuccess("default", "user@example.com")
        assertEquals(0, l.retryAfterSeconds("9.9.9.9", "default", "user@example.com"))
    }

    @Test
    fun blocksIpAcrossDifferentAccounts() {
        val l = LoginRateLimiter(100, 3, Duration.ofMinutes(10))
        for (i in 0 until 3) l.recordFailure("2.2.2.2", "default", "u$i")
        assertTrue(l.retryAfterSeconds("2.2.2.2", "default", "new-user") > 0)
        assertEquals(0, l.retryAfterSeconds("3.3.3.3", "default", "new-user"))
    }

    @Test
    fun failuresExpireAfterWindow() {
        val l = LoginRateLimiter(1, 1, Duration.ofMillis(30))
        l.recordFailure("4.4.4.4", "default", "u")
        assertTrue(l.retryAfterSeconds("4.4.4.4", "default", "u") > 0)
        Thread.sleep(60)
        assertEquals(0, l.retryAfterSeconds("4.4.4.4", "default", "u"))
    }

    @Test
    fun zeroDisablesLimit() {
        val l = LoginRateLimiter(0, 0, Duration.ofMinutes(1))
        for (i in 0 until 50) l.recordFailure("5.5.5.5", "default", "u")
        assertEquals(0, l.retryAfterSeconds("5.5.5.5", "default", "u"))
    }
}
