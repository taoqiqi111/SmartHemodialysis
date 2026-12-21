package cn.smarthemodialysis.domain

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Format 1 fixes the KDF and size limits. Untrusted input cannot set the work factor. */
object ArchiveCipher {
    const val LIMIT = 16 * 1024 * 1024
    private val magic = "SHD-SYNTH-01".toByteArray()
    private val random = SecureRandom()

    private fun cipher(mode: Int, pass: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
        require(pass.size in 12..128 && pass.toSet().size >= 6)
        val spec = PBEKeySpec(pass, salt, 600_000, 256)
        val bytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(bytes, "AES"), GCMParameterSpec(128, iv))
                updateAAD(magic)
            }
        } finally {
            bytes.fill(0)
        }
    }

    fun seal(plain: ByteArray, pass: CharArray): ByteArray {
        require(plain.size in 1..(LIMIT - magic.size - 44))
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        return magic + salt + iv + cipher(Cipher.ENCRYPT_MODE, pass, salt, iv).doFinal(plain)
    }

    fun open(blob: ByteArray, pass: CharArray): ByteArray {
        val pos = magic.size
        require(blob.size in (pos + 45)..LIMIT && blob.copyOf(pos).contentEquals(magic))
        val salt = blob.copyOfRange(pos, pos + 16)
        val iv = blob.copyOfRange(pos + 16, pos + 28)
        return cipher(Cipher.DECRYPT_MODE, pass, salt, iv).doFinal(blob, pos + 28, blob.size - pos - 28)
    }
}
