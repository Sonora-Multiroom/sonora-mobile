package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CannotPlayTest {
    private fun unplayable(uri: String, origin: SourceOrigin = SourceOrigin.Kept) =
        source("s", origin = origin, uri = uri).copy(playable = false)

    @Test
    fun aPlayableSourceHasNoReason() = assertNull(cannotPlay(source("s", uri = "radiobrowser://u1")))

    @Test
    fun aStationMeansRadioIsNotRunningWhateverItsOrigin() {
        for (origin in SourceOrigin.entries) {
            assertEquals(CannotPlay.RadioNotRunning, cannotPlay(unplayable("radiobrowser://u1", origin)), origin.name)
        }
    }

    @Test
    fun anyOtherSourceHasTheOtherReason() {
        for (uri in listOf("http://x", "nothing://x", "/a.mp3")) {
            assertEquals(CannotPlay.Other, cannotPlay(unplayable(uri)), uri)
        }
    }
}
