package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.HubAddressStore
import sonora.multiroom.mobile.data.HubRepository
import sonora.multiroom.mobile.data.HubRepositoryFactory
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.StreamEnd
import sonora.multiroom.mobile.data.StreamSignal
import sonora.multiroom.mobile.data.randomClientId
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubChange
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.applyChange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock

sealed interface SessionState {
    /** Before the saved address has been read; draws nothing so "no hub" doesn't flash. */
    data object Initial : SessionState

    /** No hub address saved: no request is ever made. */
    data object NoAddress : SessionState

    data class Connected(
        val address: HubAddress,
        val connection: Connection = Connection.Loading,
        /** The last full read, with what the stream has reported since; null before the first. */
        val snapshot: HubSnapshot? = null,
        /** The [HubSession.startedSeq] of the refresh whose result [snapshot] is (0 before any). */
        val refreshSeq: Long = 0,
    ) : SessionState
}

/**
 * The one connection to the hub of the app, shared by every screen. It runs while at
 * least one visible screen holds the session ([acquire]/[release]) and an address exists.
 *
 * It follows the hub's event stream (MOB-010): opens it, reads the whole state once, then applies
 * what the hub reports. A lost stream is opened again and the state read again, since nothing is
 * replayed. Only a hub that gives no stream is polled. A refresh is always a full read, and two
 * never overlap.
 *
 * Fence rule: to wait for "a refresh that started after X", capture [startedSeq] at X and accept
 * the first state whose `refreshSeq` is greater. Never capture the state's own `refreshSeq`: a
 * refresh already in flight at X would then pass although it may predate X.
 */
