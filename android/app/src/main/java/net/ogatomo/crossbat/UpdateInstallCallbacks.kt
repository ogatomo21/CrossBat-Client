package net.ogatomo.crossbat

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.UUID

internal object UpdateInstallPolicy {
    private const val CONFIRM_INSTALL="android.content.pm.action.CONFIRM_INSTALL"
    private const val CONFIRM_PERMISSIONS="android.content.pm.action.CONFIRM_PERMISSIONS"
    // Android 9's AOSP PackageInstallerSession uses CONFIRM_PERMISSIONS; Android 10+ uses CONFIRM_INSTALL.
    fun confirmationAction(api:Int)=if(api==28)CONFIRM_PERMISSIONS else CONFIRM_INSTALL
    const val CALLBACK_ACTION="net.ogatomo.crossbat.UPDATE_INSTALL_STATUS"

    fun callbackMatches(id:Int,nonce:String,receivedId:Int,uriId:String?,uriNonce:String?,packageName:String?,ownPackage:String):Boolean =
        id>=0 && nonce.isNotBlank() && receivedId==id && uriId==id.toString() && uriNonce==nonce &&
            (packageName==null || packageName==ownPackage)

    fun confirmationMatches(api:Int,id:Int,receivedId:Int,action:String?,pkg:String?,componentPackage:String?):Boolean =
        id>=0 && receivedId==id && action==confirmationAction(api) &&
            !(pkg.isNullOrBlank() && componentPackage.isNullOrBlank()) &&
            (pkg==null || componentPackage==null || pkg==componentPackage)
}

internal enum class UpdateInstallState { IDLE, WAITING, READY, OPENED, SUCCESS, FAILED, CANCELLED }

internal object UpdateInstallCallbacks {
    private val changes=MutableStateFlow(0L)
    val revision=changes.asStateFlow()
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("crossbat-update-session",Context.MODE_PRIVATE)
    private fun notifyChanged(){changes.value=changes.value+1}
    private fun owned(ctx:Context,id:Int):Boolean {
        if(id<0)return false
        val info=ctx.packageManager.packageInstaller.getSessionInfo(id)?:return false
        return info.installerPackageName==ctx.packageName && info.appPackageName==ctx.packageName
    }
    @Synchronized fun status(ctx:Context):UpdateInstallState {
        val p=prefs(ctx)
        val state=runCatching{UpdateInstallState.valueOf(p.getString("state","IDLE")?:"IDLE")}.getOrDefault(UpdateInstallState.IDLE)
        if(state in listOf(UpdateInstallState.WAITING,UpdateInstallState.READY,UpdateInstallState.OPENED)){
            if(BuildConfig.VERSION_CODE.toLong()>=p.getLong("version",Long.MAX_VALUE)){
                finish(ctx,UpdateInstallState.SUCCESS);return UpdateInstallState.SUCCESS
            }
            if(!owned(ctx,p.getInt("session",-1))){
                finish(ctx,UpdateInstallState.FAILED);return UpdateInstallState.FAILED
            }
        }
        return state
    }

    @Synchronized fun requireNoActiveSession(ctx:Context){
        if(status(ctx) in listOf(UpdateInstallState.WAITING,UpdateInstallState.READY,UpdateInstallState.OPENED))
            throw IOException("An update session is already active")
        // Recover only our own unfinished self-update sessions after process death while staging.
        val installer=ctx.packageManager.packageInstaller
        installer.mySessions.filter { it.appPackageName==ctx.packageName }.forEach{
            installer.abandonSession(it.sessionId)
        }
    }

