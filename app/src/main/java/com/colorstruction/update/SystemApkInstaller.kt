package com.colorstruction.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/** [ApkInstaller] backed by a real [PackageInstaller] session. */
class SystemApkInstaller(private val context: Context) : ApkInstaller {

    private val installer: PackageInstaller get() = context.packageManager.packageInstaller

    override fun hasInstallPermission(): Boolean =
        context.packageManager.canRequestPackageInstalls()

    override fun sessionExists(sessionId: Int): Boolean = try {
        installer.getSessionInfo(sessionId) != null
    } catch (_: Exception) {
        // A lookup error does not prove the session is gone. Let the watchdog handle it.
        true
    }

    override suspend fun abandonSession(sessionId: Int) {
        withContext(Dispatchers.IO) { abandon(sessionId) }
    }

    private fun abandon(sessionId: Int) {
        runCatching { installer.abandonSession(sessionId) }
    }

    override suspend fun startInstall(file: File, beforeCommit: (Int) -> Unit): InstallStart = withContext(Dispatchers.IO) {
        if (!hasInstallPermission()) return@withContext InstallStart.NeedsPermission
        val sessionId = try {
            installer.createSession(sessionParams())
        } catch (e: Exception) {
            throw UpdateError.Install(e.message, e)
        }
        try {
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { input ->
                    session.openWrite(APK_NAME, 0, file.length()).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                        session.fsync(output)
                    }
                }
                ensureActive()
                beforeCommit(sessionId)
                ensureActive()
                session.commit(confirmationIntent(sessionId).intentSender)
            }
        } catch (e: CancellationException) {
            abandon(sessionId)
            throw e
        } catch (e: Exception) {
            abandon(sessionId)
            throw UpdateError.Install(e.message, e)
        }
        InstallStart.Committed
    }

    private fun sessionParams(): PackageInstaller.SessionParams =
        PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }

    private fun confirmationIntent(sessionId: Int): PendingIntent {
        val intent = Intent(context, UpdateInstallReceiver::class.java)
            .putExtra(UpdateInstallReceiver.EXTRA_SESSION_ID, sessionId)
        // The system installer fills the status extras into the intent, so it must stay mutable.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(context, sessionId, intent, flags)
    }

    private companion object {
        const val APK_NAME = "base.apk"
    }
}
