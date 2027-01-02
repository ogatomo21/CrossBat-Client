package net.ogatomo.crossbat

import android.content.*
import android.os.IBinder
import androidx.work.*
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.util.UUID
import java.util.concurrent.*
import kotlin.system.exitProcess

class StatsService : IStats.Stub(){
    override fun destroy(){exitProcess(0)}
    override fun collect():String {
        val proc=ProcessBuilder("/system/bin/dumpsys","-t","12","batterystats","--charged").redirectErrorStream(true).start()
        // Drain stdout concurrently with the deadline: reading until EOF on
        // this thread would otherwise block before waitFor could time out.
        val parsing=FutureTask { proc.inputStream.bufferedReader().useLines{Parser.parse(it)} }
        val reader=Thread(parsing,"CrossBat-stats-reader").apply{isDaemon=true;start()}
        try{
            val (screen,mah)=parsing.get(15,TimeUnit.SECONDS)
            check(proc.waitFor(2,TimeUnit.SECONDS)&&proc.exitValue()==0&&(screen!=null||mah!=null))
            return JSONObject().put("format",1).put("captureId",UUID.randomUUID().toString())
                .put("measured",System.currentTimeMillis()).put("screenMs",screen).put("estimatedMah",mah).toString()
        }finally{
            proc.destroyForcibly()
            parsing.cancel(true)
            reader.interrupt()
            runCatching{proc.inputStream.close()}
        }
    }
}
private val statsLock=Any()
class StatsWork(ctx:Context,params:WorkerParameters):Worker(ctx,params){
    companion object { const val MANUAL_NAME="stats-manual" }
    private fun collect():JSONObject{
        check(Shizuku.pingBinder()&&Shizuku.checkSelfPermission()==0)
        val args=Shizuku.UserServiceArgs(ComponentName(applicationContext,StatsService::class.java))
            .daemon(false).processNameSuffix("stats").version(1)
        val binder=CompletableFuture<IStats>()
        val conn=object:ServiceConnection{
            override fun onServiceConnected(n:ComponentName,b:IBinder){binder.complete(IStats.Stub.asInterface(b))}
            override fun onServiceDisconnected(n:ComponentName){binder.cancel(true)}
        }
        var collection: FutureTask<String>?=null
        try{
            Shizuku.bindUserService(args,conn)
            val remote=binder.get(10,TimeUnit.SECONDS)
            // Bound the Binder call too, not just the remote dumpsys parser.
            val task=FutureTask { remote.collect() }
            collection=task
            Thread(task,"CrossBat-stats-ipc").apply{isDaemon=true;start()}
            return JSONObject(task.get(25,TimeUnit.SECONDS))
        }finally{
            collection?.cancel(true)
            runCatching{Shizuku.unbindUserService(args,conn,true)}
        }
    }
    override fun doWork():Result=synchronized(statsLock){runStats()}
    private fun runStats():Result{
        val manual=inputData.getBoolean("manual",false)
        val requestedGeneration=inputData.getString("generation")
        val requestedDevice=inputData.getString("device")
        fun failed()=if(manual)Result.failure() else Result.success()
        val api=try{Api.current(applicationContext)}
            catch(e:java.security.GeneralSecurityException){return Result.failure()}
            catch(e:java.io.IOException){return Result.retry()}
            catch(e:IllegalArgumentException){return Result.failure()}
            catch(e:org.json.JSONException){return Result.failure()}
            ?:return Result.success()
        val prefs=api.prefs
        fun active()=api.valid()&&prefs.getBoolean("sync",false)&&prefs.getBoolean("stats",false)&&!isStopped
        if(!active())return failed()
        if(manual && !SyncPolicy.matchesManualStats(requestedGeneration,api.statsGeneration(),requestedDevice))return failed()
        if(!prefs.contains(STATS_PENDING)&&!SyncPolicy.statsDue(manual,prefs.getLong("lastStats",0),System.currentTimeMillis()))return Result.success()
        return try{
            val me=JSONObject(api.request("me"))
            if(!me.hasPlus())throw ApiError(402)
            if(me.isNull("device"))return failed()
            val id=me.getString("device")
            if(manual && id!=requestedDevice)return failed()
            val path="devices/$id/battery-stats"
            if(!active())return Result.success()
            val sample=api.pendingStats(id) ?: collect().also{
                if(!active() || !api.savePendingStats(id,it,{isStopped}))return Result.success()
            }
            if(!active())return Result.success()
            api.request(path,sample)
            if(!active())return Result.success()
            val summary=listOfNotNull(
                if(sample.has("screenMs"))"画面点灯 ${sample.getLong("screenMs")/60000}分" else null,
                if(sample.has("estimatedMah"))"推定消費量 ${sample.getDouble("estimatedMah")} mAh" else null
            ).joinToString(" · ")
            api.updateIfActive(requireStats=true,stopped={isStopped}) { it.remove(STATS_PENDING).putLong("lastStats",sample.getLong("measured")).putString("statsMessage","充電後の統計　$summary") }
            Result.success()
        }catch(e:Exception){
            if(!active())return Result.success()
            if(e is ApiError && e.status==401){
                return try { api.logout(); Result.success() } catch(e:java.io.IOException){Result.retry()}
            }
            val denied=e is ApiError && e.status in listOf(402,403,404)
            val transient=e is java.io.IOException && SyncPolicy.retryStats((e as? ApiError)?.status)
            if(denied || (e is ApiError && SyncPolicy.invalidMeasurement(e.status))){
                try{api.clearPendingStats()}catch(_:java.io.IOException){return Result.retry()}
            }
            try { api.updateIfActive(requireStats=true,stopped={isStopped}) { it.putString("statsMessage",when{
                e is ApiError && e.status==402->"電池統計にはPlusライセンスが必要です"
                denied->"ログイン状態と端末のアクセス権を確認してください"
                transient&&runAttemptCount<5->"通信に失敗しました。再試行します"
                transient->"通信に失敗しました。次回の同期で再送します"
                e is java.io.IOException->"統計を送信できませんでした"
                else->"Shizukuの起動・権限と電池統計の取得可否を確認してください"
            }) } } catch(e:java.io.IOException){return Result.retry()}
            if(transient && runAttemptCount<5)Result.retry() else if(manual)Result.failure() else if(denied||runAttemptCount>=2)Result.success() else Result.retry()
        }
    }
}
