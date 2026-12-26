package org.fossify.home.dikciz

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID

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
 *
 * [privateHomeName] is set when this install keeps its home in
 * app-private storage ([DikcizStoragePlace.Private]):
 * [sharedStorageRoot] is then the private files directory, the
 * home folder has that name, and no permission is needed. It is
 * null for the shared `Frecency/` (or legacy `Dikciz/`) folder.
 */
internal class HomeStorageEnvironment(
    val sharedStorageRoot: File,
    val appPrivateFilesDir: File,
    val hasSharedStorageAccess: () -> Boolean,
    val openAsset: (String) -> InputStream = { name ->
        throw IOException("bundled asset unavailable without a Context: $name")
    },
    val isOverrideRoot: Boolean = false,
    val privateHomeName: String? = null,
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
        fun fromContext(
            context: Context,
            sharedStorageRootOverride: File? = null,
        ): HomeStorageEnvironment {
            val private = sharedStorageRootOverride == null &&
                DikcizInstallState.storagePlace(context) == DikcizStoragePlace.Private
            return HomeStorageEnvironment(
                sharedStorageRoot = sharedStorageRootOverride
                    ?: if (private) context.filesDir else Environment.getExternalStorageDirectory(),
                appPrivateFilesDir = context.filesDir,
                hasSharedStorageAccess = if (private) {
                    { true }
                } else {
                    { DikcizInstallState.hasAllFilesAccess(context) }
                },
                openAsset = { name -> context.assets.open(name) },
                isOverrideRoot = sharedStorageRootOverride != null,
                privateHomeName = DikcizInstallState.PRIVATE_HOME_DIRECTORY.takeIf { private },
            )
        }
    }
}

/**
 * Pure-JVM replacement for `android.util.AtomicFile` on the config,
 * backup and widget-library paths, so those paths run in JVM unit
 * tests (the Android stub throws). Bytes land in a sibling temp
 * file, are fsynced, then renamed over the target, so a crash
 * mid-write leaves the previous file byte-identical instead of
 * only a `.bak` copy. Reads still honour a legacy `.bak` left by
 * an older build's interrupted AtomicFile write when the target
 * itself is missing, and deletes remove both, so mixed-version
 * state converges.
 *
 * Temp-file contract (review B2): temps are named
 * `<name>.tmp-<uuid>` (unpredictable, unlike the earlier nanoTime
 * suffix) and every consumer that enumerates a directory —
 * widget-package validation, backup archiving/restoring, the
 * configuration fingerprint — must treat [isTemporaryFile] names
 * as invisible, so a crash-orphaned temp can never quarantine a
 * package or leak into a backup. [cleanupOrphanedTemporaries]
 * removes orphans once they are old enough that no live write
 * can still own them. Rename durability: the temp is fsynced
 * before publish and the parent directory is fsynced after,
 * best-effort where the filesystem supports directory channels
 * (shared storage may refuse; that refusal is not a write
 * failure, but it does mean rename durability there rests on the
 * filesystem, exactly as it did for AtomicFile).
 */
internal object DikcizAtomicFiles {
    /**
     * Orphans younger than this may belong to a live concurrent
     * write and are only ignored, never deleted, by cleanup.
     */
    const val ORPHAN_CLEANUP_AGE_MILLISECONDS = 10 * 60 * 1000L

    // <name>.tmp-<digits> is the pre-fix nanoTime form; orphans
    // from that build must stay invisible too. <name>.tmp-old-<uuid>
    // is the displaced previous file during a recoverable
    // rename-over fallback (see publish).
    private val TEMPORARY_NAME = Regex(
        """.+\.tmp-(?:\d+|[0-9a-fA-F-]{36})""" +
            """|.+\.tmp-old-[0-9a-fA-F-]{36}""",
    )

    fun isTemporaryFile(file: File): Boolean =
        TEMPORARY_NAME.matches(file.name)

    fun isTemporaryName(name: String): Boolean =
        TEMPORARY_NAME.matches(name)

    /**
     * Delete crash-orphaned temps directly inside [directory]
     * that are older than [ORPHAN_CLEANUP_AGE_MILLISECONDS].
     * Best-effort and never throws: an undeletable orphan stays
     * invisible to validators/archivers via [isTemporaryFile], so
     * cleanup failure is untidiness, not a brick.
     */
    fun cleanupOrphanedTemporaries(
        directory: File,
        nowMilliseconds: Long = System.currentTimeMillis(),
    ) {
        val cutoff = nowMilliseconds - ORPHAN_CLEANUP_AGE_MILLISECONDS
        directory.listFiles().orEmpty().forEach { file ->
            if (file.isFile && isTemporaryFile(file) &&
                file.lastModified() in 1..cutoff
            ) {
                runCatching { file.delete() }
            }
        }
    }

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
        val temporary = File(parent, file.name + ".tmp-" + UUID.randomUUID())
        try {
            FileOutputStream(temporary).use { output ->
                output.write(data)
                output.flush()
                output.fd.sync()
            }
            publish(temporary, file)
            File(file.path + ".bak").delete()
            syncDirectory(parent)
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    /**
     * Rename [temporary] over [file] without ever destroying the
     * previous file before its replacement is in place (B2):
     * atomic move where supported, plain rename next, and as a
     * last resort displace the old file to a `.tmp-old-<uuid>`
     * sibling, rename the temp in, then delete the displaced
     * copy — restoring it if the rename-in fails. A crash inside
     * that last window leaves the previous bytes recoverable in
     * the displaced sibling (and invisible to validators via
     * [isTemporaryFile]) instead of gone.
     */
    private fun publish(temporary: File, file: File) {
        val movedAtomically = runCatching {
            Files.move(
                temporary.toPath(),
                file.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        }.isSuccess
        if (movedAtomically || temporary.renameTo(file)) return
        if (!file.exists()) {
            throw IOException("could not publish ${file.path}")
        }
        val displaced = File(
            file.absoluteFile.parentFile,
            file.name + ".tmp-old-" + UUID.randomUUID(),
        )
        if (!file.renameTo(displaced)) {
            throw IOException("could not replace ${file.path}")
        }
        if (!temporary.renameTo(file)) {
            // Restore the previous file; if even that fails, the
            // displaced sibling keeps its bytes for manual recovery.
            displaced.renameTo(file)
            throw IOException("could not publish ${file.path}")
        }
        displaced.delete()
    }

    /** Best-effort parent-directory fsync after a rename. */
    private fun syncDirectory(directory: File) {
        runCatching {
            FileChannel.open(directory.toPath(), StandardOpenOption.READ)
                .use { channel -> channel.force(true) }
        }
    }

    fun delete(file: File) {
        file.delete()
        File(file.path + ".bak").delete()
    }
}
