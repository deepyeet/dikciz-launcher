package org.fossify.home.dikciz

/**
 * The application every Robolectric test runs in unless it says otherwise: an install that was already in use, so
 * its home is in shared storage and Power mode is on (the behaviour the tests written before PL-8 describe). Tests
 * about new installs clear the record and decide again.
 */
internal class ExistingInstallApplication : DikcizApplication() {
    override fun onCreate() {
        DikcizInstallState.preferences(this).edit()
            .putString("storagePlace", DikcizStoragePlace.Shared.key)
            .putBoolean("powerMode", true)
            .commit()
        super.onCreate()
    }
}
