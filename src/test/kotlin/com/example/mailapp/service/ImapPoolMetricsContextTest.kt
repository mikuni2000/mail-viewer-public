package com.example.mailapp.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletResponse

internal class ImapPoolMetricsContextTest {

    @Test
    fun withSkipPoolReturnOnMissRestoresExistingStateAndWritesHeader() {
        val response = MockHttpServletResponse()
        ImapPoolMetricsContext.start(response)
        try {
            assertFalse(ImapPoolMetricsContext.shouldSkipPoolReturnOnMiss())
            ImapPoolMetricsContext.withSkipPoolReturnOnMiss(true) {
                assertTrue(ImapPoolMetricsContext.shouldSkipPoolReturnOnMiss())
                ImapPoolMetricsContext.recordMiss()
            }
            assertFalse(ImapPoolMetricsContext.shouldSkipPoolReturnOnMiss())
            assertEquals("MISS", response.getHeader(ImapPoolMetricsContext.HEADER_NAME))
        } finally {
            ImapPoolMetricsContext.clear()
        }
    }

    @Test
    fun withSkipPoolReturnOnMissWorksWithoutStartAndCleansUp() {
        assertFalse(ImapPoolMetricsContext.shouldSkipPoolReturnOnMiss())
        ImapPoolMetricsContext.withSkipPoolReturnOnMiss(true) {
            assertTrue(ImapPoolMetricsContext.shouldSkipPoolReturnOnMiss())
        }
        assertFalse(ImapPoolMetricsContext.shouldSkipPoolReturnOnMiss())
    }
}
