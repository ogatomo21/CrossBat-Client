package net.ogatomo.crossbat

/** 自端末を先頭にし、それ以外の受信順序を保つ。 */
internal fun <T> prioritizeOwnDevice(devices: List<T>, ownId: String?, id: (T) -> String): List<T> {
    if (ownId == null) return devices
    val (own, others) = devices.partition { id(it) == ownId }
    return own + others
}
