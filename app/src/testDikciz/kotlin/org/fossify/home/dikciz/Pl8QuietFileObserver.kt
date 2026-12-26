package org.fossify.home.dikciz

import android.os.FileObserver
import java.io.File
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/**
 * A file watcher that watches nothing, for tests that start many launchers. Robolectric's own shadow opens one inotify
 * instance per watcher and never closes it, so a few dozen launchers use up the machine's per-user limit; it also
 * refuses a folder that does not exist yet. Android does neither.
 */
@Implements(FileObserver::class)
@Suppress("unused", "UNUSED_PARAMETER")
class Pl8QuietFileObserver {
    @Implementation
    protected fun __constructor__(path: String, mask: Int) = Unit

    @Implementation
    protected fun __constructor__(files: List<File>, mask: Int) = Unit

    @Implementation
    protected fun startWatching() = Unit

    @Implementation
    protected fun stopWatching() = Unit

    @Implementation
    protected fun finalize() = Unit
}
