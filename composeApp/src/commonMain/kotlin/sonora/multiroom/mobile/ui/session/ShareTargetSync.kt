package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.offeredShareTargets
import sonora.multiroom.mobile.domain.shareTargetId
import kotlinx.coroutines.CoroutineScope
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
 * Keeps the published targets in step with the hub. It publishes only when the set of targets or
 * their names change, never only for a new order, and it reads nothing itself: it follows the
 * session, so it works only while the app does. A hub that cannot be read changes nothing.
 */
class ShareTargetSync(
    scope: CoroutineScope,
    session: HubSession,
    private val publisher: ShareTargetPublisher,
) {
    /** What the platform took last in this process; null before the first time and after a clear. */
    private var published: Set<PublishedShareTarget>? = null

    init {
        scope.launch {
            session.state.collect { state ->
                when (state) {
                    SessionState.Initial -> Unit
                    SessionState.NoAddress -> {
                        publisher.clear()
                        published = null
                    }

                    is SessionState.Connected -> {
                        val snapshot = state.snapshot
                        if (state.connection == Connection.Live && snapshot != null) sync(state.address, snapshot)
                    }
                }
            }
        }
    }

    private fun sync(address: HubAddress, snapshot: HubSnapshot) {
        val hubKey = hubKeyOf(address)
        val targets = offeredShareTargets(snapshot, excluded = emptySet(), recent = emptyList())
            .take(publisher.maxCount)
            .map { PublishedShareTarget(shareTargetId(hubKey, it.key), it.name) }
        val set = targets.toSet()
        if (set == published) return
        if (publisher.publish(targets)) published = set
    }
}
