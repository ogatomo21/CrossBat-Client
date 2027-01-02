package net.ogatomo.crossbat

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.util.concurrent.CancellationException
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
    @Suppress("DEPRECATION")
    fun archiveSignatureFlags(api: Int): Int =
        if(api in 28..30) PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        else PackageManager.GET_SIGNING_CERTIFICATES
    fun matchesExpectedSigner(signers: List<String>?, multiple: Boolean, rotated: Boolean, expected: String): Boolean =
        !multiple && !rotated && signers?.singleOrNull() == expected
    fun validRelease(release: Release, current: Long): Boolean {
        val tag = release.apk.removePrefix(REPO).removeSuffix("/$APK")
        return code(tag) == release.code && release.code > current &&
            release.version == tag.removePrefix("v").removeSuffix("a") &&
            release.apk == asset(tag, APK) && release.sums == asset(tag, SUMS) &&
            release.size in 1..MAX_APK && release.sumSize in 1..16384
    }
    fun fileDigestMatches(file: File, size: Long, expected: String): Boolean {
        if (!file.isFile || file.length() != size || size !in 1..MAX_APK) return false
        return file.inputStream().use { streamDigestMatches(it,size,expected) } && file.length() == size
    }
    fun streamDigestMatches(input: java.io.InputStream, size: Long, expected: String): Boolean {
        if(size !in 1..MAX_APK)return false
        val digest=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(32768)
        var count=0L
        while(true){
            val n=input.read(buffer); if(n<0)break
            count+=n;if(count>size)return false
            digest.update(buffer,0,n)
        }
        val actual=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
        return count==size && actual==expected
    }
    data class InstallerCandidate(val packageName: String, val className: String, val flags: Int, val available: Boolean)
    fun uniqueSystemInstaller(candidates: List<InstallerCandidate>): InstallerCandidate? =
        candidates.filter {
            it.available && it.packageName.isNotBlank() && it.className.isNotBlank() &&
                it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        }.distinctBy { it.packageName to it.className }.singleOrNull()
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

internal enum class UpdatePhase(val label: String) {
    METADATA("更新情報の取得"), LOCK("更新処理の開始"), STORAGE("保存先の準備"),
    CHECKSUM("チェックサムの取得"), TRANSFER("APKのダウンロード"),
    INTEGRITY("APKのサイズ・ハッシュ確認"), ARCHIVE("APK形式の確認"),
    IDENTITY("APKの署名・バージョン確認"), SAVE("APKの保存"), INSTALLER("インストール画面の起動")
}
internal class UpdateFailure(val phase: UpdatePhase, cause: Exception) : IOException(phase.name, cause)
internal class UpdateHttpFailure(val status: Int) : IOException("HTTP error")

// Never log exception messages, redirect URLs, or stack traces: signed asset URLs can contain credentials.
internal data class UpdateDiagnostic(val phase: UpdatePhase, val reason: String) {
    val log: String get() = "phase=${phase.name} reason=$reason"
    val message: String get() = "更新に失敗しました（${phase.label}、$reason）"
    companion object {
        fun from(error: Exception, fallback: UpdatePhase): UpdateDiagnostic {
            val phase = (error as? UpdateFailure)?.phase ?: fallback
            val source = (error as? UpdateFailure)?.cause ?: error
            val reason = when (source) {
                is UpdateHttpFailure -> "HTTP_${source.status}"
                is SocketTimeoutException -> "TIMEOUT"
                is UnknownHostException -> "DNS"
                is SSLException -> "TLS"
                is SecurityException -> "PERMISSION"
                is IOException -> "IO"
                is IllegalArgumentException -> "ARGUMENT"
                else -> "UNEXPECTED"
            }
            return UpdateDiagnostic(phase, reason)
        }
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
                conn.connectTimeout=if(asset)30000 else 15000
                conn.readTimeout=if(asset)90000 else 30000
                conn.setRequestProperty("User-Agent","CrossBat-Android")
                if(!asset)conn.setRequestProperty("Accept","application/vnd.github+json")
                val status=conn.responseCode
                if(asset && status in listOf(301,302,303,307,308)){
                    val next=conn.getHeaderField("Location")?:throw IOException("更新先が不明です")
                    if(!ReleaseUpdatePolicy.validRedirect(next))throw IOException("更新先を確認できません")
                    target=next
                }else{
                    if(status!=200)throw UpdateHttpFailure(status)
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
        // Android 9–11 (AOSP issue 159537841) may skip collecting archive certificates for
        // GET_SIGNING_CERTIFICATES alone. GET_SIGNATURES triggers collection; still verify
        // only modern SigningInfo, never the legacy array or an absent certificate.
        val next=pm.getPackageArchiveInfo(file.absolutePath,ReleaseUpdatePolicy.archiveSignatureFlags(android.os.Build.VERSION.SDK_INT))
            ?:throw UpdateFailure(UpdatePhase.ARCHIVE, IOException("APKを検証できません"))
        fun trusted(info:android.content.pm.PackageInfo):Boolean {
            val signing=info.signingInfo?:return false
            val signers=signing.apkContentsSigners?.map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }
            return ReleaseUpdatePolicy.matchesExpectedSigner(signers,signing.hasMultipleSigners(),signing.hasPastSigningCertificates(),CERT)
        }
        if(next.packageName!=ctx.packageName||next.longVersionCode!=release.code||next.longVersionCode<=installed.longVersionCode||
            next.versionName!=release.version||!trusted(installed)||!trusted(next))
            throw UpdateFailure(UpdatePhase.IDENTITY, IOException("アプリの署名またはバージョンが一致しません"))
    }
    // This type stays private to the update module. Only a file which passed the fixed
    // package/version/certificate and digest checks may cross into the OS session.
    private class VerifiedApk(val file:File,val size:Long,val sha256:String,val code:Long)

