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

    fun retryable(status: Int) = status == 408 || status == 409 || status == 429 || status in 500..599
}
