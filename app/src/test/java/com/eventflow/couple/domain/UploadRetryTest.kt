package com.eventflow.couple.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadRetryTest {

    @Test
    fun networkAndBusyStatusesAreRetriable() {
        assertTrue(UploadRetry.isRetriable(null))
        assertTrue(UploadRetry.isRetriable(408))
        assertTrue(UploadRetry.isRetriable(429))
        assertTrue(UploadRetry.isRetriable(500))
        assertTrue(UploadRetry.isRetriable(502))
        assertTrue(UploadRetry.isRetriable(503))
        assertTrue(UploadRetry.isRetriable(504))
    }

    @Test
    fun businessErrorsAreNotRetriable() {
        assertFalse(UploadRetry.isRetriable(400))
        assertFalse(UploadRetry.isRetriable(401))
        assertFalse(UploadRetry.isRetriable(403))
        assertFalse(UploadRetry.isRetriable(409))
        assertFalse(UploadRetry.isRetriable(413))
        // 云函数业务错误统一是 HTTP 200 + ok=false，不能当拥堵重试
        assertFalse(UploadRetry.isRetriable(200))
    }

    @Test
    fun backoffGrowsExponentiallyAndCaps() {
        assertEquals(800L, UploadRetry.backoffMillis(1))
        assertEquals(1600L, UploadRetry.backoffMillis(2))
        assertEquals(3200L, UploadRetry.backoffMillis(3))
        assertEquals(3200L, UploadRetry.backoffMillis(4))
        assertEquals(800L, UploadRetry.backoffMillis(0))
    }

    @Test
    fun jitterIsBounded() {
        assertEquals(1000L, UploadRetry.backoffMillis(1, 200))
        assertEquals(1100L, UploadRetry.backoffMillis(1, 700))
        assertEquals(800L, UploadRetry.backoffMillis(1, -50))
    }
}
