package net.ogatomo.crossbat

internal object NetworkPolicy {
    @Volatile var foreground = false
    fun normalizeSsid(raw:String?):String? {
        // Android's UTF-8 SSIDs are quoted. Unquoted hex is not a name.
        if(raw==null || raw.length<2 || raw.first()!='"' || raw.last()!='"') return null
        val ssid=raw.substring(1,raw.length-1)
        return ssid.takeIf { it.isNotEmpty() && it.toByteArray(Charsets.UTF_8).size in 1..32 &&
            !it.equals("<unknown ssid>",ignoreCase=true) && it.none { c -> c.code in 0..31 || c.code in 127..159 } }
    }
    fun metadataValue(raw:String?,maxBytes:Int=128)=raw?.trim()?.takeIf {
        it.isNotEmpty() && it.toByteArray(Charsets.UTF_8).size<=maxBytes &&
            !it.equals("unknown",ignoreCase=true) && it.none{c->c.code in 0..31 || c.code in 127..159}
    }

    fun fieldSelected(fields:Set<String>, field:String) =
        field in fields || (field=="cell" && "mobile" in fields)

    fun canAttachSsid(enabled:Boolean, visible:Boolean, fine:Boolean, wifi:Boolean, fresh:Boolean) =
        enabled && visible && fine && wifi && fresh
}
