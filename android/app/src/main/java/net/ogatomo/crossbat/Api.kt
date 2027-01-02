package net.ogatomo.crossbat

import android.content.*
import android.Manifest
import android.location.LocationManager
import android.content.pm.PackageManager
import android.net.*
import android.os.Build
import android.telephony.TelephonyManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.security.keystore.*
import androidx.work.*
import org.json.JSONObject
import org.json.JSONArray
import java.net.*
import java.io.IOException
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.*
import java.security.InvalidKeyException

const val PUBLIC = "https://crossbat.ogatomo.net"
internal fun JSONObject.hasPlus() = optString("license") in setOf("plus", "supporter")

class ApiError(val status:Int): IOException("HTTP $status")

private const val QUEUE = "queue_box_v1"
private const val LEGACY_QUEUE = "queue"
private const val QUEUE_KEY = "crossbat.queue.v1"
private const val QUEUE_EPOCH = "queue_epoch"
internal const val STATS_PENDING = "stats_pending_v1"
private val sessionLock = Any()
private val keyLock = Any()

internal fun localKey(alias: String, create: Boolean): java.security.Key = synchronized(keyLock) {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    store.getKey(alias, null)?.let { return@synchronized it }
    if (!create) throw InvalidKeyException("Missing local key")
    KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        generateKey()
    }
}

class Api(private val ctx:Context, val host:String, private val token:String?=null){
    val prefs=ctx.getSharedPreferences("session",0)
    private val generation=prefs.getString("generation",null)
    fun valid()=token!=null && generation!=null && generation==prefs.getString("generation",null)
    internal fun statsGeneration()=generation?.takeIf{valid()}
    companion object {
        fun current(ctx: Context): Api? = synchronized(sessionLock) {
            val prefs = ctx.getSharedPreferences("session", 0)
            val blob = prefs.getString("credential", null) ?: return null
            val parts = LocalCipher(localKey("crossbat", false)).open(blob).split('\n')
            if (parts.size != 2 || parts.any { it.isBlank() } || prefs.getString("generation", null).isNullOrBlank())
                throw java.security.GeneralSecurityException("Invalid local credential")
            Api(ctx, parts[0], parts[1]).also { api ->
                // Upgrade before any network access, even if sync is paused.
                prefs.getString(LEGACY_QUEUE, null)?.let { old ->
                    if (prefs.contains(QUEUE)) {
                        api.readQueue()
                        if (!prefs.edit().remove(LEGACY_QUEUE).commit()) throw IOException()
                    } else api.writeQueue(JSONArray(old))
                }
            }
        }
    }

    fun save(secret:String) = synchronized(sessionLock) {
        val blob = LocalCipher(localKey("crossbat", true)).seal(host+"\n"+secret)
        if (!prefs.edit().clear().putString("generation", UUID.randomUUID().toString())
            .putString("credential", blob).commit()) throw IOException()
        AutomationNotifications.cancel(ctx)
    }

    fun logout() = synchronized(sessionLock) {
        if(valid()){
            if(!prefs.edit().clear().commit())throw IOException("Logout write failed")
            AutomationNotifications.cancel(ctx)
            runCatching{FcmTransport.schedule(ctx)}
        }
    }

    fun setAutomationNotifications(enabled:Boolean):Boolean=synchronized(sessionLock){
        if(!valid() || (enabled && !AutomationNotifications.canPost(ctx)))return@synchronized false
        val current=prefs.getBoolean(AutomationNotifications.ENABLED,false)
        if(current==enabled)return@synchronized true
        val edit=prefs.edit().putBoolean(AutomationNotifications.ENABLED,enabled)
            .remove(AutomationNotifications.CURSOR).remove(AutomationNotifications.RECENT).remove(AutomationNotifications.EPOCH)
        if(enabled){
            AutomationNotifications.prepareChannel(ctx)
            // The first successful request uses after=now, establishing the
            // cursor on the server rather than trusting the phone's clock.
            edit.putString(AutomationNotifications.EPOCH,UUID.randomUUID().toString())
        }
        if(!edit.commit())throw IOException("Notification setting write failed")
        if(!enabled)AutomationNotifications.cancel(ctx)
        true
    }

