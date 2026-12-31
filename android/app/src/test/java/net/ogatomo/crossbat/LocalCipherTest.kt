package net.ogatomo.crossbat

import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.Cipher
import org.junit.Assert.*
import org.junit.Test

class LocalCipherTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val queue = LocalCipher(key, "CrossBat/queue/v1/session-A")
    private val sample = """[{"eventId":"original","level":35,"wifi":2,"temperatureC":28.6}]"""

    @Test fun restoreAfterRestart() {
        val saved = queue.seal(sample)
        assertNotEquals(saved, queue.seal(sample))
        assertFalse(saved.contains("original"))
        assertEquals(sample, LocalCipher(key, "CrossBat/queue/v1/session-A").open(saved))
    }

    @Test fun rejectModifiedOrMisplacedData() {
        val saved = queue.seal(sample)
        val changed = Base64.getDecoder().decode(saved)
        changed[12] = (changed[12].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { queue.open(Base64.getEncoder().encodeToString(changed)) }
        assertThrows(AEADBadTagException::class.java) { LocalCipher(key, "CrossBat/queue/v1/session-B").open(saved) }
        assertThrows(AEADBadTagException::class.java) { LocalCipher(key).open(saved) }
        assertThrows(IllegalArgumentException::class.java) { queue.open(sample) }
    }

    @Test fun oldCredentialFormatIsReadable() {
        val old = Cipher.getInstance("AES/GCM/NoPadding")
        old.init(Cipher.ENCRYPT_MODE, key)
        val credential = "https://example.test\ntoken"
        val blob = Base64.getEncoder().encodeToString(old.iv + old.doFinal(credential.toByteArray()))
        assertEquals(credential, LocalCipher(key).open(blob))
    }
}
