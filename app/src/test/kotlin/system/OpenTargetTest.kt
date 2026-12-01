package io.github.gloriouslegacy.ytdownloader.system

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import org.junit.Test
import kotlin.test.assertEquals

// F8·F10: 기록 행·완료 항목을 탭했을 때 열 대상
class OpenTargetTest {
    private val fileUri = "content://media/external/video/media/7"
    private val single = Location("Movies/ytDownloader/a [x].mp4", fileUri)
    private val playlist = Location("Movies/ytDownloader/My List/", null)

    private fun entry(
        location: Location?,
        failure: FailureReason? = null,
    ) = HistoryEntry(1, "t", "https://youtu.be/x", Format.BEST, 0, failure, location)

    @Test
    fun singleDoneOpensFile() {
        assertEquals(OpenTarget.File(fileUri), OpenTarget.of(entry(single)))
        assertEquals(OpenTarget.File(fileUri), OpenTarget.of(NotificationSpec.Done("t", single).location))
    }

    @Test
    fun playlistOpensFolder() {
        assertEquals(OpenTarget.Folder(playlist.path), OpenTarget.of(entry(playlist)))
    }

    @Test
    fun failedOpensNothing() {
        assertEquals(OpenTarget.None, OpenTarget.of(entry(null, FailureReason.NoSpace)))
        assertEquals(OpenTarget.None, OpenTarget.of(entry(single, FailureReason.Partial(1, 3))))
    }

    @Test
    fun doneWithoutUriOpensFolder() {
        val done = ItemState.Done(alreadyExists = true, location = Location("Music/ytDownloader/b.mp3", null))
        assertEquals(OpenTarget.Folder("Music/ytDownloader/b.mp3"), OpenTarget.of(done.location))
    }
}