    internal fun notificationSnapshot(stopped:()->Boolean):NotificationSnapshot?=synchronized(sessionLock){
        if(!NotificationPolicy.canPoll(valid(),prefs.getBoolean(AutomationNotifications.ENABLED,false),
            AutomationNotifications.canPost(ctx),stopped()))return@synchronized null
        val epoch=prefs.getString(AutomationNotifications.EPOCH,null)?:return@synchronized null
        NotificationSnapshot(epoch,prefs.getLong(AutomationNotifications.CURSOR,0).takeIf{prefs.contains(AutomationNotifications.CURSOR)})
    }

    internal fun applyNotificationPage(snapshot:NotificationSnapshot,events:List<AutomationEvent>,nextAfter:Long,stopped:()->Boolean)=synchronized(sessionLock){
        if(!NotificationPolicy.sameSnapshot(notificationSnapshot(stopped),snapshot) ||
            !NotificationPolicy.validPage(snapshot.after,nextAfter,events))return@synchronized
        if(snapshot.after==null){
            if(!prefs.edit().putLong(AutomationNotifications.CURSOR,nextAfter).commit())throw IOException("Notification cursor write failed")
            return@synchronized
        }
        val recentRaw=JSONArray(prefs.getString(AutomationNotifications.RECENT,"[]"))
        var recent=List(recentRaw.length()){recentRaw.getString(it)}.takeLast(NotificationPolicy.MAX_RECENT)
        for(event in events){
            if(!NotificationPolicy.canPoll(valid(),prefs.getBoolean(AutomationNotifications.ENABLED,false),
                AutomationNotifications.canPost(ctx),stopped()))return@synchronized
            // A stable tag, plus persisted ID and cursor, suppresses repeat alerting.
            if(event.id !in recent)AutomationNotifications.post(ctx,event)
            if(!AutomationNotifications.canPost(ctx))return@synchronized
            recent=NotificationPolicy.remember(recent,event.id)
            if(!prefs.edit().putString(AutomationNotifications.RECENT,JSONArray(recent).toString())
                .putLong(AutomationNotifications.CURSOR,event.created).commit())throw IOException("Notification cursor write failed")
        }
    }

    // A delayed response from an older session must never mutate a new login.
    fun updateIfActive(requireStats: Boolean = false, stopped: () -> Boolean = { false },
                       edit: (SharedPreferences.Editor) -> Unit): Boolean = synchronized(sessionLock) {
        if (!valid() || !prefs.getBoolean("sync", false) ||
            (requireStats && !prefs.getBoolean("stats", false)) || stopped()) return@synchronized false
        val editor = prefs.edit()
        edit(editor)
        if (!editor.commit()) throw IOException("Session write failed")
        true
    }

    fun setSsidEnabled(enabled:Boolean):Boolean=synchronized(sessionLock) {
        valid() && prefs.edit().putBoolean("sendSsid",enabled).commit()
    }

    fun setMobileDetailsEnabled(enabled:Boolean):Boolean=synchronized(sessionLock) {
        valid() && prefs.edit().putBoolean("sendMobileDetails",enabled).commit()
    }

    fun resetQueue() = synchronized(sessionLock) {
        if (valid()) prefs.edit().remove(LEGACY_QUEUE).remove(QUEUE).remove(STATS_PENDING).remove("lastCapture").remove("lastReportAck")
            .putString(QUEUE_EPOCH, UUID.randomUUID().toString()).apply()
    }

