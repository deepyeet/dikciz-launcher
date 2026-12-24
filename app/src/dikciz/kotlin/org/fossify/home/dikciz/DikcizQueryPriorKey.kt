package org.fossify.home.dikciz

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * Query-memory key (E6 adjudication §3.10, §12.3.13-14):
 * 32 random bytes, wrapped by a non-exportable Android
 * Keystore AES/GCM key; the wrapped form is the only
 * thing on disk, OUT of every backup. Error split
 * (review A-4):
 * - missing Keystore entry, damaged key file, or a key
 *   from another phone (bad GCM tag): rotate — mint a
 *   fresh key and signal the caller to delete the old
 *   memory, whose hashes match nothing under it.
 * - any other Keystore error: query memory is inactive
 *   for now and nothing is destroyed; a transient
 *   failure must not delete the owner's memory.
 * - a rotation whose re-mint fails stays pending, so
 *   the next successful mint still signals rotation.
 * There is no unprotected fallback, ever.
 */
internal class DikcizQueryPriorKey(
    private val keyFile: File,
    private val backend: QueryKeyWrapBackend,
) {
    data class Material(
        val key: ByteArray,
        val rotated: Boolean,
    )

    fun loadOrCreate(): Material? {
        if (keyFile.isFile) {
            val text = runCatching { keyFile.readText() }
                .getOrNull() ?: return null
            // detekt: typed failures rotate; other Keystore
            // errors are transient and destroy nothing
            val raw = try {
                backend.unwrap(text)
            // detekt: typed failure handled by rotation/transient split
            } catch (_: MissingQueryKeyAliasException) {
                return rotate()
            // detekt: typed failure handled by rotation/transient split
            } catch (_: DamagedQueryKeyFileException) {
                return rotate()
            // detekt: typed failure handled by rotation/transient split
            } catch (_: BadQueryKeyCiphertextException) {
                return rotate()
            // detekt: typed failure handled by rotation/transient split
            } catch (_: Exception) {
                // Transient Keystore failure: inactive,
                // keep key file and memory untouched.
                return null
            }
            if (raw.size != KEY_BYTES) {
                raw.fill(0)
                return rotate()
            }
            return Material(raw, rotated = false)
        }
        return mint()
    }

    private fun rotate(): Material? {
        if (!deleteKeyFiles()) return null
        return mint()
    }

    private fun mint(): Material? {
        val raw = ByteArray(KEY_BYTES)
        SecureRandom().nextBytes(raw)
        val wrapped = runCatching { backend.wrap(raw) }
            .getOrNull()
        if (wrapped == null) {
            raw.fill(0)
            return null
        }
        val tmp = File(keyFile.parentFile, keyFile.name + ".tmp")
        val ok = runCatching {
            keyFile.parentFile?.mkdirs()
            tmp.writeText(wrapped)
            check(tmp.renameTo(keyFile)) { "rename failed" }
        }.isSuccess
        if (!ok) {
            raw.fill(0)
            runCatching { tmp.delete() }
            return null
        }
        // A fresh key over any pre-existing memory means
        // that memory's hashes are orphaned: always
        // signal rotation; the caller logs only when
        // memory actually existed. A failed re-mint
        // leaves no key file, so the next mint signals
        // rotation too — the pending state is the
        // missing file itself.
        return Material(raw, rotated = true)
    }

    /**
     * Switch off / Reset: key file, tmp and the Keystore
     * entry all go. True only when all are verifiably
     * absent, so the caller can retry on failure.
     */
    fun delete(): Boolean {
        val filesOk = deleteKeyFiles()
        val aliasOk = runCatching { backend.deleteAlias() }
            .getOrDefault(false)
        return filesOk && aliasOk
    }

    private fun deleteKeyFiles(): Boolean {
        val tmp = File(keyFile.parentFile, keyFile.name + ".tmp")
        runCatching { keyFile.delete() }
        runCatching { tmp.delete() }
        return !keyFile.exists() && !tmp.exists()
    }

    companion object {
        const val KEY_BYTES = 32
    }
}

/** The Keystore entry is gone: rotate (§12.3.14). */
internal class MissingQueryKeyAliasException :
    Exception("query key alias missing")

/** Key file is not a wrapped key: rotate. */
internal class DamagedQueryKeyFileException(
    message: String,
) : Exception(message)

/** Wrapped by another phone's key: rotate (§12.3.14). */
internal class BadQueryKeyCiphertextException :
    Exception("query key unwrap tag mismatch")

/**
 * Wrap backend seam so the error split is JVM-testable
 * with a fake; production is Android Keystore below.
 */
internal interface QueryKeyWrapBackend {
    fun wrap(raw: ByteArray): String
    fun unwrap(text: String): ByteArray
    fun deleteAlias(): Boolean
}

internal class AndroidQueryKeyWrapBackend : QueryKeyWrapBackend {
    override fun wrap(raw: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey(create = true))
        val data = cipher.doFinal(raw)
        return JSONObject()
            .put("v", 1)
            .put(
                "iv",
                Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
            )
            .put(
                "data",
                Base64.encodeToString(data, Base64.NO_WRAP),
            )
            .toString()
    }

    override fun unwrap(text: String): ByteArray {
        val json = runCatching { JSONObject(text) }.getOrElse {
            throw DamagedQueryKeyFileException("not json")
        }
        if (json.optInt("v") != 1) {
            throw DamagedQueryKeyFileException("bad version")
        }
        val iv = decode(json.optString("iv"))
        val data = decode(json.optString("data"))
        val cipher = Cipher.getInstance(TRANSFORM)
        // Lookup only: unwrap must not auto-create the
        // alias, or "entry gone" becomes indistinguishable
        // from "wrong key" (review A-4).
        cipher.init(
            Cipher.DECRYPT_MODE,
            keystoreKey(create = false),
            GCMParameterSpec(GCM_TAG_BITS, iv),
        )
        return try {
            cipher.doFinal(data)
        // detekt: rethrown as typed rotation signal
        } catch (_: AEADBadTagException) {
            throw BadQueryKeyCiphertextException()
        }
    }

    override fun deleteAlias(): Boolean {
        val keyStore = KeyStore.getInstance(KEYSTORE)
        keyStore.load(null)
        if (keyStore.containsAlias(ALIAS)) {
            keyStore.deleteEntry(ALIAS)
        }
        return !keyStore.containsAlias(ALIAS)
    }

    private fun decode(value: String): ByteArray =
        runCatching {
            Base64.decode(value, Base64.NO_WRAP)
        }.getOrElse {
            throw DamagedQueryKeyFileException("bad base64")
        }

    private fun keystoreKey(create: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE)
        keyStore.load(null)
        val existing = keyStore.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        if (!create) throw MissingQueryKeyAliasException()
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, KEYSTORE,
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
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        const val ALIAS = "dikciz-query-prior-wrap-v1"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
