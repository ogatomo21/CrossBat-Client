package net.ogatomo.crossbat

import android.content.Context

/** OSS build: no Firebase runtime, network registration or push jobs. */
internal object FcmTransport {
    const val available=false
    fun schedule(ctx:Context) = Unit
}
