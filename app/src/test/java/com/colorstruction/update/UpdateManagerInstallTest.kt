package com.colorstruction.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Tests for the download/install half of [UpdateManager]: the state must never stay stuck. */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateManagerInstallTest {

    private val source = FakeReleaseSource()
    private val installer = FakeInstaller()
    private lateinit var apk: File
    private lateinit var downloader: FakeDownloader

    @Before
    fun setUp() {
        apk = File.createTempFile("ColorStruction-update", ".apk").apply { writeBytes(ByteArray(16)) }
        downloader = FakeDownloader(apk)
        source.response = { FAKE_RELEASE }
    }

    private fun TestScope.build(): UpdateManager = UpdateManager(
        currentVersionName = "0.1.0",
        releaseSource = source,
        downloader = downloader,
        installer = installer,
        scope = backgroundScope,
    )

    private fun TestScope.record(manager: UpdateManager): List<UpdateState> {
        val states = mutableListOf<UpdateState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.state.collect { states += it }
        }
        return states
    }

    private fun TestScope.install(manager: UpdateManager) {
        manager.check()
        runCurrent()
        manager.downloadAndInstall()
        runCurrent()
    }

    @Test
    fun `download progress is reported and ends in installing`() = runTest {
        val manager = build()
        val states = record(manager)

        manager.check()
        runCurrent()
        manager.downloadAndInstall()
        assertEquals(UpdateState.Downloading(FAKE_RELEASE, 0f), manager.state.value)

        runCurrent()

        assertTrue(states.any { it is UpdateState.Downloading && it.progress > 0f })
        assertEquals(UpdateState.Installing(FAKE_RELEASE, FakeInstaller.SESSION_ID), manager.state.value)
        assertEquals("v0.2.0", downloader.lastTag)
    }

    @Test
    fun `user cancelling the install dialog returns to available without an error`() = runTest {
        val manager = build()
        install(manager)
        manager.onInstallResult(FakeInstaller.SESSION_ID, InstallResult.Cancelled)

        assertEquals(UpdateState.Available(FAKE_RELEASE), manager.state.value)
    }

    @Test
    fun `dismissed install dialog without callback does not leave installing`() = runTest {
        val manager = build()
        install(manager)
        manager.onInstallResult(FakeInstaller.SESSION_ID, InstallResult.AwaitingUserConfirmation)

        manager.onAppResumed()
        assertTrue(manager.state.value is UpdateState.Installing)
        advanceTimeBy(UpdateManager.CONFIRMATION_GRACE_MS)
        runCurrent()

        assertEquals(UpdateState.Available(FAKE_RELEASE), manager.state.value)
        assertEquals(listOf(FakeInstaller.SESSION_ID), installer.abandonedSessions)
    }

    @Test
    fun `install success resets to idle`() = runTest {
        val manager = build()
        install(manager)

        manager.onInstallResult(FakeInstaller.SESSION_ID, InstallResult.Installed)

        assertEquals(UpdateState.Idle, manager.state.value)
    }

    @Test
    fun `installer abort leaves the installing state and keeps the release`() = runTest {
        val manager = build()
        install(manager)

        manager.onInstallResult(FakeInstaller.SESSION_ID, InstallResult.Failed("installation cancelled"))

        val state = manager.state.value as UpdateState.Failed
        assertTrue(state.reason is UpdateError.Install)
        assertEquals(FAKE_RELEASE, state.release)
    }

    @Test
    fun `signature conflict becomes a signature mismatch error`() = runTest {
        val manager = build()
        install(manager)

        manager.onInstallResult(
            FakeInstaller.SESSION_ID,
            InstallResult.Failed(
                "INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package com.colorstruction " +
                    "signatures do not match newer version; ignoring!",
            ),
        )

        val state = manager.state.value as UpdateState.Failed
        assertEquals(UpdateError.SignatureMismatch, state.reason)
        assertEquals(FAKE_RELEASE, state.release)
    }

    @Test
    fun `resume with a dead session falls back to available`() = runTest {
        installer.sessionExists = false
        val manager = build()
        install(manager)

        manager.onAppResumed()
        assertTrue(manager.state.value is UpdateState.Installing)
        advanceTimeBy(UpdateManager.CONFIRMATION_GRACE_MS)
        runCurrent()

        assertEquals(UpdateState.Available(FAKE_RELEASE), manager.state.value)
    }

    @Test
    fun `watchdog abandons a silent install without a resume`() = runTest {
        val manager = build()
        install(manager)

        advanceTimeBy(UpdateManager.INSTALL_TIMEOUT_MS)
        runCurrent()

        assertEquals(UpdateState.Available(FAKE_RELEASE), manager.state.value)
        assertEquals(listOf(FakeInstaller.SESSION_ID), installer.abandonedSessions)
    }

    @Test
    fun `resume keeps installing while the session is alive`() = runTest {
        val manager = build()
        install(manager)

        advanceTimeBy(1_000)
        manager.onAppResumed()

        assertEquals(UpdateState.Installing(FAKE_RELEASE, FakeInstaller.SESSION_ID), manager.state.value)
    }

    @Test
    fun `granting the install permission resumes the install`() = runTest {
        installer.permissionGranted = false
        val manager = build()
        install(manager)
        assertEquals(UpdateState.NeedsInstallPermission(FAKE_RELEASE), manager.state.value)

        installer.permissionGranted = true
        manager.onAppResumed()
        manager.onAppResumed()
        runCurrent()

        assertEquals(UpdateState.Installing(FAKE_RELEASE, FakeInstaller.SESSION_ID), manager.state.value)
        assertEquals(2, installer.starts)
    }

    @Test
    fun `cancel abandons the old session and ignores its pending and final callbacks during retry`() = runTest {
        val manager = build()
        install(manager)
        val oldSession = FakeInstaller.SESSION_ID
        var dialogs = 0

        manager.cancel()
        manager.cancel()
        manager.onInstallResult(oldSession, InstallResult.AwaitingUserConfirmation) { dialogs++ }
        assertEquals(UpdateState.Available(FAKE_RELEASE), manager.state.value)

        manager.downloadAndInstall()
        runCurrent()
        val newSession = oldSession + 1
        manager.onInstallResult(oldSession, InstallResult.AwaitingUserConfirmation) { dialogs++ }
        manager.onInstallResult(oldSession, InstallResult.Installed)
        manager.onInstallResult(oldSession, InstallResult.Cancelled)
        manager.onInstallResult(oldSession, InstallResult.Failed("old failure"))

        assertEquals(0, dialogs)
        assertEquals(listOf(oldSession), installer.abandonedSessions)
        assertEquals(UpdateState.Installing(FAKE_RELEASE, newSession), manager.state.value)

        manager.onInstallResult(newSession, InstallResult.AwaitingUserConfirmation) { dialogs++ }
        manager.onInstallResult(newSession, InstallResult.AwaitingUserConfirmation) { dialogs++ }
        assertEquals(1, dialogs)
    }

    @Test
    fun `callbacks arriving inside commit are handled before installer returns`() = runTest {
        val manager = build()
        var dialogs = 0
        installer.onCommit = { session ->
            manager.onInstallResult(session, InstallResult.AwaitingUserConfirmation) { dialogs++ }
            manager.onInstallResult(session, InstallResult.Installed)
        }

        install(manager)
        advanceTimeBy(UpdateManager.INSTALL_TIMEOUT_MS)
        runCurrent()

        assertEquals(1, dialogs)
        assertEquals(UpdateState.Idle, manager.state.value)
        assertTrue(installer.abandonedSessions.isEmpty())
    }

    @Test
    fun `cancelled preparation cannot claim the session after a new install starts`() = runTest {
        val manager = build()
        val finishPreparing = CompletableDeferred<Unit>()
        val committed = mutableListOf<Int>()
        installer.onPrepare = { session ->
            if (session == FakeInstaller.SESSION_ID) {
                withContext(NonCancellable) { finishPreparing.await() }
            }
        }
        installer.onCommit = { committed += it }

        install(manager)
        assertTrue(manager.state.value is UpdateState.Downloading)
        manager.cancel()
        manager.downloadAndInstall()
        runCurrent()
        finishPreparing.complete(Unit)
        runCurrent()

        val newSession = FakeInstaller.SESSION_ID + 1
        assertEquals(listOf(newSession), committed)
        assertEquals(UpdateState.Installing(FAKE_RELEASE, newSession), manager.state.value)
    }

    @Test
    fun `final result wins over resume grace when system already removed the session`() = runTest {
        val manager = build()
        install(manager)
        installer.sessionExists = false

        manager.onAppResumed()
        manager.onInstallResult(FakeInstaller.SESSION_ID, InstallResult.Installed)
        advanceTimeBy(UpdateManager.CONFIRMATION_GRACE_MS)
        runCurrent()

        assertEquals(UpdateState.Idle, manager.state.value)
        assertTrue(installer.abandonedSessions.isEmpty())
    }

    @Test
    fun `pending confirmation replaces the watchdog deadline`() = runTest {
        val manager = build()
        install(manager)
        advanceTimeBy(UpdateManager.INSTALL_TIMEOUT_MS - 1)

        manager.onInstallResult(FakeInstaller.SESSION_ID, InstallResult.AwaitingUserConfirmation)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(manager.state.value is UpdateState.Installing)

        advanceTimeBy(UpdateManager.INSTALL_TIMEOUT_MS - 1)
        runCurrent()
        assertEquals(UpdateState.Available(FAKE_RELEASE), manager.state.value)
    }

    @Test
    fun `failing to open the confirmation dialog abandons the current session`() = runTest {
        val manager = build()
        install(manager)

        manager.onInstallResult(FakeInstaller.SESSION_ID, InstallResult.AwaitingUserConfirmation) {
            throw IllegalStateException("cannot show dialog")
        }
        runCurrent()

        val state = manager.state.value as UpdateState.Failed
        assertTrue(state.reason is UpdateError.Install)
        assertEquals(FAKE_RELEASE, state.release)
        assertEquals(listOf(FakeInstaller.SESSION_ID), installer.abandonedSessions)
    }

    @Test
    fun `download exception becomes a failure`() = runTest {
        downloader.failure = UpdateError.Download("boom")
        val manager = build()
        install(manager)

        val state = manager.state.value as UpdateState.Failed
        assertTrue(state.reason is UpdateError.Download)
        assertEquals(FAKE_RELEASE, state.release)
    }

    @Test
    fun `install exception becomes a failure`() = runTest {
        installer.startFailure = UpdateError.Install("no session")
        val manager = build()
        install(manager)

        val state = manager.state.value as UpdateState.Failed
        assertTrue(state.reason is UpdateError.Install)
        assertEquals(FAKE_RELEASE, state.release)
    }
}
