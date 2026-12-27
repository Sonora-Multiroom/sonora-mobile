package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShareIntentTest {
    private val send = "android.intent.action.SEND"
    private val view = "android.intent.action.VIEW"
    private val main = "android.intent.action.MAIN"

    private fun fields(
        action: String? = send,
        type: String? = "text/plain",
        text: CharSequence? = "https://x.org/a",
        shortcutId: String? = null,
        targetExtra: String? = null,
        launchedFromHistory: Boolean = false,
        restored: Boolean = false,
        coldStart: Boolean = true,
    ) = IntentFields(action, type, text, shortcutId, targetExtra, launchedFromHistory, restored, coldStart)

    @Test
    fun aSharedTextIsAShare() {
        assertEquals(IncomingShare("https://x.org/a", null, coldStart = true), readIncoming(fields()))
        assertEquals(IncomingShare("https://x.org/a", null, coldStart = false), readIncoming(fields(coldStart = false)))
    }

    @Test
    fun aRecreatedActivityOrARecentsRelaunchReadsNothing() {
        assertNull(readIncoming(fields(restored = true)))
        assertNull(readIncoming(fields(launchedFromHistory = true)))
        assertNull(readIncoming(fields(action = view, targetExtra = "k:room:a", restored = true)))
    }

    @Test
    fun anotherActionOrAnotherTypeIsNoShare() {
        assertNull(readIncoming(fields(action = main, type = null)))
        assertNull(readIncoming(fields(action = null)))
        assertNull(readIncoming(fields(type = "image/png")))
        assertNull(readIncoming(fields(type = null)))
    }

    @Test
    fun missingTextIsTheEmptyText() {
        assertEquals("", readIncoming(fields(text = null))?.text)
    }

    @Test
    fun aDirectShareCarriesItsShortcutId() {
        assertEquals("k:room:a", readIncoming(fields(shortcutId = "k:room:a"))?.shortcutId)
    }

    @Test
    fun aLauncherEntryIsAViewWithTheTargetExtra() {
        assertEquals(
            IncomingShare("", "k:group:g", coldStart = true, fromLauncher = true),
            readIncoming(fields(action = view, type = null, text = null, targetExtra = "k:group:g")),
        )
        assertNull(readIncoming(fields(action = view, type = null, text = null)))
    }
}