    private val queueCipher by lazy {
        LocalCipher(localKey(QUEUE_KEY, !prefs.contains(QUEUE) && !prefs.contains(STATS_PENDING)), "CrossBat/queue/v1/"+checkNotNull(generation))
    }

    private fun readQueue(): JSONArray {
        val blob = prefs.getString(QUEUE, null) ?: return JSONArray()
        return JSONArray(queueCipher.open(blob))
    }

    private fun queueEpoch() = prefs.getString(QUEUE_EPOCH, "") ?: ""

    private fun writeQueue(queue: JSONArray, fields: Set<String>? = null, expectedEpoch: String? = null, capturedAt:Long? = null, acknowledgedAt:Long? = null) {
        val blob = if (queue.length() == 0) null else queueCipher.seal(queue.toString())
        synchronized(sessionLock) {
            if (!valid() || (expectedEpoch != null && expectedEpoch != queueEpoch()))
                throw IOException("Session or queue changed")
            val editor = prefs.edit().remove(LEGACY_QUEUE).putString(QUEUE, blob)
            if (fields != null) editor.putStringSet("fields", fields)
            if (capturedAt != null) editor.putLong("lastCapture", capturedAt)
            if (acknowledgedAt != null) editor.putLong("lastReportAck", acknowledgedAt)
            if (!editor.commit()) throw IOException("Queue write failed")
        }
    }
    internal fun pendingStats(device:String): JSONObject? = synchronized(sessionLock) {
        if (!valid()) return@synchronized null
        val blob=prefs.getString(STATS_PENDING,null) ?: return@synchronized null
        val value=JSONObject(queueCipher.open(blob))
        val sample=value.getJSONObject("sample")
        if(value.optString("device")==device && SyncPolicy.keepStats(sample.optLong("measured",-1),System.currentTimeMillis())) sample
        else {
            if(!prefs.edit().remove(STATS_PENDING).commit())throw IOException("Pending stats write failed")
            null
        }
    }
    internal fun savePendingStats(device:String,sample:JSONObject,stopped:()->Boolean):Boolean =
        updateIfActive(requireStats=true,stopped=stopped) {
            it.putString(STATS_PENDING,queueCipher.seal(JSONObject().put("device",device).put("sample",sample).toString()))
        }

    internal fun clearPendingStats()=synchronized(sessionLock) {
        if(valid()&&prefs.contains(STATS_PENDING)&&!prefs.edit().remove(STATS_PENDING).commit())throw IOException("Pending stats write failed")
    }

