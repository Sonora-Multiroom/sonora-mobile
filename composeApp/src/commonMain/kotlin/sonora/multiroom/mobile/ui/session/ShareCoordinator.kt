package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.domain.IncomingShare
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.domain.extractSharedLink
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.parseShareTargetId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch

/**
 * Turns each share the app receives into navigation or a start (MOB-011). Shares are handled one at
 * a time, never while a start is pending, and not before the hub address has been read. A newer
 * share replaces one that is still waiting.
 */
class ShareCoordinator(
    scope: CoroutineScope,
    private val session: HubSession,
    private val starter: PlaybackStarter,
    private val drafts: SharedDrafts,
    private val commands: AppCommands,
) {
    private val waiting = MutableStateFlow<IncomingShare?>(null)

    init {
        scope.launch {
            while (true) {
                waiting.first { it != null }
                combine(starter.pending, session.state) { pending, state -> pending == null && state != SessionState.Initial }
                    .first { it }
                handle(waiting.getAndUpdate { null } ?: continue)
            }
        }
    }

    fun receive(share: IncomingShare) {
        waiting.value = share
    }

    private fun handle(share: IncomingShare) {
        // A launcher entry brings no text: it only says where to play.
        val link = if (share.fromLauncher) "" else extractSharedLink(share.text).text
        val target = if (share.fromLauncher) targetOf(share.shortcutId) else null
        openStartPlayback(SharedDraft(link, target, message = null, exitOnClose = share.coldStart))
    }

    /** The room or group a shortcut id names on the current hub; null for another hub's. */
    private fun targetOf(shortcutId: String?): Target? {
        val address = (session.state.value as? SessionState.Connected)?.address ?: return null
        return parseShareTargetId(shortcutId, hubKeyOf(address))?.target
    }

    private fun openStartPlayback(draft: SharedDraft) {
        commands.send(AppCommand.OpenStartPlayback(drafts.put(draft)))
    }
}
