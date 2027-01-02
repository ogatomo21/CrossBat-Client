package net.ogatomo.crossbat

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock

internal object ReleaseUpdatePolicy {
    const val REPO = "https://github.com/ogatomo21/CrossBat-Client/releases/download/"
    const val APK = "CrossBat-Android.apk"
    const val SUMS = "SHA256SUMS"
    const val MAX_APK = 128L * 1024 * 1024
    data class Release(val version: String,val code: Long,val apk: String,val size: Long,val sums: String,val sumSize: Long)
    fun code(tag: String):Long? {
        val m=Regex("v?(0|[1-9][0-9]{0,2})\\.(0|[1-9][0-9]{0,2})\\.(0|[1-9][0-9]{0,2})(a?)").matchEntire(tag)?:return null
        val (a,b,c)=m.destructured
        if(a.toInt()>255||b.toInt()>255)return null
        return (a.toLong()*1000000+b.toLong()*1000+c.toLong()).takeIf{it>0}
    }
    fun asset(tag:String,name:String)=REPO+tag+"/"+name
    fun expectedHash(text:String):String {
        val matches=text.lineSequence().map{it.trimEnd('\r')}.filter{it.endsWith(" "+APK)}.map{
            Regex("([0-9a-fA-F]{64})  "+Regex.escape(APK)).matchEntire(it.trimEnd('\r'))?.groupValues?.get(1)
                ?:throw IOException("不正なチェックサム")
        }.toList()
        return matches.singleOrNull()?.lowercase()?:throw IOException("チェックサムが見つかりません")
    }
    fun select(text:String,current:Long):Release? {
        val releases=JSONArray(text)
        return (0 until releases.length()).mapNotNull { i ->
            try { parse(releases.getJSONObject(i).toString(),current) } catch (_:Exception) { null }
        }.maxByOrNull { it.code }
    }
    fun validRedirect(value:String):Boolean=try{
        val u=URI(value)
        u.scheme=="https" && u.rawUserInfo==null && u.port==-1 && u.rawFragment==null &&
            u.host in setOf("release-assets.githubusercontent.com","objects.githubusercontent.com")
    }catch(_:Exception){false}
    fun parse(text:String,current:Long):Release? {
        val j=JSONObject(text)
        if(j.optBoolean("draft",true)||j.optBoolean("prerelease",true))return null
        val tag=j.getString("tag_name")
        val code=code(tag)?:return null
        if(code<=current)return null
        val assets=j.getJSONArray("assets")
        fun find(name:String,max:Long):Pair<String,Long>{
            val found=(0 until assets.length()).map{assets.getJSONObject(it)}.filter{it.optString("name")==name}.singleOrNull()
                ?:throw IOException("配布ファイルが準備中です")
            val url=asset(tag,name)
            val size=found.optLong("size",-1)
            if(found.optString("state")!="uploaded"||found.optString("browser_download_url")!=url||size !in 1..max)throw IOException("配布ファイルが不正です")
            return url to size
        }
        val (apk,size)=find(APK,MAX_APK)
        if (!tag.endsWith("a")) {
            find("CrossBat-Windows-x64.msi",512L*1024*1024)
            find("CrossBat-Windows-x64.zip",512L*1024*1024)
        }
        val (sums,sumSize)=find(SUMS,16384)
        return Release(tag.removePrefix("v").removeSuffix("a"),code,apk,size,sums,sumSize)
    }
}