    fun request(path:String, data:JSONObject?=null,key:String?=null,httpMethod:String?=null):String {
        if(token!=null&&!valid())throw IOException("Session changed")
        if(host!=PUBLIC){
            val uri=URI(host)
            require(BuildConfig.DEBUG && uri.scheme=="http" && host=="http://"+uri.rawAuthority && uri.userInfo==null &&
                uri.host.matches(Regex("""(?:10|127|192\.168|172\.(?:1[6-9]|2\d|3[01]))\.[0-9.]+""")) &&
                InetAddress.getByName(uri.host).let { it.isSiteLocalAddress || it.isLoopbackAddress })
        }
        val con=URL("$host/api/v1/$path").openConnection() as HttpURLConnection
        try{
            con.connectTimeout=10000;con.readTimeout=15000;con.instanceFollowRedirects=false
            con.setRequestProperty("X-CrossBat","1")
            token?.let{con.setRequestProperty("Authorization","Bearer $it")}
            if(key!=null){
                con.setRequestProperty("X-CrossBat-Client","android")
                con.setRequestProperty("X-CrossBat-Key",key)
            }
            if(data!=null){
                con.requestMethod=httpMethod?:"POST"
                con.doOutput=true
                con.setRequestProperty("Content-Type","application/json")
                con.outputStream.use{it.write(data.toString().toByteArray())}
            }
            if(data==null && httpMethod!=null)con.requestMethod=httpMethod
            if(con.responseCode !in 200..299)throw ApiError(con.responseCode)
            val result=con.inputStream.bufferedReader().use{it.readText()}
            if(token!=null&&!valid())throw IOException("Session changed")
            return result
        }finally{con.disconnect()}
    }
    @Suppress("DEPRECATION")
    private fun wifiLevel():Int?=runCatching {
        val manager=ctx.getSystemService(ConnectivityManager::class.java)
        val caps=manager.allNetworks.mapNotNull{manager.getNetworkCapabilities(it)}
            .firstOrNull{it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)}?:return@runCatching 0
        val dbm=if(Build.VERSION.SDK_INT>=29)caps.signalStrength
            else ctx.getSystemService(WifiManager::class.java).connectionInfo.rssi
        if(dbm !in -126..-1)null else if(dbm>=-60)3 else if(dbm>=-75)2 else 1
    }.getOrNull()
    private fun cellLevel():Int?=runCatching{
        if(!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) -1
        else ctx.getSystemService(TelephonyManager::class.java).signalStrength?.level?.takeIf{it in 0..4}
    }.getOrNull()
    private fun connectedState(transport:Int):Boolean? = runCatching {
        val manager=ctx.getSystemService(ConnectivityManager::class.java)
        val networks=manager.allNetworks.map { manager.getNetworkCapabilities(it) }
        if(networks.any { caps -> caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            caps.hasTransport(transport) && (transport!=NetworkCapabilities.TRANSPORT_CELLULAR ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) }) true
        else if(networks.any { it==null }) null else false
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun currentSsid():String? = runCatching {
        if(!NetworkPolicy.canAttachSsid(prefs.getBoolean("sendSsid",false),NetworkPolicy.foreground,
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED,
            connectedState(NetworkCapabilities.TRANSPORT_WIFI)==true,true)) return@runCatching null
        if(!ctx.getSystemService(LocationManager::class.java).isLocationEnabled) return@runCatching null
        val info=ctx.getSystemService(WifiManager::class.java).connectionInfo
        if(info.networkId<0 || info.supplicantState!=android.net.wifi.SupplicantState.COMPLETED) null
        else NetworkPolicy.normalizeSsid(info.ssid)
    }.getOrNull()

    // Only transport states are queued. SSID is never retained locally,
    // and can only be attached to a fresh immediate upload in the foreground.
    private fun sanitizeNetwork(row:JSONObject, allowed:Set<String>) {
        row.optJSONObject("networkInfo")?.let { info ->
            info.remove("ssid")
            info.remove("mobileNetworks")
            if("wifi" !in allowed) info.remove("wifiConnected")
            if("cell" !in allowed) info.remove("mobileConnected")
            if(info.length()==0) row.remove("networkInfo")
        }
    }

    fun sample():JSONObject {
        val i=ctx.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?:throw IOException("Battery state unavailable")
        fun extra(name:String)=i.getIntExtra(name,-1)
        val scale=extra(BatteryManager.EXTRA_SCALE)
        val n=extra(BatteryManager.EXTRA_LEVEL)
        val status=when(extra(BatteryManager.EXTRA_STATUS)){
            2->"charging";3->"discharging";4->"not_charging";5->"full";else->"unknown"
        }
        val fields=prefs.getStringSet("fields",null)?:setOf("level","status","plugged","temperatureC")
        return JSONObject().put("eventId",UUID.randomUUID().toString()).put("measuredAt",Instant.now().toString()).apply{
            if("level" in fields)put("level",if(scale>0 && n in 0..scale)(n.toLong()*100/scale).toInt() else JSONObject.NULL)
            if("status" in fields)put("status",status)
            if("plugged" in fields)put("plugged",if(i.hasExtra(BatteryManager.EXTRA_PLUGGED))extra(BatteryManager.EXTRA_PLUGGED)>0 else JSONObject.NULL)
            if("temperatureC" in fields){
                val temp=extra(BatteryManager.EXTRA_TEMPERATURE)/10.0
                put("temperatureC",if(i.hasExtra(BatteryManager.EXTRA_TEMPERATURE)&&temp in -100.0..200.0)temp else JSONObject.NULL)
            }
            if("wifi" in fields)put("wifi",wifiLevel()?:JSONObject.NULL)
            if("cell" in fields)put("cell",cellLevel()?:JSONObject.NULL)
            val network=JSONObject()
            if("wifi" in fields)network.put("wifiConnected",connectedState(NetworkCapabilities.TRANSPORT_WIFI)?:JSONObject.NULL)
            if("cell" in fields)network.put("mobileConnected",connectedState(NetworkCapabilities.TRANSPORT_CELLULAR)?:JSONObject.NULL)
            if(network.length()>0)put("networkInfo",network)
        }
    }
    fun schedule(){
        runCatching{FcmTransport.schedule(ctx)}
        val wm=WorkManager.getInstance(ctx)
        val enabled=prefs.getBoolean("sync",false)
        if(enabled)wm.enqueueUniquePeriodicWork("battery",ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWork>(15,TimeUnit.MINUTES).setInitialDelay(15,TimeUnit.MINUTES).build())
        else {
            wm.cancelUniqueWork("battery")
            wm.cancelUniqueWork(SyncWork.DRAIN_NAME)
        }
        if(enabled&&prefs.contains(QUEUE))scheduleDrain()
        if(valid()&&!enabled&&prefs.getBoolean(AutomationNotifications.ENABLED,false))
            wm.enqueueUniquePeriodicWork(AutomationNotifications.WORK,ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<AutomationNotificationWork>(15,TimeUnit.MINUTES)
                    .setConstraints(connected()).build())
        else wm.cancelUniqueWork(AutomationNotifications.WORK)
        if(enabled&&prefs.getBoolean("stats",false))wm.enqueueUniquePeriodicWork("stats",ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<StatsWork>(24,TimeUnit.HOURS).setConstraints(connected()).build())
        else {
            wm.cancelUniqueWork("stats")
            wm.cancelUniqueWork(StatsWork.MANUAL_NAME)
            clearPendingStats()
        }
    }
    fun syncStatsNow(device:String){
        val generation=statsGeneration()?:return
        if(!prefs.getBoolean("sync",false)||!prefs.getBoolean("stats",false))return
        val request=OneTimeWorkRequestBuilder<StatsWork>()
            .setInputData(workDataOf("manual" to true,"generation" to generation,"device" to device))
            .setConstraints(connected()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(StatsWork.MANUAL_NAME,ExistingWorkPolicy.KEEP,request)
    }
    private fun connected()=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    internal fun scheduleDrain(){
        val generation=statsGeneration()?:return
        if(!prefs.getBoolean("sync",false))return
        WorkManager.getInstance(ctx).enqueueUniqueWork(SyncWork.DRAIN_NAME,ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWork>().setConstraints(connected())
                .setInputData(workDataOf("drain" to true,"generation" to generation))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build())
    }

    // Retry existing data first; do not create a new measurement on every
    // WorkManager backoff. A manual refresh still explicitly captures one.
    fun send(retry:Boolean=false, stopped:()->Boolean={false}, drainOnly:Boolean=false, dueOnly:Boolean=false):Boolean {
        try {
            val pending=sendBatch(retry,stopped,drainOnly,dueOnly)
            if(pending&&!drainOnly&&!stopped())scheduleDrain()
            return pending
        } catch(e:IOException){
            if(!drainOnly&&!stopped()&&(e !is ApiError||SyncPolicy.retryable(e.status)))scheduleDrain()
            throw e
        }
    }
    private fun sendBatch(retry:Boolean, stopped:()->Boolean, drainOnly:Boolean,dueOnly:Boolean):Boolean=synchronized(lock){
        val epoch=queueEpoch()
        fun active()=valid()&&queueEpoch()==epoch&&prefs.getBoolean("sync",false)&&!stopped()
        if(!active())return@synchronized false
        val now=System.currentTimeMillis()
        val queue=readQueue()
        val permitted=prefs.getStringSet("fields",null)?:emptySet()
        for(index in 0 until queue.length()) queue.optJSONObject(index)?.let{sanitizeNetwork(it,permitted)}
        for(index in queue.length()-1 downTo 0){
            val time=queue.optJSONObject(index)?.optString("measuredAt")
            if(!SyncPolicy.keep(time,now))queue.remove(index)
        }
        val newest=queue.optJSONObject(queue.length()-1)?.optString("measuredAt")
        val captured=!drainOnly && (!dueOnly || SyncPolicy.captureDue(prefs.getLong("lastCapture",0),now)) && SyncPolicy.capture(retry,newest,now)
        var freshEvent:String?=null
        if(captured) {
            val row=sample()
            freshEvent=row.optString("eventId")
            queue.put(row)
        }
        while(queue.length()>SyncPolicy.MAX_QUEUE)queue.remove(0)
        if(!active())return@synchronized false
        writeQueue(queue,expectedEpoch=epoch,capturedAt=now.takeIf { captured })
        if(queue.length()==0)return@synchronized false
        val network=ctx.getSystemService(ConnectivityManager::class.java)
        if(network.activeNetwork==null)throw IOException("No active network")
        val me=JSONObject(request("me"))
        if(!active())return@synchronized false
        if(me.isNull("device")){
            // A revoked/deleted device cannot receive this queue.
            synchronized(sessionLock){
                if(active()){
                    resetQueue()
                    prefs.edit().putBoolean("sync",false).putBoolean("stats",false).apply()
                    schedule()
                }
            }
            return@synchronized false
        }
        val saved=me.getJSONArray("fields")
        val allowed=List(saved.length()){saved.getString(it)}.toSet()
        if(allowed!=prefs.getStringSet("fields",null)){
            if(captured)queue.remove(queue.length()-1)
            for(index in queue.length()-1 downTo 0){
                val row=queue.getJSONObject(index)
                row.keys().asSequence().toList().filter{it !in allowed && it!="eventId" && it!="measuredAt" && it!="networkInfo"}.forEach{row.remove(it)}
                sanitizeNetwork(row,allowed)
                if(allowed.none{row.has(it)})queue.remove(index)
                else if("level" in allowed&&!row.has("level"))row.put("level",JSONObject.NULL)
            }
            if(!active())return@synchronized false
            writeQueue(queue,allowed,epoch)
            if(captured){
                val row=sample()
                freshEvent=row.optString("eventId")
                queue.put(row)
                if(!active())return@synchronized false
                writeQueue(queue,expectedEpoch=epoch)
            }
        }
        // Limit reconnect bursts, just as the Windows uploader does. Persist
        // after each acknowledgement, retaining event IDs of unsent reports.
        repeat(SyncPolicy.MAX_BATCH){
            if(queue.length()==0||!active())return@synchronized false
            var acknowledgedAt:Long?=null
            try {
                val outgoing=JSONObject(queue.getJSONObject(0).toString())
                sanitizeNetwork(outgoing,allowed)
                val info=outgoing.optJSONObject("networkInfo")
                if("wifi" in allowed && freshEvent==outgoing.optString("eventId") &&
                    System.currentTimeMillis()-now in 0..30_000L && info?.optBoolean("wifiConnected")==true &&
                    active()) {
                    currentSsid()?.let { ssid ->
                        if(prefs.getBoolean("sendSsid",false) && NetworkPolicy.foreground && active())
                            info.put("ssid",ssid)
                    }
                }
                if(info!=null && freshEvent==outgoing.optString("eventId") &&
                    System.currentTimeMillis()-now in 0..30_000L && active() &&
                    MobileNetworkPolicy.enabled(NetworkPolicy.fieldSelected(allowed,"cell"),
                        prefs.getBoolean("sendMobileDetails",false),MobileNetworkReader.permitted(ctx),NetworkPolicy.foreground)) {
                    MobileNetworkReader.read(ctx)?.let{networks->
                        if(active() && MobileNetworkPolicy.enabled(NetworkPolicy.fieldSelected(allowed,"cell"),
                            prefs.getBoolean("sendMobileDetails",false),MobileNetworkReader.permitted(ctx),NetworkPolicy.foreground))
                            info.put("mobileNetworks",networks)
                    }
                }
                if(freshEvent==outgoing.optString("eventId") &&
                    System.currentTimeMillis()-now in 0..30_000L && active()){
                    val deviceInfo=JSONObject().put("platform","android")
                    NetworkPolicy.metadataValue(Build.MANUFACTURER)?.let{deviceInfo.put("manufacturer",it)}
                    NetworkPolicy.metadataValue(Build.MODEL)?.let{deviceInfo.put("model",it)}
                    NetworkPolicy.metadataValue(Build.VERSION.RELEASE,64)?.let{deviceInfo.put("osVersion",it)}
                    outgoing.put("deviceInfo",deviceInfo)
                }
                request("reports",outgoing)
                acknowledgedAt=System.currentTimeMillis()
            } catch (error: ApiError) {
                // A bad measurement must not permanently block every later
                // sample. Recheck server fields before discarding: a device
                // or field change in flight is a conflict, not corrupt data.
                if (!SyncPolicy.invalidMeasurement(error.status)) throw error
                if (!active()) return@synchronized false
                val latest=JSONObject(request("me"))
                val fields=latest.getJSONArray("fields")
                val latestFields=List(fields.length()){fields.getString(it)}.toSet()
                if (!SyncPolicy.sameTarget(me.optString("device"), allowed, latest.optString("device"), latestFields))
                    throw ApiError(409)
                if (!active()) return@synchronized false
            }
            queue.remove(0)
            if(!valid()||queueEpoch()!=epoch)return@synchronized false
            writeQueue(queue,expectedEpoch=epoch,acknowledgedAt=acknowledgedAt)
        }
        queue.length()>0 && active()
    }
}
private val lock=Any()
class SyncWork(ctx:Context,params:WorkerParameters):Worker(ctx,params){
    companion object { const val DRAIN_NAME="battery-drain" }
    override fun doWork():Result {
        val drain=inputData.getBoolean("drain",false)
        var api:Api?=null
        return try {
            api=Api.current(applicationContext)
            if(drain && (api==null || !SyncPolicy.sameGeneration(inputData.getString("generation"),api.statsGeneration())))return Result.success()
            val pending=try {
                api?.send(retry=runAttemptCount>0,stopped={isStopped},drainOnly=drain)==true
            } finally {
                // Fetch newly generated threshold events after ordinary uploads.
                // Drain workers do not introduce an additional poll cadence.
                if(!drain){
                    api?.let{AutomationNotifications.poll(it){isStopped}}
                    runCatching{FcmTransport.schedule(applicationContext)}
                }
            }
            if(drain&&pending)Result.retry() else Result.success()
        } catch(e:ApiError) {
            if(e.status==401) {
                // Includes deleted accounts; generation check inside logout
                // ensures a late 401 cannot erase a replacement account.
                try { api?.logout(); Result.success() } catch(e:IOException){Result.retry()}
            } else if(SyncPolicy.retryable(e.status)){if(drain)Result.retry() else Result.success()} else Result.failure()
        } catch(e:IOException){if(drain||api==null)Result.retry() else Result.success()}
          catch(e:org.json.JSONException){Result.failure()}
          catch(e:java.security.GeneralSecurityException){Result.failure()}
          catch(e:IllegalArgumentException){Result.failure()}
    }
}
