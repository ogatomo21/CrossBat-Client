package net.ogatomo.crossbat

import org.junit.Assert.*
import org.junit.Test

class NotificationPolicyTest {
    private fun event(id:String="event",time:Long=101,level:Int=20,threshold:Int=20,name:String="Pixel") =
        AutomationEvent(id,"device",name,level,threshold,time)

    @Test fun optInRequiresCurrentSessionPermissionAndRunning(){
        assertTrue(NotificationPolicy.canPoll(true,true,true,false))
        assertFalse(NotificationPolicy.canPoll(false,true,true,false))
        assertFalse(NotificationPolicy.canPoll(true,false,true,false))
        assertFalse(NotificationPolicy.canPoll(true,true,false,false))
        assertFalse(NotificationPolicy.canPoll(true,true,true,true))
    }
    @Test fun acceptsEmptyAndStrictlyIncreasingPage(){
        assertTrue(NotificationPolicy.validPage(100,100,emptyList()))
        assertTrue(NotificationPolicy.validPage(100,102,listOf(event(),event("event2",102))))
    }
    @Test fun initialOptInOnlyAcceptsServerCursorWithoutEvents(){
        assertTrue(NotificationPolicy.validPage(null,1000,emptyList()))
        assertFalse(NotificationPolicy.validPage(null,0,emptyList()))
        assertFalse(NotificationPolicy.validPage(null,1000,listOf(event())))
        assertFalse(NotificationPolicy.validPage(1000,1000,listOf(event(time=999))))
    }
    @Test fun oldSessionAndOldOptInCannotApply(){
        val old=NotificationSnapshot("old-uuid",null)
        assertFalse(NotificationPolicy.sameSnapshot(null,old))
        assertFalse(NotificationPolicy.sameSnapshot(NotificationSnapshot("new-uuid",null),old))
        assertFalse(NotificationPolicy.sameSnapshot(NotificationSnapshot("old-uuid",1000),old))
        assertTrue(NotificationPolicy.sameSnapshot(old,old))
    }
    @Test fun noCursorJumpOrDuplicateBoundary(){
        assertFalse(NotificationPolicy.validPage(100,200,listOf(event())))
        assertFalse(NotificationPolicy.validPage(100,100,listOf(event())))
        assertFalse(NotificationPolicy.validPage(100,100,listOf(event(time=100))))
        assertFalse(NotificationPolicy.validPage(100,101,listOf(event(),event("event2",101))))
        assertFalse(NotificationPolicy.validPage(100,102,listOf(event(),event(time=102))))
    }
    @Test fun validatesRemoteNumbersAndNames(){
        assertFalse(NotificationPolicy.validEvent(event(level=-1)))
        assertFalse(NotificationPolicy.validEvent(event(level=21)))
        assertFalse(NotificationPolicy.validEvent(event(level=101,threshold=101)))
        assertFalse(NotificationPolicy.validEvent(event(threshold=-1)))
        assertFalse(NotificationPolicy.validEvent(event(level=0,threshold=0)))
        assertFalse(NotificationPolicy.validEvent(event(name="bad\nname")))
        assertFalse(NotificationPolicy.validEvent(event(id="../bad")))
    }
    @Test fun notificationTextRemovesControlsAndPreservesWholeCharacters(){
        assertEquals("端末A",NotificationPolicy.safeDeviceName("端末\nA\u202E"))
        assertEquals("端末",NotificationPolicy.safeDeviceName("\u202E\n"))
        val many=NotificationPolicy.safeDeviceName("🙂".repeat(90))
        assertEquals(64,many.codePointCount(0,many.length))
        assertTrue(NotificationPolicy.validEvent(event(name=many)))
    }
    @Test fun boundedDedupeDoesNotDuplicateOrGrowUnbounded(){
        val recent=(1..300).fold(emptyList<String>()){r,n->NotificationPolicy.remember(r,"event$n")}
        assertEquals(256,recent.size)
        assertFalse("event1" in recent)
        assertEquals(1,NotificationPolicy.remember(recent,"event300").count{it=="event300"})
        assertEquals("event45",NotificationPolicy.remember(recent,"event45").last())
    }
    @Test fun testNotificationRequiresDedicatedKindAndSentinelFields(){
        val sample=AutomationEvent("test-uuid","test","CrossBat",-1,0,101,"test")
        assertTrue(NotificationPolicy.validPage(100,101,listOf(sample)))
        assertFalse(NotificationPolicy.validEvent(sample.copy(level=20)))
        assertFalse(NotificationPolicy.validEvent(sample.copy(device="device")))
        assertFalse(NotificationPolicy.validEvent(sample.copy(threshold=20)))
        assertFalse(NotificationPolicy.validEvent(sample.copy(kind="low")))
    }
    @Test fun rejectsOversizedPage(){
        val events=(1..101).map{n->event("event$n",100+n.toLong())}
        assertFalse(NotificationPolicy.validPage(100,201,events))
    }
}