internal object AppUpdates {
    private val downloadLock=ReentrantLock()
    private const val API="https://api.github.com/repos/ogatomo21/CrossBat-Client/releases?per_page=30&page="
    private const val CERT="1e5352c1310fc30e4c699ee279bdab3ddcba765e20ce14b0fe76b663c3aa37e7"
    private fun hex(bytes:ByteArray)=bytes.joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun <T> stream(url:String,asset:Boolean,read:(java.io.InputStream)->T):T{
        var target=url
        repeat(4){
            val conn=URI(target).toURL().openConnection() as HttpURLConnection
            try{
                conn.instanceFollowRedirects=false
                conn.connectTimeout=15000
                conn.readTimeout=30000
                conn.setRequestProperty("User-Agent","CrossBat-Android")
                if(!asset)conn.setRequestProperty("Accept","application/vnd.github+json")
                val status=conn.responseCode
                if(asset && status in listOf(301,302,303,307,308)){
                    val next=conn.getHeaderField("Location")?:throw IOException("更新先が不明です")
                    if(!ReleaseUpdatePolicy.validRedirect(next))throw IOException("更新先を確認できません")
                    target=next
                }else{
                    if(status!=200)throw IOException("更新サーバーに接続できません")
                    return conn.inputStream.use(read)
                }
            }finally{conn.disconnect()}
        }
        throw IOException("更新先を確認できません")
    }
    private fun limitedRead(input:java.io.InputStream,max:Long):ByteArray{
        val out=java.io.ByteArrayOutputStream()
        val buf=ByteArray(8192)
        var count=0L
        while(true){
            val n=input.read(buf);if(n<0)break
            count+=n;if(count>max)throw IOException("応答サイズが上限を超えています")
            out.write(buf,0,n)
        }
        return out.toByteArray()
    }
    private var lastCheck = -1L
    private var lastRelease:ReleaseUpdatePolicy.Release?=null
    @Synchronized fun check(manual:Boolean):ReleaseUpdatePolicy.Release?{
        val now=android.os.SystemClock.elapsedRealtime()
        if(!manual && lastCheck>=0 && now-lastCheck<15*60*1000)return lastRelease
        // Bounded scan of 150 stable/preview releases, selecting the highest numeric Android version.
        var release:ReleaseUpdatePolicy.Release?=null
        for(page in 1..5) {
            val body=stream(API+page,false){limitedRead(it,2*1024*1024).toString(Charsets.UTF_8)}
            val candidate=ReleaseUpdatePolicy.select(body,BuildConfig.VERSION_CODE.toLong())
            if(candidate!=null && (release==null || candidate.code>release.code))release=candidate
            if(JSONArray(body).length()<30)break
        }
        lastCheck=now;lastRelease=release
        return release
    }
    @Suppress("DEPRECATION")
    private fun verifyApk(ctx:Context,file:File,release:ReleaseUpdatePolicy.Release){
        val pm=ctx.packageManager
        val installed=pm.getPackageInfo(ctx.packageName,PackageManager.GET_SIGNING_CERTIFICATES)
        val next=pm.getPackageArchiveInfo(file.absolutePath,PackageManager.GET_SIGNING_CERTIFICATES)
            ?:throw IOException("APKを検証できません")
        fun certs(info:android.content.pm.PackageInfo)=info.signingInfo?.apkContentsSigners?.map{
            hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray()))
        }?.toSet()
        if(next.packageName!=ctx.packageName||next.longVersionCode!=release.code||next.longVersionCode<=installed.longVersionCode||
            next.versionName!=release.version||certs(installed)!=setOf(CERT)||certs(next)!=setOf(CERT))
            throw IOException("アプリの署名またはバージョンが一致しません")
    }
    fun download(ctx:Context,release:ReleaseUpdatePolicy.Release,checkCancelled:()->Unit={}):File{
        if(!downloadLock.tryLock())throw IOException("更新を取得中です")
        val dir=File(ctx.cacheDir,"updates")
        val temporary=File(dir,"candidate.apk")
        val apk=File(dir,"CrossBat-Android-"+release.code+".apk")
        try{
            if(!dir.exists()&&!dir.mkdirs())throw IOException("保存先を作成できません")
            checkCancelled()
            val checksum=stream(release.sums,true){limitedRead(it,release.sumSize)}
            if(checksum.size.toLong()!=release.sumSize)throw IOException("チェックサムのサイズが一致しません")
            val expected=ReleaseUpdatePolicy.expectedHash(checksum.toString(Charsets.UTF_8))
            val digest=MessageDigest.getInstance("SHA-256")
            var count=0L
            stream(release.apk,true){input->
                temporary.outputStream().use{output->
                    val buffer=ByteArray(32768)
                    while(true){
                        checkCancelled()
                        val n=input.read(buffer);if(n<0)break
                        count+=n;if(count>release.size)throw IOException("APKサイズが一致しません")
                        output.write(buffer,0,n);digest.update(buffer,0,n)
                    }
                }
            }
            if(count!=release.size||hex(digest.digest())!=expected)throw IOException("APKのハッシュが一致しません")
            checkCancelled()
            verifyApk(ctx,temporary,release)
            if(apk.exists()&&!apk.delete())throw IOException("以前の更新を整理できません")
            if(!temporary.renameTo(apk))throw IOException("更新を保存できません")
            return apk
        }finally{temporary.delete();downloadLock.unlock()}
    }
    fun installer(ctx:Context,apk:File):Intent=Intent(Intent.ACTION_VIEW).apply{
        setDataAndType(FileProvider.getUriForFile(ctx,ctx.packageName+".updates",apk),"application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
