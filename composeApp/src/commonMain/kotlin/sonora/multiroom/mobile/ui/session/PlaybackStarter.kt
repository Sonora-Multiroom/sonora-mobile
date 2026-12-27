package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.HubRepository
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.PendingStart
import sonora.multiroom.mobile.domain.Route
import sonora.multiroom.mobile.domain.StartNames
import sonora.multiroom.mobile.domain.StartOrigin
import sonora.multiroom.mobile.domain.StartWhat
import sonora.multiroom.mobile.domain.Station
import sonora.multiroom.mobile.domain.stationOf
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.domain.startedRoute
import sonora.multiroom.mobile.ui.StartFailure
import sonora.multiroom.mobile.ui.StartKind
import sonora.multiroom.mobile.ui.startFailure
import sonora.multiroom.mobile.ui.startFailureMessage
import sonora.multiroom.mobile.data.HubError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Clock

/** How a screen's start is going; [owner] is the screen that waits for it. */
sealed interface StartAttempt {
    val owner: Any

    data class Starting(override val owner: Any) : StartAttempt

    /**
     * [startedAfterSeq] is the session's `startedSeq` once the playback was known to exist: Now
     * Playing must not end on a refresh that started before it (fence rule, `HubSession`).
     */
    data class Done(override val owner: Any, val route: Route, val startedAfterSeq: Long) : StartAttempt

    data class Failed(override val owner: Any, val failure: StartFailure) : StartAttempt
}

/** How a start with no screen ended (a direct share, MOB-011). */
sealed interface StartOutcome {
    data class Started(val route: Route, val startedAfterSeq: Long) : StartOutcome
    data class Failed(val failure: StartFailure) : StartOutcome

    /** Another start is pending; nothing was sent. */
    data object Busy : StartOutcome

    /** The hub address changed while it ran: its outcome no longer matters. */
    data object Dropped : StartOutcome
}

/**
 * Runs a start in the app's scope, so it survives its screen closing (research R9). After a
 * timeout or a lost answer the hub may still have started the playback, so it is confirmed against
 * a fresh snapshot before a failure is reported (FR-016a, research R7/R8).
 *
 * One start runs at a time, whatever asked for it; [pending] is that start, and Rooms shows it as
 * the "Starting…" card. A screen's start reports through [attempt], tagged with the screen's owner
 * token; [run] returns its outcome to the caller and never touches [attempt] (MOB-011).
 */