    @Synchronized fun register(ctx:Context,id:Int,version:Long):PendingIntent {
        val nonce=UUID.randomUUID().toString()
        if(!prefs(ctx).edit().clear().putInt("session",id).putString("nonce",nonce)
                .putLong("version",version).putString("state",UpdateInstallState.WAITING.name).commit())
            throw IOException("Cannot save installer session")
        val callback=Intent(ctx,UpdateInstallReceiver::class.java).apply{
            action=UpdateInstallPolicy.CALLBACK_ACTION
            data=Uri.Builder().scheme("crossbat-update").authority("status").appendPath(id.toString()).appendPath(nonce).build()
        }
        // PackageInstaller attaches status extras; an immutable PendingIntent is invalid for
        // target SDK 35+. Explicit private receiver and unpredictable identity constrain mutation.
        val flags=if(Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else 0
        val result=PendingIntent.getBroadcast(ctx,id,callback,flags)
        notifyChanged()
        return result
    }

    private fun finish(ctx:Context,state:UpdateInstallState){
        prefs(ctx).edit().clear().putString("state",state.name).commit()
        notifyChanged()
    }

    @Synchronized fun fail(ctx:Context,id:Int) {
        if(prefs(ctx).getInt("session",-1)==id)finish(ctx,UpdateInstallState.FAILED)
    }

    @Synchronized fun cancel(ctx:Context){
        val id=prefs(ctx).getInt("session",-1)
        if(owned(ctx,id))ctx.packageManager.packageInstaller.abandonSession(id)
        finish(ctx,UpdateInstallState.CANCELLED)
    }

    @Synchronized fun receive(ctx:Context,result:Intent){
        if(result.action!=UpdateInstallPolicy.CALLBACK_ACTION)return
        val uri=result.data?:return
        if(uri.scheme!="crossbat-update"||uri.authority!="status"||uri.pathSegments.size!=2)return
        val p=prefs(ctx)
        val id=p.getInt("session",-1)
        val nonce=p.getString("nonce",null)?:return
        val receivedId=result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1)
        if(!UpdateInstallPolicy.callbackMatches(id,nonce,receivedId,uri.pathSegments[0],uri.pathSegments[1],
                result.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME),ctx.packageName))return
        when(result.getIntExtra(PackageInstaller.EXTRA_STATUS,Int.MIN_VALUE)){
            PackageInstaller.STATUS_PENDING_USER_ACTION->{
                if(!owned(ctx,id))return
                @Suppress("DEPRECATION")
                val confirmation=if(Build.VERSION.SDK_INT>=33)result.getParcelableExtra(Intent.EXTRA_INTENT,Intent::class.java)
                    else result.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                val pkg=confirmation?.`package`
                val component=confirmation?.component
                val session=confirmation?.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1)?:-1
                if(confirmation==null || !UpdateInstallPolicy.confirmationMatches(Build.VERSION.SDK_INT,id,session,confirmation.action,pkg,component?.packageName)){
                    runCatching{ctx.packageManager.packageInstaller.abandonSession(id)}
                    finish(ctx,UpdateInstallState.FAILED);return
                }
                val trusted=resolveConfirmation(ctx,pkg?:component!!.packageName,component?.className)
                if(trusted==null){
                    runCatching{ctx.packageManager.packageInstaller.abandonSession(id)}
                    finish(ctx,UpdateInstallState.FAILED);return
                }
                // Do not persist or forward the nested Intent. Only validated system component and
                // our own session are recorded, then a fresh explicit Intent is constructed.
                if(!p.edit().putString("componentPackage",trusted.packageName).putString("componentClass",trusted.className)
                        .putString("state",UpdateInstallState.READY.name).commit()){
                    runCatching{ctx.packageManager.packageInstaller.abandonSession(id)}
                    finish(ctx,UpdateInstallState.FAILED);return
                }
                notifyChanged()
            }
            PackageInstaller.STATUS_SUCCESS->finish(ctx,UpdateInstallState.SUCCESS)
            PackageInstaller.STATUS_FAILURE_ABORTED->finish(ctx,UpdateInstallState.CANCELLED)
            Int.MIN_VALUE->return
            else->finish(ctx,UpdateInstallState.FAILED)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveConfirmation(ctx:Context,pkg:String,requestedClass:String?):ComponentName? {
        val probe=Intent(UpdateInstallPolicy.confirmationAction(Build.VERSION.SDK_INT)).setPackage(pkg)
        val candidates=ctx.packageManager.queryIntentActivities(probe,PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)
            .mapNotNull{r->r.activityInfo?.let{
                ReleaseUpdatePolicy.InstallerCandidate(it.packageName,it.name,it.applicationInfo.flags,
                    it.exported && it.enabled && it.applicationInfo.enabled)
            }}.filter { it.packageName==pkg && (requestedClass==null||it.className==requestedClass) }
        val selected=ReleaseUpdatePolicy.uniqueSystemInstaller(candidates)?:return null
        return ComponentName(selected.packageName,selected.className)
    }

    @Synchronized fun confirmationIntent(ctx:Context,allowOpened:Boolean=false):Intent? {
        val state=status(ctx)
        if(state!=UpdateInstallState.READY && !(allowOpened && state==UpdateInstallState.OPENED))return null
        val p=prefs(ctx);val id=p.getInt("session",-1)
        val pkg=p.getString("componentPackage",null)?:return null
        val cls=p.getString("componentClass",null)?:return null
        val trusted=resolveConfirmation(ctx,pkg,cls)?:return null
        if(!p.edit().putString("state",UpdateInstallState.OPENED.name).commit())return null
        notifyChanged()
        return Intent(UpdateInstallPolicy.confirmationAction(Build.VERSION.SDK_INT)).setComponent(trusted)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID,id)
    }
}

/** Receives only explicit PackageInstaller status callbacks; never starts an Activity itself. */
class UpdateInstallReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        runCatching{UpdateInstallCallbacks.receive(context,intent)}
    }
}
