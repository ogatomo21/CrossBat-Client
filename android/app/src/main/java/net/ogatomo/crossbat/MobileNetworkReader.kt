package net.ogatomo.crossbat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import android.annotation.SuppressLint
import androidx.annotation.RequiresApi
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

internal object MobileNetworkPolicy {
    fun enabled(cell: Boolean,optIn: Boolean,permission: Boolean,foreground: Boolean)=cell&&optIn&&permission&&foreground
    fun carrier(raw:String?):String? = NetworkPolicy.metadataValue(raw)?.takeUnless{it.all(Char::isDigit)}
    fun carrierLabel(registered:String?,simName:String?,subscriptionName:String?):String? {
        carrier(registered)?.let{return it}
        val fallback=carrier(simName)?:carrier(subscriptionName)?:return null
        return NetworkPolicy.metadataValue(fallback+"（SIM）")
    }
    fun technology(type: Int,override: Int?=null):String? = when(override) {
        1,2 -> "4G+"
        3 -> "5G"
        4,5 -> "5G+"
        else -> when(type){
            20 -> "5G"
            13,19 -> if(type==19)"4G+" else "4G"
            3,5,6,8,9,10,12,14,15,17 -> "3G"
            1,2,4,7,11,16 -> if(type==7)"1x" else "2G"
            else -> null
        }
    }
}

internal object MobileNetworkReader {
    fun permitted(ctx:Context)=ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)==PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun read(ctx:Context):JSONArray? {
        if(!permitted(ctx)||!NetworkPolicy.foreground)return null
        val manager=ctx.getSystemService(TelephonyManager::class.java)?:return null
        val subs=ctx.getSystemService(SubscriptionManager::class.java)?:return null
        val list=runCatching{subs.activeSubscriptionInfoList}.getOrNull()?:return null
        val result=JSONArray()
        // Subscription and SIM identifiers are used only on-device; output is an explicit allowlist.
        for(sub in list.filter{it.simSlotIndex in 0..1}.sortedBy{it.simSlotIndex}.distinctBy{it.simSlotIndex}.take(2)){
            if(!permitted(ctx)||!NetworkPolicy.foreground)return null
            val per=runCatching{manager.createForSubscriptionId(sub.subscriptionId)}.getOrNull()?:continue
            val row=JSONObject().put("slot",sub.simSlotIndex+1)
            val state=runCatching{per.serviceState?.state}.getOrNull()
            val service=state?.let{it==ServiceState.STATE_IN_SERVICE}
            row.put("inService",service?:JSONObject.NULL)
            val registered=if(service==true)runCatching{per.networkOperatorName}.getOrNull() else null
            MobileNetworkPolicy.carrierLabel(registered,
                runCatching{per.simOperatorName}.getOrNull(),
                runCatching{sub.carrierName?.toString()}.getOrNull())?.let{row.put("carrier",it)}
            if(service==true){
                val level=runCatching{per.signalStrength?.level}.getOrNull()?.takeIf{it in 0..4}
                row.put("signalLevel",level?:JSONObject.NULL)
                val technology=if(Build.VERSION.SDK_INT>=31)displayTechnology(ctx,per) else null
                (technology?:runCatching{MobileNetworkPolicy.technology(per.dataNetworkType)}.getOrNull())?.let{row.put("technology",it)}
            }else row.put("signalLevel",JSONObject.NULL)
            result.put(row)
        }
        return result.takeIf{it.length()>0&&permitted(ctx)&&NetworkPolicy.foreground}
    }

    @RequiresApi(31)
    @SuppressLint("MissingPermission")
    private fun displayTechnology(ctx:Context, manager:TelephonyManager):String? {
        val result=CompletableFuture<TelephonyDisplayInfo>()
        val callback=object:TelephonyCallback(),TelephonyCallback.DisplayInfoListener {
            override fun onDisplayInfoChanged(info:TelephonyDisplayInfo){result.complete(info)}
        }
        return try{
            manager.registerTelephonyCallback(ctx.mainExecutor,callback)
            result.get(250,TimeUnit.MILLISECONDS).let{MobileNetworkPolicy.technology(it.networkType,it.overrideNetworkType)}
        }catch(_:Exception){null}
        finally{runCatching{manager.unregisterTelephonyCallback(callback)}}
    }
}
