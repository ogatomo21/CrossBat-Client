package net.ogatomo.crossbat

import android.content.Context
import android.os.Build
import androidx.work.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal object FcmTransport {
    const val available=true
    private const val REGISTRATION_WORK="crossbat-fcm-registration"
    private const val WAKE_WORK="crossbat-fcm-wake"
    private const val STATE="fcm-state"
    private const val HAD_TOKEN="hadToken"
    private const val DIRTY="dirty"
    private const val GENERATION="registeredGeneration"
    private const val LAST="registeredAt"
    private val lock=Any()
    private val stateLock=Any()

    private fun state(ctx:Context)=ctx.getSharedPreferences(STATE,Context.MODE_PRIVATE)
    private fun api(ctx:Context)=runCatching{Api.current(ctx)}.getOrNull()?.takeIf{it.host==PUBLIC&&it.valid()}
    private fun constraints()=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(ctx:Context){
        val pref=state(ctx)
        // Scheduling runs on UI paths as well: inspect only local flags here.
        // The worker decrypts and validates the session before any network access.
        val session=ctx.getSharedPreferences("session",Context.MODE_PRIVATE)
        val enabled=session.getBoolean(AutomationNotifications.ENABLED,false) &&
            session.getString("generation",null)!=null && AutomationNotifications.canPost(ctx)
        if(!enabled&&!pref.getBoolean(HAD_TOKEN,false))return
        if(enabled&&!FcmWakePolicy.renewalNeeded(pref.getString(GENERATION,null),session.getString("generation",null),
                pref.getLong(LAST,0),System.currentTimeMillis(),pref.getBoolean(DIRTY,false)))return
        val task=OneTimeWorkRequestBuilder<FcmRegistrationWork>()
            .setConstraints(constraints()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(REGISTRATION_WORK,ExistingWorkPolicy.KEEP,task)
    }

    fun tokenChanged(ctx:Context){
        // Never log or store the registration token. Firebase owns its cache.
        synchronized(stateLock){
            val prefs=state(ctx)
            prefs.edit().putBoolean(HAD_TOKEN,true).putBoolean(DIRTY,true)
                .putLong("tokenRevision",prefs.getLong("tokenRevision",0)+1).commit()
        }
        schedule(ctx)
    }

    fun wake(ctx:Context,data:Map<String,String>){
        if(!FcmWakePolicy.validWake(data))return
        val session=api(ctx)
        val snapshot=session?.notificationSnapshot{false}
        if(session==null||snapshot==null){schedule(ctx);return}
        val generation=session.statsGeneration()?:return
        val request=OneTimeWorkRequestBuilder<FcmWakeWork>()
            .setInputData(workDataOf("generation" to generation,"epoch" to snapshot.epoch))
            .setConstraints(constraints())
        // Pre-Android 12 expedited WorkManager needs a foreground notification.
        // Use the ordinary scheduler on those devices instead.
        if(Build.VERSION.SDK_INT>=31)request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(ctx).enqueueUniqueWork(WAKE_WORK,ExistingWorkPolicy.KEEP,request.build())
    }

    fun reconcile(ctx:Context,stopped:()->Boolean):Boolean=synchronized(lock){
        val prefs=state(ctx)
        val session=api(ctx)
        val snapshot=session?.notificationSnapshot(stopped)
        if(snapshot==null){
            if(!prefs.getBoolean(HAD_TOKEN,false))return@synchronized true
            // Best effort revoke the scoped server row before invalidating the
            // device token. Session deletion/expiry also removes the server route.
            if(session!=null && session.valid())runCatching{session.request("fcm/registration",httpMethod="DELETE")}
            if(stopped())return@synchronized false
            return@synchronized try{
                Tasks.await(FirebaseMessaging.getInstance().deleteToken(),15,TimeUnit.SECONDS)
                prefs.edit().clear().commit()
            }catch(_:Exception){false}
        }
        val current=session?:return@synchronized true
        val generation=current.statsGeneration()?:return@synchronized true
        if(!FcmWakePolicy.renewalNeeded(prefs.getString(GENERATION,null),generation,prefs.getLong(LAST,0),
                System.currentTimeMillis(),prefs.getBoolean(DIRTY,false)))return@synchronized true
        try{
            // Do not request a Google registration token until CrossBat's server
            // confirms FCM support. An older/offline server leaves polling active.
            val config=JSONObject(current.request("fcm/config"))
            if(!config.optBoolean("enabled",false)){
                if(prefs.getBoolean(HAD_TOKEN,false)){
                    runCatching{current.request("fcm/registration",httpMethod="DELETE")}
                    Tasks.await(FirebaseMessaging.getInstance().deleteToken(),15,TimeUnit.SECONDS)
                    prefs.edit().clear().commit()
                }else true
                return@synchronized true
            }
            if(current.notificationSnapshot(stopped)?.epoch!=snapshot.epoch)return@synchronized true
            // The initial cursor is established first, so a wake cannot silently
            // bootstrap past events intended for a previously opted-in account.
            if(snapshot.after==null)AutomationNotifications.poll(current,immediate=true,stopped=stopped)
            if(current.notificationSnapshot(stopped)?.after==null)return@synchronized false
            if(current.notificationSnapshot(stopped)?.epoch!=snapshot.epoch)return@synchronized true
            val messaging=FirebaseMessaging.getInstance()
            messaging.isAutoInitEnabled=false
            val token=Tasks.await(messaging.token,15,TimeUnit.SECONDS)
            if(token.isBlank()||token.length>4096)return@synchronized false
            val revision=synchronized(stateLock){
                prefs.edit().putBoolean(HAD_TOKEN,true).commit()
                prefs.getLong("tokenRevision",0)
            }
            if(current.notificationSnapshot(stopped)?.epoch!=snapshot.epoch)return@synchronized false
            current.request("fcm/registration",JSONObject().put("token",token),httpMethod="PUT")
            if(current.notificationSnapshot(stopped)?.epoch!=snapshot.epoch){
                // Consent may have been withdrawn while HTTP was in flight.
                runCatching{current.request("fcm/registration",httpMethod="DELETE")}
                return@synchronized false
            }
            synchronized(stateLock){
                prefs.edit().putString(GENERATION,generation).putLong(LAST,System.currentTimeMillis())
                    .putBoolean(DIRTY,prefs.getLong("tokenRevision",0)!=revision).commit()
            }
        }catch(e:ApiError){
            // A not-yet-supported server or a viewer-only session is not a
            // measurement or login error; the periodic poll remains available.
            if(e.status in setOf(400,401,403,404,405,409,503)){
                if(prefs.getBoolean(HAD_TOKEN,false)){
                    runCatching{Tasks.await(FirebaseMessaging.getInstance().deleteToken(),15,TimeUnit.SECONDS)}
                    prefs.edit().remove(GENERATION).remove(LAST).putBoolean(DIRTY,true).commit()
                }
                return@synchronized e.status!=409
            }
            false
        }catch(_:Exception){false}
    }
}

class FcmRegistrationWork(ctx:Context,params:WorkerParameters):Worker(ctx,params){
    override fun doWork():Result = if(FcmTransport.reconcile(applicationContext){isStopped} || runAttemptCount>=4)
        Result.success() else Result.retry()
}

class FcmWakeWork(ctx:Context,params:WorkerParameters):Worker(ctx,params){
    override fun doWork():Result{
        try{
            val api=Api.current(applicationContext)?:return Result.success()
            if(api.host!=PUBLIC || api.statsGeneration()!=inputData.getString("generation") ||
                api.notificationSnapshot{isStopped}?.epoch!=inputData.getString("epoch"))return Result.success()
            AutomationNotifications.poll(api,immediate=true,stopped={isStopped})
        }catch(_:Exception){}
        return Result.success()
    }
}

class CrossBatMessagingService:FirebaseMessagingService(){
    override fun onNewToken(token:String){FcmTransport.tokenChanged(applicationContext)}
    override fun onMessageReceived(message:RemoteMessage){
        // Payload is only an opaque wake hint: never render it directly.
        if(message.notification==null)FcmTransport.wake(applicationContext,message.data)
    }
}
