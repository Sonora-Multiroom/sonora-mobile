package sonora.multiroom.mobile.ui.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedDraftsTest {
    private val draft = SharedDraft("https://x.org/a", target = null, message = null, exitOnClose = true)

    @Test
    fun idsStartAtTheClockAndIncrease() {
        val drafts = SharedDrafts(now = { 5_000L })
        val first = drafts.put(draft)
        val second = drafts.put(draft)
        assertEquals(5_000L, first)
        assertTrue(second > first)
    }

    @Test
    fun aDraftIsTakenOnce() {
        val drafts = SharedDrafts(now = { 1L })
        val id = drafts.put(draft)
        assertEquals(draft, drafts.take(id))
        assertNull(drafts.take(id))
    }

    @Test
    fun exitOnCloseIsStillKnownAfterTheDraftWasTaken() {
        val drafts = SharedDrafts(now = { 1L })
        val exits = drafts.put(draft)
        val stays = drafts.put(draft.copy(exitOnClose = false))
        drafts.take(exits)
        assertTrue(drafts.exitsOnClose(exits))
        assertFalse(drafts.exitsOnClose(stays))
    }

    @Test
    fun anUnknownIdHasNoDraftAndDoesNotExit() {
        val drafts = SharedDrafts(now = { 1L })
        assertNull(drafts.take(99))
        assertFalse(drafts.exitsOnClose(99))
    }

    @Test
    fun aRestoredScreenCanSayAgainThatItExitsOnClose() {
        val drafts = SharedDrafts(now = { 1L })
        drafts.rememberExitOnClose(42)
        assertTrue(drafts.exitsOnClose(42))
    }
}
