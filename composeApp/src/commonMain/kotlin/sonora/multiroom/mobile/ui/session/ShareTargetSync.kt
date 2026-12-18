package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.ShareSelection
import sonora.multiroom.mobile.data.ShareSelectionStore
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.offeredShareTargets
import sonora.multiroom.mobile.domain.shareTargetId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** A direct-share target as the platform publishes it. */
data class PublishedShareTarget(val id: String, val name: String)

/** The platform's list of direct-share targets (MOB-011). */
interface ShareTargetPublisher {
    /** How many targets the platform takes; 0 where it offers none. */
    val maxCount: Int

    /** Replaces the published targets with [targets], best first; false when the platform refused. */
    fun publish(targets: List<PublishedShareTarget>): Boolean

    fun clear()

    /** Tells the platform the target was used, so it ranks it higher. */
    fun reportUsed(id: String)
}

/**
 * Keeps the published targets in step with the hub and with what was chosen on this phone. It
 * publishes only when the set of targets or their names change, never only for a new order, and it
 * reads nothing from the hub itself: it follows the session, so it works only while the app does.
 * A hub that cannot be read changes nothing.
 */
class ShareTargetSync(
    scope: CoroutineScope,
    session: HubSession,
    private val publisher: ShareTargetPublisher,
    store: ShareSelectionStore,
) {
    /** What the platform took last in this process; null before the first time and after a clear. */
    private var published: Set<PublishedShareTarget>? = null

    private var cleared = false

    init {
        @OptIn(ExperimentalCoroutinesApi::class)
        val selections = session.state
            .map { (it as? SessionState.Connected)?.address }
            .distinctUntilChanged()
            .flatMapLatest { address ->
                if (address == null) flowOf(null) else store.selection(address).map { address to it }
            }
        scope.launch {
            combine(session.state, selections) { state, selection -> state to selection }
                .collect { (state, selection) ->
                    when (state) {
                        SessionState.Initial -> Unit
                        SessionState.NoAddress -> clear()
                        is SessionState.Connected -> {
                            val snapshot = state.snapshot
                            // The selection of the hub before may still be the latest one for a moment.
                            val (address, chosen) = selection ?: return@collect
                            if (address != state.address) return@collect
                            if (state.connection == Connection.Live && snapshot != null) sync(address, snapshot, chosen)
                        }
                    }
                }
        }
    }

    private fun clear() {
        if (cleared) return
        publisher.clear()
        cleared = true
        published = null
    }

    private fun sync(address: HubAddress, snapshot: HubSnapshot, chosen: ShareSelection) {
        val hubKey = hubKeyOf(address)
        val targets = offeredShareTargets(snapshot, chosen.excluded, chosen.recent)
            .take(publisher.maxCount)
            .map { PublishedShareTarget(shareTargetId(hubKey, it.key), it.name) }
        val set = targets.toSet()
        if (set == published) return
        if (publisher.publish(targets)) {
            published = set
            cleared = false
        }
    }
}
