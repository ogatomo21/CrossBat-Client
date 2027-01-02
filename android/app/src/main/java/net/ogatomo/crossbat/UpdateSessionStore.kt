package net.ogatomo.crossbat

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException

/** Separate Android Keystore key, authenticated encryption, private non-backup storage. */
internal object UpdateSessionStore {
    private const val KEY="crossbat.update.session.v1"
    private const val AAD="CrossBat/update-session/v1"
    private const val MAX_BYTES=8192

    private fun file(ctx:Context)=AtomicFile(File(ctx.noBackupFilesDir,"crossbat-update-session.v1"))
    private fun legacy(ctx:Context)=ctx.getSharedPreferences("crossbat-update-session",Context.MODE_PRIVATE)
    private fun cipher(create:Boolean)=LocalCipher(localKey(KEY,create),AAD)

    fun write(ctx:Context,record:UpdateSessionRecord){
        val bytes=cipher(true).seal(record.encode()).toByteArray(Charsets.UTF_8)
        if(bytes.size>MAX_BYTES)throw IOException("Installer state too large")
        val target=file(ctx)
        val stream=target.startWrite()
        try{
            stream.write(bytes)
            target.finishWrite(stream)
        }catch(e:Exception){
            target.failWrite(stream)
            throw e
        }
        if(!target.openRead().use{input->
            val actual=ByteArray(bytes.size+1)
            var count=0
            while(count<actual.size){
                val n=input.read(actual,count,actual.size-count)
                if(n<=0)break
                count+=n
            }
            count==bytes.size && actual.copyOf(count).contentEquals(bytes)
        })throw IOException("Installer state commit failed")
        clearLegacy(ctx)
    }

    fun read(ctx:Context):UpdateSessionRecord {
        val target=file(ctx)
        if(target.baseFile.exists() || File(target.baseFile.path+".bak").exists()){
            val result=try{
                val bytes=target.openRead().use{input->
                    val buffer=ByteArray(MAX_BYTES+1)
                    var count=0
                    while(count<buffer.size){
                        val n=input.read(buffer,count,buffer.size-count)
                        if(n<0)break
                        if(n==0)throw IOException("Installer state read stalled")
                        count+=n
                    }
                    if(count>MAX_BYTES)throw IOException("Installer state too large")
                    buffer.copyOf(count)
                }
                UpdateSessionRecord.decode(cipher(false).open(bytes.toString(Charsets.UTF_8)))
            }catch(_:Exception){
                // Reject unreadable or modified records without using a legacy callback identity.
                UpdateSessionRecord(UpdateInstallState.FAILED)
            }
            clearLegacy(ctx)
            return result
        }
        val old=legacy(ctx)
        if(old.all.isEmpty())return UpdateSessionRecord(UpdateInstallState.IDLE)
        val migrated=runCatching{
            val state=UpdateInstallState.valueOf(old.getString("state","IDLE")?:"IDLE")
            UpdateSessionRecord.legacyOutcome(state,old.getLong("version",0),BuildConfig.VERSION_CODE.toLong())
        }.getOrElse{UpdateSessionRecord(UpdateInstallState.FAILED)}
        write(ctx,migrated)
        return migrated
    }

    private fun clearLegacy(ctx:Context){
        val old=legacy(ctx)
        if(old.all.isNotEmpty() && !old.edit().clear().commit())throw IOException("Cannot remove old installer state")
    }
}
