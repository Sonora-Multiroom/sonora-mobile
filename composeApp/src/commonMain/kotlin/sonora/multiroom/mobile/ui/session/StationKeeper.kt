package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.Source
import sonora.multiroom.mobile.domain.SourceOrigin
import sonora.multiroom.mobile.domain.sameStation
import sonora.multiroom.mobile.ui.KeepFailure
import sonora.multiroom.mobile.ui.keepFailure
import sonora.multiroom.mobile.ui.keepFailureElsewhereMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Runs "Keep station" in the app's scope, so the request finishes and a failure is still said after
 * its screen is left (MOB-012). It never says that a station is kept: only the hub's state does.
 * A failure waits in [failures] for its screen; after [detach] it goes to [AppMessages].
 */
class StationKeeper(
    private val scope: CoroutineScope,
    private val session: HubSession,
    private val messages: AppMessages,
) {
    private val _keeping = MutableStateFlow<Set<String>>(emptySet())

    /** Source ids whose request runs, or whose confirmation is awaited. */
    val keeping: StateFlow<Set<String>> = _keeping.asStateFlow()

    private val _failures = MutableStateFlow<Map<Any, KeepFailure>>(emptyMap())

    /** Per owner: a failure its screen has not shown yet. */
    val failures: StateFlow<Map<Any, KeepFailure>> = _failures.asStateFlow()

    /** One request; [owner] is null once its screen was detached. */
    private class Flight(var owner: Any?)

    private val flights = mutableMapOf<String, Flight>()
    private var address: HubAddress? = (session.state.value as? SessionState.Connected)?.address

    init {
        scope.launch { session.state.collect(::onState) }
    }

    /** What belonged to another hub is forgotten, and its answers are dropped. */
    private fun onState(state: SessionState) {
        val now = (state as? SessionState.Connected)?.address
        if (now == address) return
        address = now
        flights.clear()
        _keeping.value = emptySet()
        _failures.value = emptyMap()
    }

    fun keep(source: Source, owner: Any) {
        val repo = session.repository ?: return
        if (source.id in flights) return
        val flight = Flight(owner)
        flights[source.id] = flight
        _keeping.update { it + source.id }
        scope.launch {
            val error = (repo.keepSource(source.id) as? HubResult.Err)?.error
            if (flights[source.id] !== flight) return@launch
            val failed = when (error) {
                // Held until a later read, so the action is not offered again in between.
                null -> {
                    session.awaitFreshSnapshot()
                    false
                }
                // The hub said no. The source may be gone, so the state is read again.
                is HubError.Rejected -> {
                    session.requestRefresh()
                    true
                }
                // No usable answer: it may be kept all the same.
                // With no later read, a kept state already received still proves it.
                else -> (session.awaitFreshSnapshot() ?: (session.state.value as? SessionState.Connected)?.snapshot)
                    ?.sources?.none { it.origin == SourceOrigin.Kept && sameStation(it.uri, source.uri) } ?: true
            }
            if (flights[source.id] !== flight) return@launch
            if (failed && error != null) report(flight.owner, keepFailure(error, source.name))
            flights.remove(source.id)
            _keeping.update { it - source.id }
        }
    }

    /** A screen opened again while the request of a screen that was left still runs. */
    fun reattach(sourceId: String, owner: Any) {
        flights[sourceId]?.let { if (it.owner == null) it.owner = owner }
    }

    private fun report(owner: Any?, failure: KeepFailure) {
        if (owner == null) messages.post(keepFailureElsewhereMessage(failure))
        else _failures.update { it + (owner to failure) }
    }

    fun consume(owner: Any) = _failures.update { it - owner }

    /** The screen [owner] is gone: what it did not show yet, and what still runs, is said elsewhere. */
    fun detach(owner: Any) {
        flights.values.forEach { if (it.owner == owner) it.owner = null }
        _failures.value[owner]?.let { messages.post(keepFailureElsewhereMessage(it)) }
        consume(owner)
    }
}
