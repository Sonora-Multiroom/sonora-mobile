package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.ShareSelectionStore
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.shareTargetId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A room or group was chosen in the share sheet and a start was sent to it (MOB-011): it is
 * remembered as used on this phone, and the platform is told, so that it ranks the target higher.
 */
class ShareUse(
    private val session: HubSession,
    private val publisher: ShareTargetPublisher?,
    private val store: ShareSelectionStore,
    /** The app's scope: the record outlives the screen that asked for it. */
    private val scope: CoroutineScope,
) {
    fun record(target: Target) {
        val address = (session.state.value as? SessionState.Connected)?.address ?: return
        val key = ShareTargetKey(target)
        publisher?.reportUsed(shareTargetId(hubKeyOf(address), key))
        scope.launch { store.recordUse(address, key) }
    }
}
