package net.ogatomo.crossbat

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject

internal object AutomationNotifications {
    const val ENABLED="automationNotifications"
    const val EPOCH="automationNotificationEpoch"
    const val CURSOR="automationNotificationAfter"
    const val RECENT="automationNotificationRecent"
    const val WORK="automation-notifications"
    private const val CHANNEL="battery-automation"
    private val pollLock=Any()
    private var lastEpoch:String?=null
    private var lastAttempt:Long=0

    fun canPost(ctx:Context):Boolean {
        if(Build.VERSION.SDK_INT>=33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false
        val nm=ctx.getSystemService(NotificationManager::class.java)
        return nm.areNotificationsEnabled() &&
            nm.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    }

    fun prepareChannel(ctx:Context){
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL,"バッテリー残量通知",NotificationManager.IMPORTANCE_DEFAULT).apply{
                description="CrossBatで設定したオートメーションの通知"
                lockscreenVisibility=Notification.VISIBILITY_PRIVATE
            }
        )
    }

    fun cancel(ctx:Context){
        val nm=ctx.getSystemService(NotificationManager::class.java)
        nm.activeNotifications.filter{it.tag?.startsWith("automation:")==true}
            .forEach{nm.cancel(it.tag,it.id)}
    }

    fun post(ctx:Context,event:AutomationEvent){
        prepareChannel(ctx)
        val target=Intent(ctx,MainActivity::class.java).apply{
            flags=Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val launch=PendingIntent.getActivity(ctx,0,target,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val lockscreen=Notification.Builder(ctx,CHANNEL).setSmallIcon(R.drawable.ic_battery_alert)
            .setContentTitle("CrossBat").setContentText("バッテリー残量通知").build()
        val detail=if(event.kind=="test") "【テスト通知】通知の受信を確認できました。" else event.deviceName+"："+when(event.kind){
            "connected" -> "充電器に接続されました"
            "disconnected" -> "充電器から取り外されました"
            "full" -> "満充電になりました"
            else -> "残量 ${event.level}%（設定 ${event.threshold}%）"
        }
        val notification=Notification.Builder(ctx,CHANNEL).setSmallIcon(R.drawable.ic_battery_alert)
            .setContentTitle("CrossBat").setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(detail)).setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(lockscreen)
            .setContentIntent(launch).setAutoCancel(true).setOnlyAlertOnce(true)
            .setWhen(event.created).setShowWhen(true).build()
        // Re-delivery of the same event updates a stable notification instead
        // of creating another one. No token or device ID in the intent.
        ctx.getSystemService(NotificationManager::class.java).notify("automation:"+event.id,1,notification)
    }

    private fun JSONObject.exactInt(key:String):Int {
        val n=get(key)
        require(n is Int || n is Long)
        return (n as Number).toLong().also{require(it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())}.toInt()
    }

    private fun JSONObject.exactLong(key:String):Long {
        val n=get(key)
        require(n is Int || n is Long)
        return (n as Number).toLong()
    }

    // Optional subsystem: an offline network or old server must not break
    // measurements, login, account deletion, or other data synchronization.
    fun poll(api:Api,immediate:Boolean=false,stopped:()->Boolean={false})=synchronized(pollLock){
        try {
            val snapshot=api.notificationSnapshot(stopped)?:return@synchronized
            val now=SystemClock.elapsedRealtime()
            if(!immediate && snapshot.epoch==lastEpoch && now-lastAttempt in 0 until NotificationPolicy.MIN_REFRESH_MS)return@synchronized
            lastEpoch=snapshot.epoch
            lastAttempt=now
            val after=snapshot.after?.toString()?:"now"
            val json=JSONObject(api.request("automation-events?after=$after&channel=android&v=3"))
            val raw=json.getJSONArray("events")
            require(raw.length()<=NotificationPolicy.MAX_PAGE)
            val events=List(raw.length()){index->
                val event=raw.getJSONObject(index)
                AutomationEvent(event.getString("id"),event.getString("device"),NotificationPolicy.safeDeviceName(event.getString("deviceName")),
                    if(event.isNull("level")) -1 else event.exactInt("level"),event.exactInt("threshold"),event.exactLong("created"),event.optString("kind","low"))
            }
            val nextAfter=json.exactLong("nextAfter")
            if(NotificationPolicy.validPage(snapshot.after,nextAfter,events))
                api.applyNotificationPage(snapshot,events,nextAfter,stopped)
        } catch(_:Exception) {
            // Retain the cursor. The next normal sync will retry. No raw event,
            // session, URL, name or credential is sent to logs.
        }
    }
}

// Used only if measurement synchronization is paused. If it is active,
// SyncWork fetches events within its existing schedule.
class AutomationNotificationWork(ctx:Context,params:WorkerParameters):Worker(ctx,params){
    override fun doWork():Result {
        try {
            val api=Api.current(applicationContext)?:return Result.success()
            if(!api.prefs.getBoolean("sync",false))AutomationNotifications.poll(api){isStopped}
            runCatching{FcmTransport.schedule(applicationContext)}
        } catch(_:Exception) {}
        return Result.success()
    }
}
