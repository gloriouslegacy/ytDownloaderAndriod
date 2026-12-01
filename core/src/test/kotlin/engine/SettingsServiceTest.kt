package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeTextStore
import io.github.gloriouslegacy.ytdownloader.fakes.FixedClock
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.rules.CorruptCause
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsServiceTest {
    private val store = FakeTextStore()
    private val logger = RecordingLogger()

    private fun service() = SettingsService(store, FixedClock(), logger)

    @Test
    fun t9_2_savedSettingsSurviveRestart() =
        runTest {
            val first = service().apply { load() }
            val changed = { s: Settings -> s.copy(format = Format.MP3, maxN = 20, subsLang = "en-US", ytdlpLastCheck = 42L) }
            assertEquals(SettingsUpdate.Saved, first.update(changed))
            assertEquals(changed(Settings()), first.settings.value)

            val restarted = service().apply { load() }
            assertEquals(changed(Settings()), restarted.settings.value)
        }

    @Test
    fun t9_2_outOfRangeIsRejectedAndNotSaved() =
        runTest {
            val svc = service().apply { load() }
            val result = svc.update { it.copy(maxN = 0, subsLang = "x") }
            assertEquals(SettingsUpdate.Rejected(setOf(SettingsError.MaxNOutOfRange, SettingsError.SubsLangInvalid)), result)
            assertEquals(Settings(), svc.settings.value)
            assertEquals(emptyList<Pair<String, String>>(), store.writes)
        }

    @Test
    fun t9_2_writeFailureKeepsPreviousValue() =
        runTest {
            val svc = service().apply { load() }
            svc.update { it.copy(maxN = 7) }
            store.writeFailure = IoError.NoSpace
            assertEquals(SettingsUpdate.Failed(IoError.NoSpace), svc.update { it.copy(maxN = 9) })
            assertEquals(7, svc.settings.value.maxN)
            assertEquals(LogLevel.Warn, logger.entries.last().level)
            assertEquals(false, logger.entries.last().fields["ok"])
        }

    @Test
    fun t9_3_corruptFileGivesDefaultsAndBackup() =
        runTest {
            store.files[SettingsService.NAME] = "{not json"
            val svc = service().apply { load() }
            assertEquals(Settings(), svc.settings.value)
            assertEquals("{not json", store.files["settings.json.bak"])
            assertFalse(SettingsService.NAME in store.files)
            val line = logger.entries.single()
            assertEquals(LogLevel.Warn, line.level)
            assertEquals("store", line.fields["op"])
            assertEquals(CorruptCause.InvalidJson, line.fields["cause"])
        }

    @Test
    fun t9_3_missingFileGivesDefaultsWithoutBackup() =
        runTest {
            val svc = service().apply { load() }
            assertEquals(Settings(), svc.settings.value)
            assertEquals(emptyMap<String, String>(), store.files)
        }
}
