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

    @Test fun rejectOnlyInvalidMeasurementsWithoutTargetChanges(){
        assertTrue(SyncPolicy.invalidMeasurement(400))
        assertTrue(SyncPolicy.invalidMeasurement(422))
        for(status in listOf(401,403,404,408,409,429,500))assertFalse(SyncPolicy.invalidMeasurement(status))
        val fields=setOf("level", "status")
        assertTrue(SyncPolicy.sameTarget("device",fields,"device",fields))
        assertFalse(SyncPolicy.sameTarget("device",fields,"another",fields))
        assertFalse(SyncPolicy.sameTarget("device",fields,"device",setOf("level")))
        assertFalse(SyncPolicy.sameTarget("",fields,"",fields))
        assertFalse(SyncPolicy.sameTarget("null",fields,"null",fields))
    }

    @Test fun foregroundCatchUpUsesActualCaptureAge(){
        assertTrue(SyncPolicy.captureDue(0,now))
        assertTrue(SyncPolicy.captureDue(now+1,now))
        assertFalse(SyncPolicy.captureDue(now-899_999,now))
        assertTrue(SyncPolicy.captureDue(now-900_000,now))
    }

    @Test fun batteryGuideIsOptionalAndScopedToEnabledSync(){
        for(linked in listOf(false,true)) for(sync in listOf(false,true))
            for(seen in listOf(false,true)) for(exempt in listOf(false,true)){
                assertEquals(linked && sync && !seen && !exempt,SyncPolicy.showPowerGuide(linked,sync,seen,exempt))
            }
    }

    @Test fun transientFailuresRetryOnly(){
        for(status in listOf(408,409,429,500,503,599))assertTrue(SyncPolicy.retryable(status))
        for(status in listOf(200,400,401,402,403,404,422))assertFalse(SyncPolicy.retryable(status))
    }
    @Test fun manualStatsBypassPeriodicGateWithoutCrossingSessions(){
        assertFalse(SyncPolicy.statsDue(false,now-60_000,now))
        assertTrue(SyncPolicy.statsDue(true,now-60_000,now))
        assertTrue(SyncPolicy.statsDue(false,now-23*60*60_000L,now))
        assertTrue(SyncPolicy.statsDue(false,0,now))
        assertTrue(SyncPolicy.sameGeneration("a","a"))
        assertFalse(SyncPolicy.sameGeneration("a","b"))
        assertFalse(SyncPolicy.sameGeneration(null,null))
        assertTrue(SyncPolicy.matchesManualStats("a","a","device"))
        assertFalse(SyncPolicy.matchesManualStats("a","b","device"))
        assertFalse(SyncPolicy.matchesManualStats(null,null,"device"))
        assertFalse(SyncPolicy.matchesManualStats("a","a",null))
    }
    @Test fun pendingStatsSurviveTransientNetworkErrorsButExpire(){
        for(status in listOf(null,408,409,429,500,503))assertTrue(SyncPolicy.retryStats(status))
        for(status in listOf(400,401,402,403,404,422))assertFalse(SyncPolicy.retryStats(status))
        assertTrue(SyncPolicy.keepStats(now-7*86_400_000L,now))
        assertFalse(SyncPolicy.keepStats(now-7*86_400_000L-1,now))
        assertFalse(SyncPolicy.keepStats(now+300_001,now))
        assertFalse(SyncPolicy.keepStats(0,now))
    }
}
