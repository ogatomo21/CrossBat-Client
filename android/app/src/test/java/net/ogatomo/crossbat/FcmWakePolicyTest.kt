package net.ogatomo.crossbat

import org.junit.Assert.*
import org.junit.Test

class FcmWakePolicyTest {
    @Test fun strictDataOnlyWake(){
        val good=mapOf("type" to "crossbat-wake","id" to "test-123")
        assertTrue(FcmWakePolicy.validWake(good))
        assertFalse(FcmWakePolicy.validWake(good+("level" to "30")))
        assertFalse(FcmWakePolicy.validWake(good+("deviceName" to "private")))
        assertFalse(FcmWakePolicy.validWake(good+("id" to "invalid\n")))
        assertFalse(FcmWakePolicy.validWake(mapOf("type" to "crossbat-wake")))
    }
    @Test fun registrationRenewsForGenerationRotationAndClockChanges(){
        val now=FcmWakePolicy.RENEW_MS
        assertFalse(FcmWakePolicy.renewalNeeded("a",null,0,now,true))
        assertTrue(FcmWakePolicy.renewalNeeded("a","b",now,now,false))
        assertTrue(FcmWakePolicy.renewalNeeded("a","a",now,now,true))
        assertTrue(FcmWakePolicy.renewalNeeded("a","a",0,now,false))
        assertTrue(FcmWakePolicy.renewalNeeded("a","a",now,0,false))
        assertFalse(FcmWakePolicy.renewalNeeded("a","a",now,now+1,false))
    }
}
