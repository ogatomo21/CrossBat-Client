package net.ogatomo.crossbat

import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class UpdateSessionRecordTest {
    private val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private val nonce=UUID.randomUUID().toString()
    private val waiting=UpdateSessionRecord(UpdateInstallState.WAITING,42,nonce,1006)
    private val ready=waiting.copy(state=UpdateInstallState.READY,componentPackage="com.android.packageinstaller",componentClass="InstallActivity")

    @Test fun restoreAllStates(){
        val cipher=LocalCipher(key,"CrossBat/update-session/v1")
        for(record in listOf(waiting,ready,ready.copy(state=UpdateInstallState.OPENED),
            UpdateSessionRecord(UpdateInstallState.SUCCESS),UpdateSessionRecord(UpdateInstallState.CANCELLED),
            UpdateSessionRecord(UpdateInstallState.FAILED),UpdateSessionRecord(UpdateInstallState.IDLE))){
            val sealed=cipher.seal(record.encode())
            assertEquals(record,UpdateSessionRecord.decode(LocalCipher(key,"CrossBat/update-session/v1").open(sealed)))
            assertNotEquals(sealed,cipher.seal(record.encode()))
        }
        val sealed=cipher.seal(ready.encode())
        assertFalse(sealed.contains(nonce))
        assertFalse(sealed.contains("InstallActivity"))
    }

    @Test fun corruptedOrWrongContextCannotRestore(){
        val cipher=LocalCipher(key,"CrossBat/update-session/v1")
        val sealed=cipher.seal(ready.encode())
        val bytes=Base64.getDecoder().decode(sealed)
        bytes[12]=(bytes[12].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java){cipher.open(Base64.getEncoder().encodeToString(bytes))}
        assertThrows(AEADBadTagException::class.java){LocalCipher(key,"CrossBat/queue/v1").open(sealed)}
    }

    @Test fun rejectIncompleteOrInvalidState(){
        assertThrows(IllegalArgumentException::class.java){waiting.copy(nonce="wrong")}
        assertThrows(IllegalArgumentException::class.java){waiting.copy(id=-1)}
        assertThrows(IllegalArgumentException::class.java){waiting.copy(version=0)}
        assertThrows(IllegalArgumentException::class.java){waiting.copy(state=UpdateInstallState.READY)}
        assertThrows(IllegalArgumentException::class.java){ready.copy(componentClass=null)}
        assertThrows(IllegalArgumentException::class.java){ready.copy(state=UpdateInstallState.SUCCESS)}
    }

    @Test fun legacyMigrationNeverReplaysPendingConfirmation(){
        for(state in listOf(UpdateInstallState.WAITING,UpdateInstallState.READY,UpdateInstallState.OPENED)){
            assertEquals(UpdateSessionRecord(UpdateInstallState.SUCCESS),UpdateSessionRecord.legacyOutcome(state,1006,1006))
            assertEquals(UpdateSessionRecord(UpdateInstallState.FAILED),UpdateSessionRecord.legacyOutcome(state,1006,1005))
            assertEquals(UpdateSessionRecord(UpdateInstallState.FAILED),UpdateSessionRecord.legacyOutcome(state,0,1005))
        }
        for(state in listOf(UpdateInstallState.IDLE,UpdateInstallState.CANCELLED,UpdateInstallState.FAILED,UpdateInstallState.SUCCESS)){
            assertEquals(UpdateSessionRecord(state),UpdateSessionRecord.legacyOutcome(state,0,1005))
        }
    }
}
