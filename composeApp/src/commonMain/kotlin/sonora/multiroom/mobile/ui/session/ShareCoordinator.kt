package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.domain.DirectShareDecision
import sonora.multiroom.mobile.domain.IncomingShare
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.SharedLink
import sonora.multiroom.mobile.domain.StartWhat
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.domain.decideDirectShare
import sonora.multiroom.mobile.domain.extractSharedLink
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.parseShareTargetId
import sonora.multiroom.mobile.ui.startFailureMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch

/**
 * Acts on what another app shares (MOB-011), one share at a time. Each waits until no start is
 * pending and the saved hub address has been read; a newer one replaces one still waiting.
 *
 * It never holds the session: a share brings the app to the foreground, and its visible screen
 * holds it as every screen does, so a share keeps no connection in the background.
 */
class ShareCoordinator(
    scope: CoroutineScope,
    private val session: HubSession,
    private val starter: PlaybackStarter,
    private val drafts: SharedDrafts,
    private val commands: AppCommands,
    private val messages: AppMessages,
    private val shareUse: ShareUse,
) {
    private val waiting = MutableStateFlow<IncomingShare?>(null)

    init {
        scope.launch {
            while (true) {
                waiting.first { it != null }
                awaitReady()
                handle(waiting.getAndUpdate { null } ?: continue)
            }
        }
    }

    fun receive(share: IncomingShare) {
        waiting.value = share
    }

    private suspend fun awaitReady() {
        combine(starter.pending, session.state) { pending, state -> pending == null && state != SessionState.Initial }
            .first { it }
    }

    private suspend fun handle(share: IncomingShare) {
        if (share.fromLauncher) {
            // A launcher entry brings no text: it only says where to play.
            open(SharedDraft("", targetOf(share.shortcutId), message = null, exitOnClose = share.coldStart))
            return
        }
        val link = extractSharedLink(share.text)
        if (share.shortcutId == null) {
            open(SharedDraft(link.text, target = null, message = null, exitOnClose = share.coldStart))
        } else {
            playAt(share, link)
        }
    }

    /** A direct share: starts at once on a target that is free, else opens Start Playback for it. */
    private suspend fun playAt(share: IncomingShare, link: SharedLink) {
        while (true) {
            awaitReady()
            val decision = decide(share, link)
            // A start that began while the hub was read makes the decision stale.
            if (starter.pending.value != null) continue
            // Nothing was done for this one yet, so a newer share takes its place.
            if (waiting.value != null) return
            when (decision) {
                is DirectShareDecision.OpenStartPlayback -> {
                    open(SharedDraft(decision.link, decision.target, message = null, exitOnClose = share.coldStart))
                    return
                }

                is DirectShareDecision.StartNow -> {
                    commands.send(AppCommand.ShowRooms)
                    shareUse.record(decision.target)
                    // Nothing suspends between the check above and this call, which holds the pending start.
                    when (val outcome = starter.run(StartWhat.Link(decision.uri), decision.target, decision.names)) {
                        StartOutcome.Busy -> continue
                        is StartOutcome.Failed ->
                            failed(share, link, decision.target, startFailureMessage(outcome.failure))

                        is StartOutcome.Started, StartOutcome.Dropped -> Unit
                    }
                    return
                }
            }
        }
    }

    private suspend fun decide(share: IncomingShare, link: SharedLink): DirectShareDecision {
        // With no address there is no hub to read, and no way to tell whose id this is.
        if (session.state.value !is SessionState.Connected) return decideDirectShare(null, null, link)
        val snapshot = session.awaitFreshSnapshot()
        val key = targetOf(share.shortcutId)?.let(::ShareTargetKey)
        return decideDirectShare(snapshot, key, link)
    }

    /**
     * Start Playback says why it did not start, while a screen is there to show it. Otherwise only
     * the notice is left, so that an old refusal does not open Start Playback the next time. It is
     * also the notice alone when a newer share waits: that one would cover Start Playback at once.
     */
    private fun failed(share: IncomingShare, link: SharedLink, target: Target, message: String) {
        if (session.isHeld && waiting.value == null) {
            open(SharedDraft(link.text, target, message, exitOnClose = share.coldStart))
        } else {
            messages.post(message)
        }
    }

    /** The room or group a shortcut id names on the current hub; null for another hub's. */
    private fun targetOf(shortcutId: String?): Target? {
        val address = (session.state.value as? SessionState.Connected)?.address ?: return null
        return parseShareTargetId(shortcutId, hubKeyOf(address))?.target
    }

    private fun open(draft: SharedDraft) {
        commands.send(AppCommand.OpenStartPlayback(drafts.put(draft)))
    }
}
