package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.shareTargetId

/**
 * A room or group was chosen in the share sheet and a start was sent to it (MOB-011): the platform
 * is told, so that it ranks the target higher.
 */
class ShareUse(private val session: HubSession, private val publisher: ShareTargetPublisher?) {
    fun record(target: Target) {
        val address = (session.state.value as? SessionState.Connected)?.address ?: return
        publisher?.reportUsed(shareTargetId(hubKeyOf(address), ShareTargetKey(target)))
    }
}
