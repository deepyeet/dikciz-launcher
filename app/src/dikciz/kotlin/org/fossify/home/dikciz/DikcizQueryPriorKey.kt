package org.fossify.home.dikciz

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * Query-memory key (AG-W1, E6 adjudication §3.9/§12.3):
 * 32 random bytes, stored only encrypted under an AES
 * key in the Android Keystore that cannot leave it.
 * The audit-key helper is private to [DikcizAudit] and
 * has a raw-file fallback, so this is its own small
 * class with NO unprotected fallback: any Keystore or
 * file error makes the query memory inactive (null),
 * never a plaintext key on disk.
 *
 * Whoever holds the store file and this key can recover
 * typed prefixes one letter at a time (§3.9), which is
 * why the key file and its Keystore entry are OUT of
 * every backup and deleted when the switch goes off.
 * After a restore on another phone the Keystore entry
 * is missing: unwrap fails, the caller deletes the old
 * key file and memory, and a fresh key starts.
 */
internal class DikcizQueryPriorKey(
    private val keyFile: File,
) {
    /**
     * The existing key, or a freshly minted one when no
     * key file exists. Null on any failure; a key file
     * that cannot be unwrapped (other phone, damaged)
     * is deleted so the next call mints fresh, and the
     * caller must drop the old memory with it — signalled
     * by [LoadResult.rotated].
     */
    fun loadOrCreate(): LoadResult? {
        if (keyFile.isFile) {
            val existing = runCatching { unwrap() }.getOrNull()
            if (existing != null && existing.size == KEY_BYTES) {
                return LoadResult(existing, rotated = false)
            }
            // Unreadable under this phone's Keystore.
            runCatching { keyFile.delete() }
            val fresh = mint() ?: return null
            return LoadResult(fresh, rotated = true)
        }
        val fresh = mint() ?: return null
        return LoadResult(fresh, rotated = false)
    }

    /** Delete the key file and the Keystore entry. */
    fun delete() {
        runCatching { keyFile.delete() }
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
                .apply { load(null) }
            if (keyStore.containsAlias(ALIAS)) {
                keyStore.deleteEntry(ALIAS)
            }
        }
    }

    data class LoadResult(
        val key: ByteArray,
        /** True when an old key was replaced; old hashes die. */
        val rotated: Boolean,
    )

    private fun mint(): ByteArray? {
        val raw = ByteArray(KEY_BYTES).also {
            SecureRandom().nextBytes(it)
        }
        val wrapped = runCatching { wrap(raw) }.getOrNull()
            ?: return null
        val written = runCatching {
            keyFile.parentFile?.mkdirs()
            val tmp = File(keyFile.path + ".tmp")
            tmp.writeText(wrapped)
            check(tmp.renameTo(keyFile)) { "rename failed" }
        }.isSuccess
        return if (written) raw else null
    }

    private fun wrap(raw: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        return JSONObject()
            .put("v", 1)
            .put(
                "iv",
                Base64.getEncoder().encodeToString(cipher.iv),
            )
            .put(
                "data",
                Base64.getEncoder()
                    .encodeToString(cipher.doFinal(raw)),
            )
            .toString()
    }

    private fun unwrap(): ByteArray {
        val document = JSONObject(keyFile.readText())
        check(document.optInt("v", 0) == 1) { "bad version" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            keystoreKey(),
            GCMParameterSpec(
                GCM_TAG_BITS,
                Base64.getDecoder()
                    .decode(document.getString("iv")),
            ),
        )
        return cipher.doFinal(
            Base64.getDecoder()
                .decode(document.getString("data")),
        )
    }

    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            .apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)
            ?.let { return it }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or
                    KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(
                    KeyProperties.ENCRYPTION_PADDING_NONE,
                )
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        const val KEY_BYTES = 32
        const val ALIAS = "dikciz-query-prior-wrap-v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
