package org.fossify.home.dikciz

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * P3b-T2: backup envelope, extracted unchanged from
 * [DikcizBackups] (WINDOW §2.7 commit 2). Wire format is
 * frozen: magic `DIKCIZB1` + 16 B salt + 12 B IV +
 * AES-256-GCM, PBKDF2-HmacSHA256 600k iterations, magic as
 * authenticated data. Payload versioning lives in
 * [DikcizBackupV3]; this object only seals and opens bytes.
 */
internal object DikcizBackupCodec {
    const val MAXIMUM_ARCHIVE_BYTES = 67108864
    const val HEADER_ALLOWANCE = 64
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val KDF_ITERATIONS = 600000
    private val MAGIC = "DIKCIZB1".toByteArray(Charsets.US_ASCII)
    private val RANDOM = SecureRandom()

    fun encrypt(plain: ByteArray, password: CharArray): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(RANDOM::nextBytes)
        val iv = ByteArray(IV_BYTES).also(RANDOM::nextBytes)
        return MAGIC + salt + iv +
            cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(plain)
    }

    /**
     * Opens an envelope. Wrong passphrase, a flipped bit and a
     * truncated file all fail closed with the same message, so
     * the caller cannot distinguish them (and neither can an
     * attacker probing the restore screen).
     */
    fun decrypt(bytes: ByteArray, password: CharArray): ByteArray {
        val offset = MAGIC.size + SALT_BYTES + IV_BYTES
        if (bytes.size <= offset ||
            !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)
        ) {
            DikcizNativeCommands.invalid("Unsupported backup header")
        }
        return try {
            cipher(
                Cipher.DECRYPT_MODE,
                password,
                bytes.copyOfRange(MAGIC.size, MAGIC.size + SALT_BYTES),
                bytes.copyOfRange(MAGIC.size + SALT_BYTES, offset),
            ).doFinal(bytes, offset, bytes.size - offset)
            // detekt: auth failure is reported uniformly; detail would aid probing
        } catch (ignored: java.security.GeneralSecurityException) {
            DikcizNativeCommands.failure(
                "backup_decryption_failed",
                "Wrong passphrase or damaged backup",
            )
        }
    }

    fun digest(bytes: ByteArray): String =
        DikcizCanonicalJson.sha256Hex(bytes)

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    fun readBounded(
        input: InputStream,
        maximum: Int = MAXIMUM_ARCHIVE_BYTES,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size().toLong() + count > maximum) {
                DikcizNativeCommands.failure(
                    "backup_too_large",
                    "Backup input exceeds its size cap",
                )
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun cipher(
        mode: Int,
        password: CharArray,
        salt: ByteArray,
        iv: ByteArray,
    ): Cipher {
        val spec = PBEKeySpec(password, salt, KDF_ITERATIONS, KEY_BITS)
        val bytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(
                    mode,
                    SecretKeySpec(bytes, "AES"),
                    GCMParameterSpec(TAG_BITS, iv),
                )
                updateAAD(MAGIC)
            }
        } finally {
            bytes.fill(0)
        }
    }
}
