package com.colorstruction.update

import java.io.File

/** Outcome of asking [ApkInstaller] to install a downloaded APK. */
sealed interface InstallStart {
    /** A [PackageInstaller][android.content.pm.PackageInstaller] session was committed. */
    data object Committed : InstallStart

    /** The user has not allowed this app to install packages yet. */
    data object NeedsPermission : InstallStart
}

/** Installs a downloaded APK; swapped for a fake in tests. */
interface ApkInstaller {
    /** True when the "install unknown apps" permission is granted for this app. */
    fun hasInstallPermission(): Boolean

    /** True when [sessionId] is still known to the system (including while awaiting confirmation). */
    fun sessionExists(sessionId: Int): Boolean

    /** Best-effort cancellation; a session that has already finished cannot be undone. */
    suspend fun abandonSession(sessionId: Int)

    /**
     * Writes [file] into a `PackageInstaller` session and calls [beforeCommit] with its ID before
     * the installer can deliver a status to [UpdateInstallReceiver]. Throws [UpdateError] when
     * the session could not be prepared or committed.
     */
    suspend fun startInstall(file: File, beforeCommit: (Int) -> Unit): InstallStart
}
