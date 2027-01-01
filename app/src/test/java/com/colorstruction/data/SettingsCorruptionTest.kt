package com.colorstruction.data

import android.app.Application
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercises the same DataStore delegate used at app startup. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SettingsCorruptionTest {

    @Test
    fun corruptedPreferencesRecoverToDefaultsAndAcceptWrites() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val settingsFile = context.preferencesDataStoreFile("settings")
        settingsFile.parentFile!!.mkdirs()
        // Truncated length-delimited protobuf field.
        settingsFile.writeBytes(byteArrayOf(0x0A, 0x04, 0x00))
        val repository = SettingsRepository.fromContext(context)

        assertEquals(AppSettings(), repository.settings.first())
        repository.setActivePalette(17L)
        assertEquals(17L, repository.settings.first().activePaletteId)
    }
}