    private fun commitVerified(ctx:Context,verified:VerifiedApk,checkCancelled:()->Unit) {
        val installer=ctx.packageManager.packageInstaller
        val params=PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply{
            setAppPackageName(ctx.packageName)
            setSize(verified.size)
            if(Build.VERSION.SDK_INT>=31)setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val sessionId=installer.createSession(params)
        var accepted=false
        try{
            installer.openSession(sessionId).use { session ->
                // The session owns its own copy. No FileProvider URI or cross-app file grant.
                session.openWrite("base.apk",0,verified.size).use { output ->
                    verified.file.inputStream().use { input ->
                        val buf=ByteArray(32768)
                        var count=0L
                        while(true){
                            checkCancelled()
                            val n=input.read(buf);if(n<0)break
                            count+=n;if(count>verified.size)throw IOException("Verified APK changed")
                            output.write(buf,0,n)
                        }
                        if(count!=verified.size)throw IOException("Verified APK changed")
                    }
                    session.fsync(output)
                }
                // Check the bytes actually handed to PackageInstaller, not just the source.
                if(!session.openRead("base.apk").use { ReleaseUpdatePolicy.streamDigestMatches(it,verified.size,verified.sha256) })
                    throw IOException("Session APK digest mismatch")
                checkCancelled()
                val callback=UpdateInstallCallbacks.register(ctx,sessionId,verified.code)
                session.commit(callback.intentSender)
                accepted=true
            }
        }finally{
            if(!accepted){
                runCatching{installer.abandonSession(sessionId)}
                UpdateInstallCallbacks.fail(ctx,sessionId)
            }
        }
    }

    fun prepareInstaller(ctx:Context,release:ReleaseUpdatePolicy.Release,checkCancelled:()->Unit={}){
        if(!downloadLock.tryLock())throw UpdateFailure(UpdatePhase.LOCK, IOException("Update busy"))
        var temporary: File?=null
        var phase=UpdatePhase.STORAGE
        try{
            if(!ReleaseUpdatePolicy.validRelease(release,BuildConfig.VERSION_CODE.toLong()))
                throw UpdateFailure(UpdatePhase.IDENTITY,IOException("Invalid release metadata"))
            UpdateInstallCallbacks.requireNoActiveSession(ctx)
            val dir=File(ctx.cacheDir,"private-updates")
            if(!dir.exists()&&!dir.mkdirs())throw IOException("Cannot create private update directory")
            if(!dir.isDirectory||dir.canonicalFile!=File(ctx.cacheDir.canonicalFile,"private-updates"))
                throw IOException("Unexpected update directory")
            val expiry=System.currentTimeMillis()-24*60*60*1000L
            val old=Regex("crossbat-update-[0-9]+\\.apk")
            (dir.listFiles()?:throw IOException("Cannot enumerate update directory"))
                .filter { old.matches(it.name) && it.lastModified() in 1 until expiry }.forEach { it.delete() }
            val candidate=File.createTempFile("crossbat-update-", ".apk",dir)
            temporary=candidate
            if(candidate.canonicalFile!=File(dir.canonicalFile,candidate.name))throw IOException("Unexpected APK path")
            checkCancelled()
            phase=UpdatePhase.CHECKSUM
            val checksum=stream(release.sums,true){limitedRead(it,release.sumSize)}
            if(checksum.size.toLong()!=release.sumSize)throw IOException("Checksum size mismatch")
            val expected=ReleaseUpdatePolicy.expectedHash(checksum.toString(Charsets.UTF_8))
            val digest=MessageDigest.getInstance("SHA-256")
            var count=0L
            phase=UpdatePhase.TRANSFER
            stream(release.apk,true){input->
                candidate.outputStream().use{output->
                    val buffer=ByteArray(32768)
                    while(true){
                        checkCancelled()
                        val n=input.read(buffer);if(n<0)break
                        count+=n;if(count>release.size)throw IOException("APK size mismatch")
                        output.write(buffer,0,n);digest.update(buffer,0,n)
                    }
                }
            }
            phase=UpdatePhase.INTEGRITY
            if(count!=release.size||hex(digest.digest())!=expected)throw IOException("APK digest mismatch")
            checkCancelled()
            phase=UpdatePhase.SAVE
            if(!candidate.setReadOnly())throw IOException("Cannot protect verified APK")
            phase=UpdatePhase.INTEGRITY
            if(!ReleaseUpdatePolicy.fileDigestMatches(candidate,release.size,expected))
                throw IOException("Saved APK digest mismatch")
            phase=UpdatePhase.ARCHIVE
            verifyApk(ctx,candidate,release)
            val verified=VerifiedApk(candidate,release.size,expected,release.code)
            checkCancelled()
            phase=UpdatePhase.INSTALLER
            commitVerified(ctx,verified,checkCancelled)
        }catch(e:CancellationException){throw e}
        catch(e:UpdateFailure){throw e}
        catch(e:Exception){throw UpdateFailure(phase,e)}
        finally{
            temporary?.delete()
            downloadLock.unlock()
        }
    }
}
