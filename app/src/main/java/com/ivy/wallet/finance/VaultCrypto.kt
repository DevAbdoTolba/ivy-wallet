package com.ivy.wallet.finance

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object VaultCrypto {
    private val marker = "IVY2".toByteArray()
    private const val PREFIX = 20
    fun salt() = ByteArray(16).also(SecureRandom()::nextBytes)
    fun derive(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, 600000, 256)
        return try {
            SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
            password.fill(' ')
        }
    }
    fun header(bytes: ByteArray): ByteArray {
        require(bytes.size >= PREFIX + 28 && bytes.take(4) == marker.toList())
        return bytes.copyOfRange(4, PREFIX)
    }
    fun seal(key: SecretKey, salt: ByteArray, value: ByteArray): ByteArray {
        require(salt.size == 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val prefix = marker + salt
        cipher.updateAAD(prefix)
        require(cipher.iv.size == 12)
        return prefix + cipher.iv + cipher.doFinal(value)
    }
    fun open(key: SecretKey, bytes: ByteArray): ByteArray {
        header(bytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, PREFIX, 12))
        cipher.updateAAD(bytes, 0, PREFIX)
        return cipher.doFinal(bytes, PREFIX + 12, bytes.size - PREFIX - 12)
    }
}
