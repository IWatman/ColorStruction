package com.colorstruction.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Drives the in-app updater: check GitHub, download the APK, hand it to the installer and track
 * the install session.
 *
 * The state lives in memory only and every path — success, abort, exception, dead session,
 * timeout — leaves the progress states, so the UI indicator can never spin forever.
 *
 * @param currentVersionName the installed version, normally `BuildConfig.VERSION_NAME`.
 */
class UpdateManager(
    private val currentVersionName: String,
    private val releaseSource: ReleaseSource,
    private val downloader: ApkDownloader,
    private val installer: ApkInstaller,
    private val scope: CoroutineScope,
) {

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)

    /** Current updater state for the UI. */
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    // The UI and broadcast receiver run on the main thread; app-scope work runs on IO.
    private val lock = Any()
    private var operation = 0L
    private var work: Job? = null
    private var permissionApk: File? = null
    private var watchdog: Job? = null
    private var resumeGrace: Job? = null
    private var confirmationShown = false

    init {
        // A cached APK that is not newer than the installed build means the update already happened.
        scope.launch { runCatching { downloader.clearStale(currentVersionName) } }
    }

    /** Asks GitHub for the latest release: [UpdateState.Checking] → Available / UpToDate / Failed. */
    fun check(): Unit = synchronized(lock) {
        if (_state.value.isBusy) return
        startWork(UpdateState.Checking) { attempt ->
            val release = releaseSource.fetchLatestRelease()
            ifCurrent(attempt) {
                _state.value = if (isNewer(release.tag, currentVersionName)) {
                    UpdateState.Available(release)
                } else {
                    UpdateState.UpToDate
                }
            }
        }
    }

    /** Downloads the known release and starts installing it. */
    fun downloadAndInstall(): Unit = synchronized(lock) {
        if (_state.value.isBusy) return
        val release = _state.value.currentRelease ?: return
        startWork(UpdateState.Downloading(release, 0f)) { attempt ->
            var downloaded: File? = null
            downloader.download(release.apk, release.tag).collect { event ->
                when (event) {
                    is ApkDownloadEvent.Progress -> {
                        ifCurrent(attempt) {
                            _state.value = UpdateState.Downloading(release, event.fraction.coerceIn(0f, 1f))
                        }
                    }
                    is ApkDownloadEvent.Finished -> downloaded = event.file
                }
            }
            val file = downloaded ?: throw UpdateError.Download("the download produced no file")
            startInstall(attempt, release, file)
        }
    }

    /** Aborts the download or the install and falls back to [UpdateState.Available]. */
    fun cancel(): Unit = synchronized(lock) {
        val current = _state.value
        if (current is UpdateState.Installing) {
            finishInstall(current, UpdateState.Available(current.release), abandon = true)
            return
        }
        val next = when (current) {
            UpdateState.Checking -> UpdateState.Idle
            is UpdateState.Downloading -> UpdateState.Available(current.release)
            is UpdateState.NeedsInstallPermission -> UpdateState.Available(current.release)
            else -> return
        }
        operation++
        work?.cancel()
        work = null
        permissionApk = null
        _state.value = next
    }

    /**
     * Called from `MainActivity.onResume`. Gives a final callback time to arrive after returning
     * from the system dialog, and continues installing once permission was granted.
     */
    fun onAppResumed(): Unit = synchronized(lock) {
        when (val current = _state.value) {
            is UpdateState.Installing -> {
                if (resumeGrace == null && (confirmationShown || !installer.sessionExists(current.sessionId))) {
                    // The package installer may already have removed the session while its
                    // final broadcast is still queued for delivery.
                    resumeGrace = scheduleRecovery(current, CONFIRMATION_GRACE_MS)
                }
            }
            is UpdateState.NeedsInstallPermission -> {
                if (!installer.hasInstallPermission()) return
                val file = permissionApk
                if (file == null) {
                    _state.value = UpdateState.Available(current.release)
                } else {
                    startWork(UpdateState.Downloading(current.release, 1f)) { attempt ->
                        startInstall(attempt, current.release, file)
                    }
                }
            }
            else -> Unit
        }
    }

    /**
     * Reports the status from [UpdateInstallReceiver]. Only the current session can update state
     * or launch the dialog, and that check is atomic with the action.
     */
    fun onInstallResult(sessionId: Int, result: InstallResult, showConfirmation: () -> Unit = {}): Unit =
        synchronized(lock) {
            val current = _state.value as? UpdateState.Installing ?: return
            if (current.sessionId != sessionId) return
            when (result) {
                InstallResult.AwaitingUserConfirmation -> {
                    if (confirmationShown) return
                    confirmationShown = true
                    resumeGrace?.cancel()
                    resumeGrace = null
                    restartWatchdog(current)
                    try {
                        showConfirmation()
                    } catch (e: Exception) {
                        finishInstall(
                            current,
                            UpdateState.Failed(
                                e as? UpdateError ?: UpdateError.Install(e.message, e),
                                current.release,
                            ),
                            abandon = true,
                        )
                    }
                }
                InstallResult.Installed -> finishInstall(current, UpdateState.Idle)
                InstallResult.Cancelled -> finishInstall(current, UpdateState.Available(current.release))
                is InstallResult.Failed -> finishInstall(
                    current,
                    UpdateState.Failed(UpdateError.fromInstallFailure(result.message), current.release),
                )
            }
        }

    private fun startWork(initialState: UpdateState, block: suspend (Long) -> Unit) {
        val attempt = ++operation
        work?.cancel()
        permissionApk = null
        val nextWork = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block(attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ifCurrent(attempt) {
                    val failed = UpdateState.Failed(e.asUpdateError(), initialState.currentRelease)
                    val current = _state.value
                    if (current is UpdateState.Installing) {
                        finishInstall(current, failed, abandon = true)
                    } else {
                        _state.value = failed
                    }
                }
            }
        }
        work = nextWork
        _state.value = initialState
        nextWork.start()
    }

    private fun ifCurrent(attempt: Long, action: () -> Unit) {
        synchronized(lock) {
            if (attempt == operation) action()
        }
    }

    private suspend fun startInstall(attempt: Long, release: ReleaseInfo, file: File) {
        val result = installer.startInstall(file) { sessionId ->
            synchronized(lock) {
                if (attempt != operation) throw CancellationException("install request is no longer current")
                // Register before commit: the receiver may run before startInstall returns.
                val current = UpdateState.Installing(release, sessionId)
                restartWatchdog(current)
                _state.value = current
            }
        }
        when (result) {
            InstallStart.Committed -> Unit
            InstallStart.NeedsPermission -> ifCurrent(attempt) {
                permissionApk = file
                _state.value = UpdateState.NeedsInstallPermission(release)
            }
        }
    }

    private fun restartWatchdog(current: UpdateState.Installing) {
        watchdog?.cancel()
        watchdog = scheduleRecovery(current, INSTALL_TIMEOUT_MS)
    }

    private fun scheduleRecovery(current: UpdateState.Installing, timeoutMs: Long): Job = scope.launch {
        val timer = coroutineContext[Job]
        delay(timeoutMs)
        synchronized(lock) {
            // A cancelled timer can already have reached the lock when a callback replaces it.
            if (_state.value === current && (watchdog === timer || resumeGrace === timer)) {
                finishInstall(current, UpdateState.Available(current.release), abandon = true)
            }
        }
    }

    private fun finishInstall(current: UpdateState.Installing, nextState: UpdateState, abandon: Boolean = false) {
        operation++
        if (abandon) work?.cancel()
        work = null
        watchdog?.cancel()
        watchdog = null
        resumeGrace?.cancel()
        resumeGrace = null
        confirmationShown = false
        _state.value = nextState
        if (abandon) {
            scope.launch { installer.abandonSession(current.sessionId) }
        }
    }

    companion object {
        /** An install that produced no callback for this long is treated as dead. */
        const val INSTALL_TIMEOUT_MS = 2 * 60 * 1000L

        /** How long to wait after returning from the install dialog before giving up on it. */
        const val CONFIRMATION_GRACE_MS = 5_000L
    }
}

private fun Throwable.asUpdateError(): UpdateError =
    this as? UpdateError ?: UpdateError.Unknown(message, this)
