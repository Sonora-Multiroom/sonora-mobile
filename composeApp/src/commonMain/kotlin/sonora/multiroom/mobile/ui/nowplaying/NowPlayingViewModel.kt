package sonora.multiroom.mobile.ui.nowplaying

import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.RefusalReason
import sonora.multiroom.mobile.domain.KeepState
import sonora.multiroom.mobile.domain.MoveDestinations
import sonora.multiroom.mobile.domain.NowPlayingBuilder
import sonora.multiroom.mobile.domain.NowPlayingContent
import sonora.multiroom.mobile.domain.PillModel
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.UserAction
import sonora.multiroom.mobile.ui.actionErrorMessage
import sonora.multiroom.mobile.ui.keepFailureMessage
import sonora.multiroom.mobile.ui.session.StationKeeper
import sonora.multiroom.mobile.ui.session.AppMessages
import sonora.multiroom.mobile.ui.session.Connection
import sonora.multiroom.mobile.ui.session.HubSession
import sonora.multiroom.mobile.ui.session.SessionState
import sonora.multiroom.mobile.ui.session.VolumeDragController
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/**
 * One playback in detail. It follows [followedRouteId] (which changes when the hub answers a move
 * with a new route id), derives everything from the shared [HubSession]'s snapshot, and decides
 * when the screen is over ([NowPlayingUiState.exit]) without ever touching the back stack.
 */
