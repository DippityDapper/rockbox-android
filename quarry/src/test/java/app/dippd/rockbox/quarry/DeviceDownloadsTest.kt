package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.LocalFileException
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.data.DeviceDownloads
import app.dippd.rockbox.quarry.data.DeviceSaver
import app.dippd.rockbox.quarry.data.SavedFile
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.data.StreamItem
import app.dippd.rockbox.sdk.PluginSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDownloadsTest {
    private class MemorySettings : PluginSettings {
        val values = mutableMapOf<String, String>()
        override fun string(key: String): String? = values[key]
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
        override val changes: Flow<String> = emptyFlow()
    }

    private fun job(id: String, status: String) = JobOut(id = id, kind = "track", status = status, url = "https://x/$id", target = "device", title = "Song $id", fileAvailable = status == "done")

    private class Recorder {
        val saved = mutableListOf<String>()
        val reports = mutableListOf<Pair<String, String?>>()
        val files = mutableListOf<Pair<String, Long?>>()
    }

    private fun downloads(
        scope: CoroutineScope,
        settings: MemorySettings,
        recorder: Recorder,
        items: Flow<StreamItem> = emptyFlow(),
        fetch: suspend (String) -> JobOut = { error("not expected") },
        saveFile: suspend (JobOut) -> SavedFile = { j -> recorder.saved += j.id; SavedFile("Music/Rockbox/${j.id}.m4a", 40L + recorder.saved.size) },
    ) = DeviceDownloads(items, fetch, saveFile, settings, scope, { j, e -> recorder.reports += j.id to e?.userMessage }) { j, f -> recorder.files += j.id to f.mediaId }

    @Test
    fun aJobThatIsAlreadyDoneIsSavedRightAway() = runTest {
        val settings = MemorySettings()
        val recorder = Recorder()
        val device = downloads(backgroundScope, settings, recorder)
        device.watch(job("j1", "done"))
        runCurrent()
        assertEquals(listOf("j1"), recorder.saved)
        assertEquals(listOf("j1" to null), recorder.reports)
        assertEquals(listOf("j1" to 41L), recorder.files)
        assertEquals("", settings.values[DeviceDownloads.PENDING])
        assertTrue("j1" in device.saved.value)
    }

    @Test
    fun aFinishedJobIsSavedWhenItsEventArrives() = runTest {
        val settings = MemorySettings()
        val recorder = Recorder()
        val items = MutableSharedFlow<StreamItem>()
        val device = downloads(backgroundScope, settings, recorder, items)
        device.watch(job("j1", "queued"))
        runCurrent()
        assertEquals("j1", settings.values[DeviceDownloads.PENDING])
        assertTrue(recorder.saved.isEmpty())
        items.emit(StreamItem.Event(ServerEvent.Job(job("j1", "done"))))
        runCurrent()
        assertEquals(listOf("j1"), recorder.saved)
        items.emit(StreamItem.Event(ServerEvent.Job(job("j1", "done"))))
        runCurrent()
        assertEquals(listOf("j1"), recorder.saved)
    }

    @Test
    fun pendingJobsSurviveARestart() = runTest {
        val settings = MemorySettings()
        settings.values[DeviceDownloads.PENDING] = "j2"
        val recorder = Recorder()
        val items = MutableSharedFlow<StreamItem>()
        downloads(backgroundScope, settings, recorder, items, fetch = { id -> job(id, "done") })
        runCurrent()
        items.emit(StreamItem.Connected)
        runCurrent()
        assertEquals(listOf("j2"), recorder.saved)
        assertEquals("", settings.values[DeviceDownloads.PENDING])
        assertEquals("j2", settings.values[DeviceDownloads.SAVED])
    }

    @Test
    fun aFailedSaveIsReportedInPlainWords() = runTest {
        val settings = MemorySettings()
        val recorder = Recorder()
        val device = downloads(backgroundScope, settings, recorder, saveFile = { throw LocalFileException(DeviceSaver.CANT_SAVE) })
        device.watch(job("j3", "done"))
        runCurrent()
        assertEquals(listOf("j3" to DeviceSaver.CANT_SAVE), recorder.reports)
        assertTrue(device.saved.value.isEmpty())
    }
}
