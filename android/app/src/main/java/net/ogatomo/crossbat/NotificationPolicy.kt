package net.ogatomo.crossbat

internal data class AutomationEvent(
    val id: String,
    val device: String,
    val deviceName: String,
    val level: Int,
    val threshold: Int,
    val created: Long,
    val kind: String = "low"
)

internal data class NotificationSnapshot(val epoch:String,val after:Long?)

internal object NotificationPolicy {
    const val MAX_PAGE = 100
    const val MAX_RECENT = 256
    const val MIN_REFRESH_MS = 60_000L

    fun canPoll(active:Boolean, enabled:Boolean, permission:Boolean, stopped:Boolean) =
        active && enabled && permission && !stopped

    fun safeDeviceName(value:String):String {
        val cleaned=Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]").replace(value,"").trim()
        val count=cleaned.codePointCount(0,cleaned.length)
        return cleaned.substring(0,cleaned.offsetByCodePoints(0,minOf(64,count))).ifBlank{"端末"}
    }

    fun validEvent(event:AutomationEvent):Boolean =
        event.id.matches(Regex("[A-Za-z0-9:_-]{1,128}")) &&
        event.device.matches(Regex("[A-Za-z0-9:_-]{1,128}")) &&
        event.deviceName.length in 1..128 && event.deviceName.none{it.isISOControl()} &&
        event.level in -1..100 && event.threshold in 0..100 && when(event.kind) {
            "test" -> event.device=="test" && event.level==-1 && event.threshold==0
            "low" -> event.threshold>0 && event.level in 0..event.threshold
            "below" -> event.level in 0 until event.threshold
            "above" -> event.level > event.threshold
            "full","connected","disconnected" -> true
            else -> false
        } &&
        event.created > 0

    // The server's owner-scoped event timestamps are strictly increasing.
    // Do not advance on a malformed/out-of-order page or an inconsistent cursor.
    fun validPage(after:Long?,nextAfter:Long,events:List<AutomationEvent>):Boolean {
        // Only an empty page can establish a server-side high-water mark.
        if(after==null)return events.isEmpty() && nextAfter>0
        if(after<0 || events.size>MAX_PAGE || events.any{!validEvent(it)}) return false
        if(events.map{it.id}.toSet().size!=events.size) return false
        var cursor:Long=after
        for(event in events){
            if(event.created<=cursor)return false
            cursor=event.created
        }
        return nextAfter==cursor
    }

    fun sameSnapshot(current:NotificationSnapshot?,requested:NotificationSnapshot):Boolean =
        current!=null && current==requested

    fun remember(recent:List<String>,id:String):List<String> =
        (recent.filter{it!=id}+id).takeLast(MAX_RECENT)
}
