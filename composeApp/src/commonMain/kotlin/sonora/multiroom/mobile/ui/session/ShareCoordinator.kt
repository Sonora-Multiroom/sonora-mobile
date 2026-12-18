package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.domain.IncomingShare
import sonora.multiroom.mobile.domain.extractSharedLink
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
        val link = extractSharedLink(share.text)
        openStartPlayback(SharedDraft(link.text, target = null, message = null, exitOnClose = share.coldStart))
    }

    private fun openStartPlayback(draft: SharedDraft) {
        commands.send(AppCommand.OpenStartPlayback(drafts.put(draft)))
    }
}
