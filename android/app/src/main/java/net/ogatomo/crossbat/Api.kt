package net.ogatomo.crossbat

import android.content.*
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
private val sessionLock = Any()

private fun localKey(alias: String, create: Boolean): java.security.Key {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    store.getKey(alias, null)?.let { return it }
    if (!create) throw InvalidKeyException("Missing local key")
    return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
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
    companion object {
        fun current(ctx: Context): Api? = synchronized(sessionLock) {
            val prefs = ctx.getSharedPreferences("session", 0)
            val blob = prefs.getString("credential", null) ?: return null
            val parts = LocalCipher(localKey("crossbat", false)).open(blob).split('\n')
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
    }

    fun logout() = synchronized(sessionLock) {
        if (valid()) prefs.edit().clear().commit()
    }

    fun resetQueue() = synchronized(sessionLock) {
        if (valid()) prefs.edit().remove(LEGACY_QUEUE).remove(QUEUE)
            .putString(QUEUE_EPOCH, UUID.randomUUID().toString()).apply()
    }

    private val queueCipher by lazy {
        LocalCipher(localKey(QUEUE_KEY, !prefs.contains(QUEUE)), "CrossBat/queue/v1/"+checkNotNull(generation))
    }

    private fun readQueue(): JSONArray {
        val blob = prefs.getString(QUEUE, null) ?: return JSONArray()
        return JSONArray(queueCipher.open(blob))
    }

    private fun queueEpoch() = prefs.getString(QUEUE_EPOCH, "") ?: ""

    private fun writeQueue(queue: JSONArray, fields: Set<String>? = null, expectedEpoch: String? = null) {
        val blob = if (queue.length() == 0) null else queueCipher.seal(queue.toString())
        synchronized(sessionLock) {
            if (!valid() || (expectedEpoch != null && expectedEpoch != queueEpoch()))
                throw IOException("Session or queue changed")
            val editor = prefs.edit().remove(LEGACY_QUEUE).putString(QUEUE, blob)
            if (fields != null) editor.putStringSet("fields", fields)
            if (!editor.commit()) throw IOException("Queue write failed")
        }
    }
    fun request(path:String, data:JSONObject?=null,key:String?=null):String {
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
                con.requestMethod="POST"
                con.doOutput=true
                con.setRequestProperty("Content-Type","application/json")
                con.outputStream.use{it.write(data.toString().toByteArray())}
            }
            if(con.responseCode !in 200..299)throw ApiError(con.responseCode)
            return con.inputStream.bufferedReader().use{it.readText()}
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
    fun sample():JSONObject {
        val i=ctx.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))?:error("battery")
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
        }
    }
    fun schedule(){
        val wm=WorkManager.getInstance(ctx)
        val enabled=prefs.getBoolean("sync",false)
        if(enabled)wm.enqueueUniquePeriodicWork("battery",ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWork>(15,TimeUnit.MINUTES).setInitialDelay(15,TimeUnit.MINUTES).build())
        else wm.cancelUniqueWork("battery")
        if(enabled&&prefs.getBoolean("stats",false))wm.enqueueUniquePeriodicWork("stats",ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<StatsWork>(24,TimeUnit.HOURS).build())
        else wm.cancelUniqueWork("stats")
    }
    // Retry existing data first; do not create a new measurement on every
    // WorkManager backoff. A manual refresh still explicitly captures one.
    fun send(retry:Boolean=false, stopped:()->Boolean={false})=synchronized(lock){
        val epoch=queueEpoch()
        fun active()=valid()&&queueEpoch()==epoch&&prefs.getBoolean("sync",false)&&!stopped()
        if(!active())return@synchronized
        val now=System.currentTimeMillis()
        val queue=readQueue()
        for(index in queue.length()-1 downTo 0){
            val time=queue.optJSONObject(index)?.optString("measuredAt")
            if(!SyncPolicy.keep(time,now))queue.remove(index)
        }
        val newest=queue.optJSONObject(queue.length()-1)?.optString("measuredAt")
        val captured=SyncPolicy.capture(retry,newest,now)
        if(captured)queue.put(sample())
        while(queue.length()>SyncPolicy.MAX_QUEUE)queue.remove(0)
        if(!active())return@synchronized
        writeQueue(queue,expectedEpoch=epoch)
        val me=JSONObject(request("me"))
        if(!active())return@synchronized
        if(me.isNull("device")){
            // A revoked/deleted device cannot receive this queue.
            synchronized(sessionLock){
                if(active()){
                    resetQueue()
                    prefs.edit().putBoolean("sync",false).putBoolean("stats",false).apply()
                }
            }
            return@synchronized
        }
        val saved=me.getJSONArray("fields")
        val allowed=List(saved.length()){saved.getString(it)}.toSet()
        if(allowed!=prefs.getStringSet("fields",null)){
            if(captured)queue.remove(queue.length()-1)
            for(index in queue.length()-1 downTo 0){
                val row=queue.getJSONObject(index)
                row.keys().asSequence().toList().filter{it !in allowed && it!="eventId" && it!="measuredAt"}.forEach{row.remove(it)}
                if(allowed.none{row.has(it)})queue.remove(index)
                else if("level" in allowed&&!row.has("level"))row.put("level",JSONObject.NULL)
            }
            if(!active())return@synchronized
            writeQueue(queue,allowed,epoch)
            if(captured){
                queue.put(sample())
                if(!active())return@synchronized
                writeQueue(queue,expectedEpoch=epoch)
            }
        }
        // Limit reconnect bursts, just as the Windows uploader does. Persist
        // after each acknowledgement, retaining event IDs of unsent reports.
        repeat(SyncPolicy.MAX_BATCH){
            if(queue.length()==0||!active())return@synchronized
            request("reports",queue.getJSONObject(0))
            queue.remove(0)
            if(!valid()||queueEpoch()!=epoch)return@synchronized
            writeQueue(queue,expectedEpoch=epoch)
        }
    }
}
private val lock=Any()
class SyncWork(ctx:Context,params:WorkerParameters):Worker(ctx,params){
    override fun doWork():Result = try {
        Api.current(applicationContext)?.send(retry=runAttemptCount>0,stopped={isStopped})
        Result.success()
    }catch(e:ApiError){
        if(SyncPolicy.retryable(e.status))Result.retry() else Result.failure()
    }catch(e:IOException){Result.retry()}
    catch(e:java.security.GeneralSecurityException){Result.failure()}
    catch(e:IllegalArgumentException){Result.failure()}
}
