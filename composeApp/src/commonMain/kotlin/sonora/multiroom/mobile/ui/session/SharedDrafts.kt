package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.domain.Target
import kotlin.time.Clock

/** What a share puts into Start Playback (MOB-011). */
data class SharedDraft(
    val link: String,
    val target: Target?,
    /** The failure of a direct share's start, shown as Start Playback shows its own. */
    val message: String?,
    /** The share started the app: Close and Back leave it. */
    val exitOnClose: Boolean,
)

/**
 * Drafts waiting for the Start Playback that a share opens; the entry carries only the id. The first
 * id comes from the clock, so one saved before process death is never handed out again.
 */
class SharedDrafts(now: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
    private var nextId = now()
    private val drafts = mutableMapOf<Long, SharedDraft>()
    private val exiting = mutableSetOf<Long>()

    fun put(draft: SharedDraft): Long {
        val id = nextId++
        drafts[id] = draft
        if (draft.exitOnClose) exiting += id
        return id
    }

    /** The draft, once. */
    fun take(id: Long): SharedDraft? = drafts.remove(id)

    /** Asked by system Back, also after the draft was taken. */
    fun exitsOnClose(id: Long): Boolean = id in exiting

    /** For a screen restored after process death, which kept this in its saved state. */
    fun rememberExitOnClose(id: Long) {
        exiting += id
    }
}