class HubSession(
    private val addressStore: HubAddressStore,
    private val repositoryFactory: HubRepositoryFactory,
    private val scope: CoroutineScope,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val pollIntervalMillis: Long = POLL_INTERVAL_MILLIS,
    private val clientId: suspend () -> String = { processClientId },
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Initial)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** The number of the most recent refresh started; incremented just before its request. */
    var startedSeq: Long = 0L
        private set

    var repository: HubRepository? = null
        private set

    private var holders = 0

    /** A visible screen holds the session. */
    val isHeld: Boolean get() = holders > 0
    private var loop: Job? = null

    /** Waiting out [RELEASE_GRACE_MILLIS] after the last release, the loop still running. */
    private var closing: Job? = null
    private var lastSuccessAt: Long? = null

    /**
     * Asks for a refresh, or ends the wait before the next attempt early. It never starts a refresh
     * itself: if one is running the signal is picked up right after it, so they can never overlap.
     */
    private val refreshNow = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch { addressStore.address.collect(::onAddress) }
    }

    private fun onAddress(address: HubAddress?) {
        repository = address?.let(repositoryFactory::create)
        lastSuccessAt = null
        _state.value = if (address == null) SessionState.NoAddress else SessionState.Connected(address)
        restartLoop()
    }

    /** A screen became visible. Going from 0 to 1 holders connects at once, unless still connected. */
    fun acquire() {
        holders++
        if (holders > 1) return
        if (closing?.isActive == true) closing?.cancel() else restartLoop()
        closing = null
    }

    /**
     * A screen left the foreground. The last release closes the stream and cancels any refresh,
     * a moment later: on the way to another screen the one being left can let go before the next
     * takes hold, and that must not open a new stream.
     */
    fun release() {
        if (holders == 0) return
        holders--
        if (holders == 0) {
            closing = scope.launch {
                delay(RELEASE_GRACE_MILLIS)
                loop?.cancel()
                loop = null
            }
        }
    }

    fun requestRefresh() {
        refreshNow.trySend(Unit)
    }

    /**
     * Asks for a refresh and returns the snapshot of the first one that *started after this call*
     * (the fence rule above), or null after [timeoutMillis] when none succeeds, e.g. the hub does
     * not answer or no visible screen holds the session.
     */
    suspend fun awaitFreshSnapshot(timeoutMillis: Long = 5000): HubSnapshot? {
        val fence = startedSeq
        requestRefresh()
        return withTimeoutOrNull(timeoutMillis) {
            state.mapNotNull { s ->
                (s as? SessionState.Connected)?.takeIf { it.refreshSeq > fence }?.snapshot
            }.first()
        }
    }

    private fun restartLoop() {
        closing?.cancel()
        closing = null
        loop?.cancel()
        loop = null
        // A stale signal is moot: starting the loop reads anyway.
        refreshNow.tryReceive()
        val repo = repository ?: return
        if (holders == 0) return
        // The only caller of read(): sequential by construction.
        loop = scope.launch { connect(repo) }
    }

    /** How one stream, or the attempt to open it, ended. */
    private sealed interface StreamOutcome {
        /** To be opened again after a wait. [openedAt] is null for one that never opened. */
        data class Lost(val openedAt: Long?) : StreamOutcome

        /** The hub gives no stream now; [retryAt] is when a refusal said to ask again. */
        data class Unavailable(val retryAt: Long?) : StreamOutcome
    }

    /** Follows the stream, or polls while there is none, until cancelled. */
    private suspend fun connect(repo: HubRepository) {
        var losses = 0
        var polled = false
        while (true) {
            when (val outcome = stream(repo)) {
                is StreamOutcome.Unavailable -> {
                    // Right after a retry the state has just been read.
                    if (polled) pause(pollIntervalMillis)
                    poll(repo, outcome.retryAt)
                    polled = true
                }

                is StreamOutcome.Lost -> {
                    polled = false
                    if (outcome.openedAt != null && now() - outcome.openedAt >= STABLE_STREAM_MILLIS) losses = 0
                    // Spaced out while the hub stays away, or closes every stream at once.
                    pause(RECONNECT_WAITS[losses.coerceAtMost(RECONNECT_WAITS.lastIndex)])
                    losses++
                }
            }
        }
    }

    /** Waits, unless a refresh is asked for first. */
    private suspend fun pause(millis: Long) {
        withTimeoutOrNull(millis) { refreshNow.receive() }
    }

    /**
     * Reads the state every interval, until there is a reason to ask for the stream again: the hub
     * answers after it did not, or the delay a refusal named has passed.
     */
    private suspend fun poll(repo: HubRepository, retryAt: Long?) {
        var failed = false
        while (true) {
            val ok = read(repo)
            if (ok && failed) return
            failed = failed || !ok
            if (retryAt != null && now() >= retryAt) return
            pause(pollIntervalMillis)
        }
    }

    /** One stream, from asking for it until it is lost or turns out not to be offered. */
    private suspend fun stream(repo: HubRepository): StreamOutcome = coroutineScope {
        val id = clientId()
        val signals = Channel<StreamSignal>(Channel.UNLIMITED)
        val reader = launch {
            repo.events(id).collect { signals.send(it) }
            signals.close()
        }
        try {
            var signal = signals.receiveCatching().getOrNull()
            while (signal is StreamSignal.Change) signal = signals.receiveCatching().getOrNull()
            if (signal == StreamSignal.Opened) follow(repo, signals)
            else lost((signal as? StreamSignal.Ended)?.end ?: StreamEnd.Failed, openedAt = null)
        } finally {
            reader.cancel()
        }
    }

    /** What the stream sent while nothing was taking it. */
    private class Received(val changes: List<HubChange>, val unreadable: Boolean, val end: StreamEnd?)

    /** Everything waiting, [first] before it, up to the end of the stream. */
    private fun Channel<StreamSignal>.drain(first: StreamSignal? = null): Received {
        val changes = mutableListOf<HubChange>()
        var unreadable = false
        var signal = first ?: tryReceive().getOrNull()
        while (signal != null) {
            when (signal) {
                is StreamSignal.Change ->
                    if (signal.change == HubChange.Unreadable) unreadable = true else changes += signal.change

                is StreamSignal.Ended -> return Received(changes, unreadable, signal.end)
                StreamSignal.Opened -> Unit
            }
            signal = tryReceive().getOrNull()
        }
        return Received(changes, unreadable, end = null)
    }

    /** An open stream: one full read, then changes as they come and a read when one is asked for. */
    private suspend fun follow(repo: HubRepository, signals: Channel<StreamSignal>): StreamOutcome {
        val openedAt = now()
        var readWanted = true
        while (true) {
            var received = Received(emptyList(), unreadable = false, end = null)
            if (readWanted) {
                // What arrives while the read runs is applied on top of its result and shown with it.
                val ok = read(repo) { signals.drain().also { received = it }.changes }
                // A hub that cannot be read is not followed: start over.
                if (!ok) return StreamOutcome.Lost(openedAt)
                readWanted = false
            } else {
                select<Unit> {
                    refreshNow.onReceive { readWanted = true }
                    signals.onReceiveCatching { first ->
                        received = first.getOrNull()?.let { signals.drain(it) }
                            ?: Received(emptyList(), unreadable = false, end = StreamEnd.Closed)
                        apply(repo, received.changes)
                    }
                }
            }
            received.end?.let { return lost(it, openedAt) }
            if (received.unreadable) readWanted = true
        }
    }

    private fun lost(end: StreamEnd, openedAt: Long?): StreamOutcome = when (end) {
        // The hub ended an open stream: nothing says it does not answer.
        StreamEnd.Closed -> {
            if (openedAt == null) markUnreachable()
            StreamOutcome.Lost(openedAt)
        }

        StreamEnd.Silent, StreamEnd.Failed -> {
            markUnreachable()
            StreamOutcome.Lost(openedAt)
        }

        StreamEnd.NotOffered -> StreamOutcome.Unavailable(retryAt = null)
        is StreamEnd.Refused -> StreamOutcome.Unavailable(retryAt = now() + end.retryAfterMillis)
    }

    /**
     * One full read. [since] gives the changes that arrived while it ran; they are applied to its
     * result before it is published. False when it failed.
     */
    private suspend fun read(repo: HubRepository, since: () -> List<HubChange> = { emptyList() }): Boolean {
        // This read answers everything asked for so far.
        refreshNow.tryReceive()
        val seq = ++startedSeq
        return when (val result = repo.snapshot()) {
            is HubResult.Ok -> {
                lastSuccessAt = now()
                val snapshot = since().fold(result.value, ::applyChange)
                publish(repo) { it.copy(connection = Connection.Live, snapshot = snapshot, refreshSeq = seq) }
                true
            }

            is HubResult.Err -> {
                markUnreachable()
                false
            }
        }
    }

    /** Changes leave `refreshSeq` alone: one may describe a moment before a fence. */
    private fun apply(repo: HubRepository, changes: List<HubChange>) {
        if (changes.isEmpty()) return
        publish(repo) { s -> s.copy(snapshot = s.snapshot?.let { changes.fold(it, ::applyChange) }) }
    }

    private fun markUnreachable() {
        val repo = repository ?: return
        publish(repo) { it.copy(connection = Connection.Unreachable(lastSuccessAt)) }
    }

    /** Nothing from a repository that is no longer the session's reaches the state. */
    private fun publish(repo: HubRepository, change: (SessionState.Connected) -> SessionState.Connected) {
        if (repo !== repository) return
        _state.update { s -> if (s is SessionState.Connected) change(s) else s }
    }

    companion object {
        const val POLL_INTERVAL_MILLIS = 2500L

        /** How long the connection outlives the last release. */
        const val RELEASE_GRACE_MILLIS = 1_000L

        /** Before each new stream after a lost one: at once, then further apart. */
        private val RECONNECT_WAITS = longArrayOf(0, 1_000, 2_500)

        /** A stream open this long was a good one: the next loss is reconnected at once again. */
        private const val STABLE_STREAM_MILLIS = 10_000L

        /** For a session given no stored id: one per process. */
        private val processClientId by lazy { randomClientId() }
    }
}
