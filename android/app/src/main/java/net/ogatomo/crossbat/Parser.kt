package net.ogatomo.crossbat

object Parser {
    private val duration=Regex("""(\d+)(ms|d|h|m|s)""")
    private val mah=Regex("""Computed drain:\s*([0-9]+(?:\.[0-9]+)?)(?=\s|,|$)""")
    fun parse(lines:Sequence<String>):Pair<Long?,Double?>{
        var screen:Long?=null
        var drain:Double?=null
        for(line in lines){
            val text=line.trim()
            if(text.startsWith("Screen on:")){
                val time=text.substringAfter(':').substringBefore('(').trim()
                val parts=duration.findAll(time).toList()
                if(parts.isNotEmpty() && parts.joinToString(""){it.value}==time.replace(" ","")){
                    val parsed=runCatching{
                        parts.fold(0L){ total, part ->
                            val unit=when(part.groupValues[2]){"d"->86400000L;"h"->3600000L;"m"->60000L;"s"->1000L;else->1L}
                            Math.addExact(total,Math.multiplyExact(part.groupValues[1].toLong(),unit))
                        }
                    }.getOrNull()
                    if(parsed!=null)screen=parsed
                }
            }
            if(text.startsWith("Capacity:")||text.startsWith("Computed drain:"))
                mah.find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>=0}?.let{drain=it}
        }
        return screen to drain
    }
}
