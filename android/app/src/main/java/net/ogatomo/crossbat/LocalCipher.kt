package net.ogatomo.crossbat

import java.security.Key
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

internal class LocalCipher(private val key: Key, private val context: String? = null) {
    fun seal(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        context?.let { cipher.updateAAD(it.toByteArray()) }
        check(cipher.iv.size == 12)
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()))
    }

    fun open(encoded: String): String {
        val bytes = Base64.getDecoder().decode(encoded)
        require(bytes.size >= 12 + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        context?.let { cipher.updateAAD(it.toByteArray()) }
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }
}
