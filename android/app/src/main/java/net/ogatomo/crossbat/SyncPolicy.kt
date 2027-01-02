package net.ogatomo.crossbat

import java.time.Instant

internal object SyncPolicy {
    const val MAX_QUEUE = 100
    const val MAX_BATCH = 10
    private const val ONE_DAY_MS = 86_400_000L

    // Invalid or over-age records cannot be accepted and should not poison
    // the entire offline queue. The newest record is captured independently.
    fun keep(timestamp: String?, now: Long): Boolean {
        val measured = timestamp?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: return false
        return measured >= now - ONE_DAY_MS && measured <= now + 300_000L
    }

    fun capture(retry: Boolean, newest: String?, now: Long): Boolean {
        if (!retry) return true
        val measured = newest?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: return true
        // Short retries reuse records; sustained offline operation still
        // captures a sample at normal 15-minute intervals.
        return now - measured >= 15 * 60_000L
    }

    // Retain an unacknowledged capture for the next daily or manual attempt,
    // but do not upload stale snapshots after extended device inactivity.
    fun keepStats(measured:Long,now:Long)=measured>0 && measured>=now-7*ONE_DAY_MS && measured<=now+300_000L

    fun retryStats(status:Int?)=status==null || retryable(status)

    // Real capture timestamps, not simulated samples for missed intervals.
    fun captureDue(lastCapture:Long,now:Long)=lastCapture<=0L || lastCapture>now || now-lastCapture>=15*60_000L

    // The guide is one-time, only relevant to a registered device with sync enabled.
    fun showPowerGuide(linked:Boolean,sync:Boolean,seen:Boolean,exempt:Boolean)=linked && sync && !seen && !exempt

    fun statsDue(manual:Boolean,last:Long,now:Long)=manual || last<=0L || now-last>=23*60*60_000L

    fun sameGeneration(requestedGeneration:String?,currentGeneration:String?)=
        !requestedGeneration.isNullOrBlank() && requestedGeneration==currentGeneration

    fun matchesManualStats(requestedGeneration:String?,currentGeneration:String?,device:String?)=
        sameGeneration(requestedGeneration,currentGeneration) && !device.isNullOrBlank() && device!="null"

    fun invalidMeasurement(status: Int) = status == 400 || status == 422

    fun sameTarget(device: String, fields: Set<String>, latestDevice: String, latestFields: Set<String>) =
        device.isNotBlank() && device != "null" && device == latestDevice && fields == latestFields

    fun retryable(status: Int) = status == 408 || status == 409 || status == 429 || status in 500..599
}