class NowPlayingViewModel(
    routeId: String,
    private val savedState: SavedStateHandle,
    private val session: HubSession,
    private val messages: AppMessages,
    private val keeper: StationKeeper,
    /** This screen's token with [keeper]: its destination key. */
    private val owner: Any,
    startedAfterSeq: Long? = null,
    targetName: String? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(NowPlayingUiState())
    val state: StateFlow<NowPlayingUiState> = _state.asStateFlow()

    /**
     * The route being shown. Kept in the saved state so rotation and process death keep following
     * a moved playback instead of claiming it ended (research R3).
     */
    private var followedRouteId: String
        get() = savedState.get<String>(FOLLOWED_KEY) ?: initialRouteId
        set(value) {
            savedState[FOLLOWED_KEY] = value
        }

    private val initialRouteId = routeId

    /**
     * After a move, or when opened by Start Playback: a missing route is not "ended" until a refresh that *started after* the move
     * answered has arrived (research R1/R3). In memory only: after a restore a fresh snapshot decides.
     */
    private var fenceSeq: Long? = startedAfterSeq

    private var lastTargetName: String? = targetName

    /**
     * Set once the screen is over (stopped here or ended elsewhere). Unlike [NowPlayingUiState.exit],
     * which the screen consumes, it stays set while the popped entry lives through its exit animation,
     * so a late refresh lacking the route cannot announce "ended" again.
     */
    private var finished = false
    private var address: sonora.multiroom.mobile.domain.HubAddress? = null

    private val volume = VolumeDragController(
        scope = viewModelScope,
        session = session,
        onError = { name, error -> reportFailure(UserAction.Volume, name, error) },
    )

    init {
        if (savedState.get<String>(FOLLOWED_KEY) == null) followedRouteId = routeId
        viewModelScope.launch { volume.pending.collect { p -> _state.update { it.copy(pending = p) } } }
        viewModelScope.launch { session.state.collect(::onSession) }
        viewModelScope.launch {
            keeper.keeping.collect { ids -> _state.update { it.copy(keeping = it.content?.sourceId in ids) } }
        }
        viewModelScope.launch { keeper.failures.collect { takeKeepFailure() } }
    }

    override fun onCleared() = keeper.detach(owner)

    // ---- Session -------------------------------------------------------------------------------

    private fun onSession(s: SessionState) {
        when (s) {
            SessionState.Initial, SessionState.NoAddress -> Unit
            is SessionState.Connected -> {
                if (s.address != address) {
                    address = s.address
                    volume.clear()
                }
                _state.update { it.copy(address = s.address, connection = s.connection) }
                val snapshot = s.snapshot ?: return
                volume.onRefresh(s.refreshSeq, snapshot.rooms.map { it.id }.toSet())
                when (val content = NowPlayingBuilder.build(snapshot, followedRouteId)) {
                    is NowPlayingContent.Playback -> onPlayback(content, s)
                    NowPlayingContent.Gone -> onGone(s.refreshSeq)
                }
            }
        }
    }

    private fun onPlayback(content: NowPlayingContent.Playback, s: SessionState.Connected) {
        lastTargetName = content.target.name
        if (!finished) keeper.reattach(content.sourceId, owner)
        _state.update { current ->
            val sheet = current.sheet?.let { sheet ->
                if (!content.moveVisible) return@let null
                val rebuilt = MoveDestinations.build(s.snapshot!!, followedRouteId) ?: return@let null
                // A destination that became unselectable or vanished loses the selection.
                val selected = sheet.selected?.takeIf { t -> rebuilt.rooms.plus(rebuilt.groups).any { it.target == t && it.selectable } }
                MoveSheetState(rebuilt, selected)
            }
            current.copy(content = content, sheet = sheet, keeping = content.sourceId in keeper.keeping.value)
        }
    }

    private fun onGone(refreshSeq: Long) {
        // Covered by Start Playback (Change source): the refresh asked for on showing again decides.
        if (!visible) return
        val current = _state.value
        // The answer to a Stop or a Move decides, never a refresh that merely lacks the route.
        if (NowPlayingAction.Stop in current.inFlight || NowPlayingAction.Move in current.inFlight) return
        if (fenceSeq?.let { refreshSeq <= it } == true) return
        end(lastTargetName)
    }

    /** It ended elsewhere: leave and tell Rooms (FR-002). */
    private fun end(targetName: String?) {
        if (finished) return
        finished = true
        messages.post(if (targetName != null) "Playback on $targetName ended" else "Playback ended")
        // After the notice: Rooms shows only the latest, and a failure not yet seen matters more.
        keeper.detach(owner)
        _state.update { it.copy(exit = Exit.Ended(targetName), sheet = null) }
    }

    /**
     * True while the screen is in composition. A covered Now Playing (Start Playback on top, MOB-008)
     * must not announce its playback's end: the snapshots it skipped are not replayed and the loop
     * may not restart, so [onVisible] asks for a refresh that decides.
     */
    private var visible = false
    private var shownBefore = false

    /** Foreground only: the screen calls this while it is visible (FR-003). */
    fun onVisible() {
        visible = true
        session.acquire()
        // Showing again (Start Playback closed), or first showing a playback the session no longer
        // lists while it was already connected: nothing else may be coming, so a read decides.
        if (shownBefore || listedAsGone()) session.requestRefresh()
        shownBefore = true
        takeKeepFailure()
    }

    /** False while a fence is still open: whoever set it has already asked for the read. */
    private fun listedAsGone(): Boolean {
        val s = session.state.value as? SessionState.Connected ?: return false
        val snapshot = s.snapshot ?: return false
        if (fenceSeq?.let { s.refreshSeq <= it } == true) return false
        return NowPlayingBuilder.build(snapshot, followedRouteId) is NowPlayingContent.Gone
    }

    fun onHidden() {
        visible = false
        session.release()
    }

    /** A keep failure counts as said only once its message has been on screen. */
    fun consumeMessage() {
        val shown = _state.value.message
        _state.update { it.copy(message = null) }
        val failure = keeper.failures.value[owner] ?: return
        if (shown == keepFailureMessage(failure)) keeper.consume(owner) else takeKeepFailure()
    }

    fun consumeExit() = _state.update { it.copy(exit = null) }

    // ---- Helpers -------------------------------------------------------------------------------

    /** The playback, only while the hub answers and nothing else has ended the screen. */
    private fun liveContent(): NowPlayingContent.Playback? {
        val s = _state.value
        return if (s.controlsEnabled) s.content else null
    }

    private fun reportFailure(
        action: UserAction,
        targetName: String,
        error: HubError,
        roomName: (String) -> String? = { null },
    ) = _state.update { it.copy(message = actionErrorMessage(action, targetName, error, roomName)) }

    /** Room names from the session's latest snapshot, for the `outputId` of a refusal. */
    private fun roomNames(): (String) -> String? {
        val rooms = (session.state.value as? SessionState.Connected)?.snapshot?.rooms.orEmpty()
        return { id -> rooms.firstOrNull { it.id == id }?.name }
    }

    /** Marks [action] in flight (its control is disabled, FR-013); false if it already was. */
    private fun startAction(action: NowPlayingAction): Boolean {
        var started = false
        _state.update { if (action in it.inFlight) it else it.copy(inFlight = it.inFlight + action).also { started = true } }
        return started
    }

    private fun finishAction(action: NowPlayingAction) = _state.update { it.copy(inFlight = it.inFlight - action) }

    // ---- Stop, Pause / Resume ------------------------------------------------------------------

    fun onStop() {
        val content = liveContent() ?: return
        val repo = session.repository ?: return
        if (!startAction(NowPlayingAction.Stop)) return
        val id = followedRouteId
        viewModelScope.launch {
            val result = repo.stopRoute(id)
            finishAction(NowPlayingAction.Stop)
            when {
                result is HubResult.Ok -> {
                    finished = true
                    keeper.detach(owner)
                    _state.update { it.copy(exit = Exit.Stopped) }
                }
                // Already gone: it ended elsewhere, so the usual notice rather than an error.
                result is HubResult.Err && result.error is HubError.Rejected && result.error.status == 404 ->
                    end(content.target.name)
                result is HubResult.Err -> reportFailure(UserAction.Stop, content.target.name, result.error)
            }
            session.requestRefresh()
        }
    }

    fun onPauseResume() {
        val content = liveContent() ?: return
        if (!content.pauseVisible || !content.pauseEnabled) return
        val repo = session.repository ?: return
        if (!startAction(NowPlayingAction.PauseResume)) return
        val id = followedRouteId
        val pause = !content.paused
        viewModelScope.launch {
            val result = repo.setRoutePaused(id, pause)
            finishAction(NowPlayingAction.PauseResume)
            if (result is HubResult.Err) {
                reportFailure(if (pause) UserAction.Pause else UserAction.Resume, content.target.name, result.error)
            }
            session.requestRefresh()
        }
    }

    // ---- Keep station --------------------------------------------------------------------------

    /** The playback is not touched; "Kept" comes from the hub's state, never from this tap. */
    fun onKeep() {
        val content = liveContent() ?: return
        if (content.keep != KeepState.Offer) return
        val snapshot = (session.state.value as? SessionState.Connected)?.snapshot ?: return
        val source = snapshot.sources.firstOrNull { it.id == content.sourceId } ?: return
        keeper.keep(source, owner)
    }

    /** Taken only while on screen: one left untaken still reaches Rooms if this screen goes. */
    private fun takeKeepFailure() {
        if (!visible) return
        val failure = keeper.failures.value[owner] ?: return
        _state.update { it.copy(message = keepFailureMessage(failure)) }
    }

    // ---- Volume and mute -----------------------------------------------------------------------

    private fun pill(key: String): PillModel? {
        val section = liveContent()?.volume ?: return null
        return if (key == section.main.key) section.main else section.members.firstOrNull { it.key == key }
    }

    fun onVolumeDragStart(pillKey: String) {
        val pill = pill(pillKey) ?: return
        if (pill.muted || pill.roomVolumes.isEmpty()) return
        // A release the hub has not confirmed yet is the base of the next drag.
        val pending = volume.pending.value
        volume.start(pillKey, pill.label, pill.roomVolumes.mapValues { (room, v) -> pending[room] ?: v })
    }

    fun onVolumeDrag(pillKey: String, value: Int) = volume.drag(pillKey, value)

    fun onVolumeDragEnd(pillKey: String, value: Int) = volume.end(pillKey, value)

    fun onMuteToggle() {
        val section = liveContent()?.volume ?: return
        val mute = section.mute
        if (!mute.enabled) return
        val repo = session.repository ?: return
        if (!startAction(NowPlayingAction.Mute)) return
        val muted = !mute.muted
        viewModelScope.launch {
            val result = when (val t = mute.target) {
                is Target.Room -> repo.setRoomMute(t.id, muted)
                is Target.Group -> repo.setGroupMute(t.id, muted)
                // The builder never offers a mute for an unknown target.
                is Target.Unknown -> HubResult.Err(HubError.Unexpected)
            }
            finishAction(NowPlayingAction.Mute)
            if (result is HubResult.Err) reportFailure(UserAction.Mute(on = muted), mute.name, result.error)
            // The button shows the hub's state only: the refresh is the confirmation (research R9).
            session.requestRefresh()
        }
    }

    // ---- Move to room… -------------------------------------------------------------------------

    fun onOpenMove() {
        val content = liveContent() ?: return
        if (!content.moveVisible || NowPlayingAction.Move in _state.value.inFlight) return
        val snapshot = (session.state.value as? SessionState.Connected)?.snapshot ?: return
        val destinations = MoveDestinations.build(snapshot, followedRouteId) ?: return
        _state.update { it.copy(sheet = MoveSheetState(destinations, selected = null)) }
    }

    fun onSelect(target: Target) {
        _state.update { current ->
            val sheet = current.sheet ?: return@update current
            val ok = sheet.content.rooms.plus(sheet.content.groups).any { it.target == target && it.selectable }
            if (ok) current.copy(sheet = sheet.copy(selected = target)) else current
        }
    }

    fun onDismissMove() = _state.update { it.copy(sheet = null) }

    fun onConfirmMove() {
        val content = liveContent() ?: return
        val sheet = _state.value.sheet ?: return
        val selected = sheet.selected ?: return
        val repo = session.repository ?: return
        if (!startAction(NowPlayingAction.Move)) return
        val id = followedRouteId
        val destination = sheet.content.rooms.plus(sheet.content.groups).first { it.target == selected }
        viewModelScope.launch {
            var result = repo.transferRoute(id, selected)
            // A room is rejoining the playback; the hub says this clears within moments. Move
            // stays busy and the sheet open while it waits, and closing the screen cancels it.
            if (result is HubResult.Err && result.error.isRouteChanging) {
                delay(MOVE_RETRY_DELAY)
                result = repo.transferRoute(id, selected)
            }
            when (result) {
                is HubResult.Ok -> {
                    // Follow the id the hub answers (the same one since API 0.1.22, a new one
                    // before), and ignore refreshes that started before this moment.
                    fenceSeq = session.startedSeq
                    followedRouteId = result.value.id
                    finishAction(NowPlayingAction.Move)
                    _state.update { it.copy(sheet = null) }
                }

                is HubResult.Err -> {
                    finishAction(NowPlayingAction.Move)
                    _state.update { it.copy(sheet = null) }
                    reportFailure(UserAction.Move(destination.ctaName), content.sourceName, result.error, roomNames())
                }
            }
            session.requestRefresh()
        }
    }

    private val HubError.isRouteChanging: Boolean
        get() = this is HubError.Rejected && reason == RefusalReason.ROUTE_CHANGING_OUTPUTS

    private companion object {
        const val FOLLOWED_KEY = "followedRouteId"
        val MOVE_RETRY_DELAY = 1.seconds
    }
}
