package org.fossify.home.dikciz

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * P1-T0 pure-JVM storage/path seam.
 *
 * Everything [HomeConfigStore], [DikcizBackups] and
 * [DikcizHtmlWidgetLibrary] need from Android to resolve paths:
 * the shared-storage root (parent of `Frecency/`), the app-private
 * files directory, whether shared storage is currently accessible,
 * and how to open a bundled asset. Production builds this from a
 * [Context] via [fromContext] with zero behavior change; JVM tests
 * construct it directly against a `TemporaryFolder`, so backup
 * round-trips, library quarantine and last-good fallback run
 * deterministically with no Robolectric/Mockito dependency. P3b's
 * storage-mode resolver plugs into this same seam.
 *
 * [isOverrideRoot] preserves the old `storageRootOverride`
 * semantics: a staged/test root is not the live home, so restore
 * blocking, undo journaling and external-edit journaling stay off
 * for it.
 */
internal class HomeStorageEnvironment(
    val sharedStorageRoot: File,
    val appPrivateFilesDir: File,
    val hasSharedStorageAccess: () -> Boolean,
    val openAsset: (String) -> InputStream = { name ->
        throw IOException("bundled asset unavailable without a Context: $name")
    },
    val isOverrideRoot: Boolean = false,
) {
    /** Same environment rooted at a staged/test shared-storage root. */
    fun withSharedStorageRoot(root: File): HomeStorageEnvironment =
        HomeStorageEnvironment(
            sharedStorageRoot = root,
            appPrivateFilesDir = appPrivateFilesDir,
            hasSharedStorageAccess = hasSharedStorageAccess,
            openAsset = openAsset,
            isOverrideRoot = true,
        )

    companion object {
        @Suppress("DEPRECATION")
        fun fromContext(
            context: Context,
            sharedStorageRootOverride: File? = null,
        ): HomeStorageEnvironment = HomeStorageEnvironment(
            sharedStorageRoot = sharedStorageRootOverride
                ?: Environment.getExternalStorageDirectory(),
            appPrivateFilesDir = context.filesDir,
            hasSharedStorageAccess = {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    context.checkSelfPermission(
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    ) == PackageManager.PERMISSION_GRANTED
                } else {
                    Environment.isExternalStorageManager()
                }
            },
            openAsset = { name -> context.assets.open(name) },
            isOverrideRoot = sharedStorageRootOverride != null,
        )
    }
}

/**
 * Pure-JVM replacement for `android.util.AtomicFile` on the config,
 * backup and widget-library paths, so those paths run in JVM unit
 * tests (the Android stub throws). Write semantics are at least as
 * strong: bytes land in a sibling temp file, are fsynced, then
 * renamed over the target, so a crash mid-write leaves the previous
 * file byte-identical instead of only a `.bak` copy. Reads still
 * honour a legacy `.bak` left by an older build's interrupted
 * AtomicFile write when the target itself is missing, and deletes
 * remove both, so mixed-version state converges.
 */
internal object DikcizAtomicFiles {
    fun exists(file: File): Boolean =
        file.isFile || File(file.path + ".bak").isFile

    fun readBytes(file: File): ByteArray {
        val source = if (file.isFile) file else File(file.path + ".bak")
        return FileInputStream(source).use { it.readBytes() }
    }

    fun readBounded(file: File, maximum: Int): ByteArray {
        val source = if (file.isFile) file else File(file.path + ".bak")
        return FileInputStream(source).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size().toLong() + count > maximum) {
                    throw IOException("file exceeds its size cap: ${file.name}")
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    }

    fun write(file: File, data: ByteArray) {
        val parent = file.absoluteFile.parentFile
            ?: throw IOException("no parent directory for ${file.path}")
        if (!parent.isDirectory && !parent.mkdirs()) {
            throw IOException("could not create ${parent.path}")
        }
        val temporary = File(parent, file.name + ".tmp-" + System.nanoTime())
        try {
            FileOutputStream(temporary).use { output ->
                output.write(data)
                output.flush()
                output.fd.sync()
            }
            if (!temporary.renameTo(file)) {
                // Some filesystems refuse rename-over-existing;
                // fall back to delete-then-rename (the temp copy is
                // already durable, so the window is rename-only).
                if (file.exists() && !file.delete()) {
                    throw IOException("could not replace ${file.path}")
                }
                if (!temporary.renameTo(file)) {
                    throw IOException("could not publish ${file.path}")
                }
            }
            File(file.path + ".bak").delete()
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    fun delete(file: File) {
        file.delete()
        File(file.path + ".bak").delete()
    }
}
