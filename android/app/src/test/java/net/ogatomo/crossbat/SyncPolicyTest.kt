package net.ogatomo.crossbat

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class SyncPolicyTest {
    private val now=Instant.parse("2026-12-31T13:00:00Z").toEpochMilli()

    @Test fun expiredMalformedAndFutureRecordsDoNotPoisonQueue(){
        assertFalse(SyncPolicy.keep(null, now))
        assertFalse(SyncPolicy.keep("invalid", now))
        assertFalse(SyncPolicy.keep("2026-12-30T12:59:59Z", now))
        assertTrue(SyncPolicy.keep("2026-12-30T13:00:00Z", now))
        assertTrue(SyncPolicy.keep("2026-12-31T13:05:00Z", now))
        assertFalse(SyncPolicy.keep("2026-12-31T13:05:01Z", now))
    }

    @Test fun retriesDoNotGenerateDuplicateMeasurements(){
        assertTrue(SyncPolicy.capture(false, "2026-12-31T12:59:00Z", now))
        assertFalse(SyncPolicy.capture(true, "2026-12-31T12:59:00Z", now))
        assertTrue(SyncPolicy.capture(true, null, now))
        assertTrue(SyncPolicy.capture(true, "2026-12-31T12:45:00Z", now))
        assertEquals(10, SyncPolicy.MAX_BATCH)
        assertEquals(100, SyncPolicy.MAX_QUEUE)
    }

    @Test fun transientFailuresRetryOnly(){
        for(status in listOf(408,409,429,500,503,599))assertTrue(SyncPolicy.retryable(status))
        for(status in listOf(200,400,401,402,403,404,422))assertFalse(SyncPolicy.retryable(status))
    }
}
