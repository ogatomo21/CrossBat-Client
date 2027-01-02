package net.ogatomo.crossbat

internal object FcmWakePolicy {
    const val RENEW_MS = 24 * 60 * 60 * 1000L
    fun validWake(data:Map<String,String>) =
        data.keys == setOf("type","id") && data["type"]=="crossbat-wake" &&
            data["id"]?.matches(Regex("[A-Za-z0-9:_-]{1,128}"))==true
    fun renewalNeeded(registeredGeneration:String?,generation:String?,last:Long,now:Long,dirty:Boolean) =
        generation!=null && (dirty||registeredGeneration!=generation||now<last||now-last>=RENEW_MS)
}