class PlaybackStarter(
    private val scope: CoroutineScope,
    private val session: HubSession,
    private val messages: AppMessages,
    /** Told of every successful station start, so it can become a recent station (MOB-009). */
    private val tracker: RecentStationTracker? = null,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val _attempt = MutableStateFlow<StartAttempt?>(null)
    val attempt: StateFlow<StartAttempt?> = _attempt.asStateFlow()

    private val _pending = MutableStateFlow<PendingStart?>(null)
    val pending: StateFlow<PendingStart?> = _pending.asStateFlow()

    /** One request on its way to the hub. */
    private class Flight(
        val what: StartWhat,
        val target: Target,
        val names: StartNames,
        val address: HubAddress,
        val repo: HubRepository,
        /** The audio cannot have begun before the request left; a recovered start keeps this time. */
        val sentAt: Long,
        /** The station being started, also one a listed source carries; it may become "recent". */
        val station: Station?,
    ) {
        /** Its screen closed: the outcome goes to Rooms through [AppMessages]. */
        var detached = false
    }

    /** The flight whose outcome still counts; null once it has one or was dropped. */
    private var flight: Flight? = null

    init {
        scope.launch { session.state.collect(::onSession) }
    }

    fun start(what: StartWhat, target: Target, names: StartNames, origin: StartOrigin, owner: Any) {
        val sent = send(what, target, names, origin, owner) ?: return
        _attempt.value = StartAttempt.Starting(owner)
        scope.launch {
            val outcome = settle(sent)
            when {
                outcome == StartOutcome.Dropped -> Unit
                sent.detached -> if (outcome is StartOutcome.Failed) messages.post(startFailureMessage(outcome.failure))
                outcome is StartOutcome.Started ->
                    _attempt.value = StartAttempt.Done(owner, outcome.route, outcome.startedAfterSeq)
                outcome is StartOutcome.Failed -> _attempt.value = StartAttempt.Failed(owner, outcome.failure)
            }
        }
    }

    /**
     * The start of a direct share: no screen waits for it, so the outcome is returned and a failure
     * is not posted. It never waits for another start, and it holds [pending] before it first suspends.
     */
    suspend fun run(what: StartWhat, target: Target, names: StartNames): StartOutcome {
        if (_pending.value != null) return StartOutcome.Busy
        val sent = send(what, target, names, StartOrigin.DirectShare, owner = null) ?: return StartOutcome.Dropped
        // In the starter's scope: a caller that gives up must not leave the start pending for good.
        return scope.async { settle(sent) }.await()
    }

    /** The screen [owner] closed: a start of its own now reaches Rooms through [AppMessages]. */
    fun detach(owner: Any) {
        if (_attempt.value?.owner != owner) return
        if (_attempt.value is StartAttempt.Starting) {
            flight?.detached = true
            // A screen opened later with an equal token must not take this start for its own.
            _pending.value = _pending.value?.copy(owner = null)
        }
        _attempt.value = null
    }

    fun consume(owner: Any) {
        if (_attempt.value?.owner == owner) _attempt.value = null
    }

    private fun send(what: StartWhat, target: Target, names: StartNames, origin: StartOrigin, owner: Any?): Flight? {
        if (_pending.value != null) return null
        val repo = session.repository ?: return null
        val address = (session.state.value as? SessionState.Connected)?.address ?: return null
        // Looked up now: the source may be gone by the time the hub answers.
        val station = when (what) {
            is StartWhat.Station -> what.station
            is StartWhat.Source -> (session.state.value as? SessionState.Connected)?.snapshot
                ?.sources?.firstOrNull { it.id == what.id }?.let(::stationOf)
            is StartWhat.Link -> null
        }
        val sent = Flight(what, target, names, address, repo, sentAt = now(), station = station)
        flight = sent
        _pending.value = PendingStart(what, target, names, origin, address, owner)
        return sent
    }

    /** Sends the request and decides how it ended; [pending] follows. */
    private suspend fun settle(sent: Flight): StartOutcome {
        val answer = ask(sent)
        if (flight !== sent || sessionAddress() != sent.address) {
            drop(sent)
            return StartOutcome.Dropped
        }
        flight = null
        return when (answer) {
            is Answer.Started -> succeed(sent, answer.route)
            is Answer.Refused -> {
                _pending.value = null
                if (answer.failure.needsRefresh) session.requestRefresh()
                StartOutcome.Failed(answer.failure)
            }
        }
    }

    private sealed interface Answer {
        data class Started(val route: Route) : Answer
        data class Refused(val failure: StartFailure) : Answer
    }

    private suspend fun ask(sent: Flight): Answer {
        val what = sent.what
        val result = when (what) {
            is StartWhat.Source -> sent.repo.startSource(what.id, sent.target)
            is StartWhat.Link -> sent.repo.playLink(what.uri, sent.target)
            // Not through checkLink, which accepts only http(s); the address goes as the hub gave it.
            is StartWhat.Station -> sent.repo.playLink(what.station.uri, sent.target)
        }
        val kind = when (what) {
            is StartWhat.Source -> StartKind.Source
            is StartWhat.Link -> StartKind.Link
            is StartWhat.Station -> StartKind.Station
        }
        return when (result) {
            is HubResult.Ok -> Answer.Started(result.value)
            is HubResult.Err -> when {
                result.error is HubError.Unreachable -> recover(sent, StartFailure.HubUnreachable)
                // The hub may have started it although the answer could not be read.
                result.error is HubError.Unexpected -> recover(sent, failureOther(sent))
                result.error is HubError.Rejected && result.error.status == 404 -> gone(sent, kind, result.error)
                else -> Answer.Refused(startFailure(kind, result.error, sent.names, roomNames()))
            }
        }
    }

    private fun succeed(sent: Flight, route: Route): StartOutcome {
        val seq = session.startedSeq
        _pending.value = _pending.value?.copy(routeId = route.id, answeredAfterSeq = seq)
        session.requestRefresh()
        sent.station?.let { tracker?.track(it, route, sent.sentAt, seq) }
        // The stream may have reported the playback before the answer arrived.
        onSession(session.state.value)
        return StartOutcome.Started(route, seq)
    }

    private fun sessionAddress(): HubAddress? = (session.state.value as? SessionState.Connected)?.address

    /**
     * Ends [pending] once the state can show the playback: it lists the route, or comes from a read
     * that started after the answer. Another hub's state ends it at once, whatever its stage.
     */
    private fun onSession(state: SessionState) {
        if (state == SessionState.Initial) return
        val pending = _pending.value ?: return
        val connected = state as? SessionState.Connected
        if (connected?.address != pending.address) {
            flight?.let(::drop) ?: run { _pending.value = null }
            return
        }
        val fence = pending.answeredAfterSeq ?: return
        val snapshot = connected.snapshot ?: return
        if (connected.refreshSeq > fence || startedRoute(snapshot, pending) != null) _pending.value = null
    }

    /** The start belonged to another hub: nobody hears how it ended. */
    private fun drop(sent: Flight) {
        if (flight !== sent) return
        flight = null
        _pending.value = null
        if (_attempt.value is StartAttempt.Starting) _attempt.value = null
    }

    /** What a failure the hub gave no reason for says: a station names itself, anything else is generic. */
    private fun failureOther(sent: Flight): StartFailure =
        if (sent.what is StartWhat.Station) StartFailure.StationFailed(sent.names.source ?: sent.names.target)
        else StartFailure.Other

    /** Room names from the latest snapshot, for `outputId`s in refusals. */
    private fun roomNames(): (String) -> String? {
        val snapshot = (session.state.value as? SessionState.Connected)?.snapshot
        return { id -> snapshot?.rooms?.firstOrNull { it.id == id }?.name }
    }

    /** A 404 does not say what vanished: the first fresh snapshot does (research R7). */
    private suspend fun gone(sent: Flight, kind: StartKind, error: HubError.Rejected): Answer {
        val what = sent.what
        val target = sent.target
        val names = sent.names
        val fresh = session.awaitFreshSnapshot()
        val failure = if (fresh == null) {
            startFailure(kind, error, names, roomNames())
        } else {
            val source = (what as? StartWhat.Source)?.let { w -> fresh.sources.firstOrNull { it.id == w.id } }
            val targetGone = when (target) {
                is Target.Room -> fresh.rooms.none { it.id == target.id }
                is Target.Group -> fresh.groups.none { it.id == target.id }
                is Target.Unknown -> true
            }
            when {
                what is StartWhat.Source && (source == null || !source.enabled) ->
                    StartFailure.NoLongerOnHub(source?.name ?: names.source ?: names.target)
                targetGone -> StartFailure.NoLongerOnHub(names.target)
                else -> failureOther(sent)
            }
        }
        return Answer.Refused(failure)
    }

    /** The answer was lost: look for the playback on the hub before calling it a failure (R8). */
    private suspend fun recover(sent: Flight, notFound: StartFailure): Answer {
        val fresh = session.awaitFreshSnapshot()
        val found = fresh?.let { snapshot -> _pending.value?.let { startedRoute(snapshot, it) } }
        return if (found != null) Answer.Started(found) else Answer.Refused(notFound)
    }
}
