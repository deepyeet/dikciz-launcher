package org.fossify.home.dikciz

import android.content.Context
import android.os.Looper
import java.io.IOException
import java.lang.ref.SoftReference

/**
 * Loads the bundled embedding student once per
 * process, never parsing on the main thread. Held in
 * a [SoftReference]: under memory pressure it is
 * dropped and the next worker call loads it again, so
 * the first suggestion pass already has it. Any
 * failure reads as no student (that tier abstains),
 * logs one line with the error class, and retries
 * next time; nothing else is affected.
 */
internal object DikcizEmbeddingStudentAssets {
    const val ASSET = "categories/embedding-student-v1.bin"

    @Volatile
    private var cached: SoftReference<DikcizEmbeddingStudent>? =
        null

    fun forCurrentThread(
        context: Context,
        log: (String) -> Unit = {},
    ): DikcizEmbeddingStudent? {
        cached?.get()?.let { return it }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return null
        }
        return load(log) {
            context.assets.open(ASSET).use { it.readBytes() }
        }
    }

    /** Worker threads only. */
    @Synchronized
    fun load(
        log: (String) -> Unit = {},
        readAsset: () -> ByteArray,
    ): DikcizEmbeddingStudent? {
        cached?.get()?.let { return it }
        val student = try {
            DikcizEmbeddingStudent.parse(readAsset())
        } catch (exception: IOException) {
            log(exception::class.java.simpleName)
            null
        } catch (exception: IllegalArgumentException) {
            log(exception::class.java.simpleName)
            null
        }
        if (student != null) {
            cached = SoftReference(student)
        }
        return student
    }

    /** Tests only: forget the parsed student. */
    @Synchronized
    internal fun resetForTest() {
        cached = null
    }
}
