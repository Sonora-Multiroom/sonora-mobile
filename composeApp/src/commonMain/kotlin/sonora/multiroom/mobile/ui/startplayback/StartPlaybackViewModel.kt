package sonora.multiroom.mobile.ui.startplayback

import sonora.multiroom.mobile.data.RadioStore
import sonora.multiroom.mobile.data.decodeStation
import sonora.multiroom.mobile.data.encodeStation
import sonora.multiroom.mobile.domain.ConsequenceLine
import sonora.multiroom.mobile.domain.FixedTarget
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.LinkCheck
import sonora.multiroom.mobile.domain.PendingStart
import sonora.multiroom.mobile.domain.checkLink
import sonora.multiroom.mobile.domain.StartConsequence
import sonora.multiroom.mobile.domain.StartNames
import sonora.multiroom.mobile.domain.StartOrigin
import sonora.multiroom.mobile.domain.StartPlaybackBuilder
import sonora.multiroom.mobile.domain.StartPlaybackContent
import sonora.multiroom.mobile.domain.StartWhat
import sonora.multiroom.mobile.domain.Station
import sonora.multiroom.mobile.domain.hideListedStations
import sonora.multiroom.mobile.domain.radioRows
import sonora.multiroom.mobile.domain.stationDisplayName
import sonora.multiroom.mobile.domain.stationsCannotPlay
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.session.Connection
import sonora.multiroom.mobile.ui.session.HubSession
import sonora.multiroom.mobile.ui.session.PlaybackStarter
import sonora.multiroom.mobile.ui.session.RadioAvailability
import sonora.multiroom.mobile.ui.session.RadioOffer
import sonora.multiroom.mobile.ui.session.StationPicker
import sonora.multiroom.mobile.ui.session.SessionState
import sonora.multiroom.mobile.ui.session.SharedDrafts
import sonora.multiroom.mobile.ui.session.ShareUse
import sonora.multiroom.mobile.ui.session.StartAttempt
import sonora.multiroom.mobile.ui.radio.RadioText
import sonora.multiroom.mobile.ui.startFailureMessage
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Start Playback: what to play, where, and the Play button. Everything shown is derived from the
 * shared [HubSession] snapshot; the request itself runs in the app-scoped [PlaybackStarter]
 * (research R9, R12).
 */
class StartPlaybackViewModel(
    private val initialTargetId: String?,
    /** Change source (MOB-008): the addressed room or group; there is no picker then. */
    private val fixedTarget: Target?,
    fixedName: String?,
    private val savedState: SavedStateHandle,
    private val session: HubSession,
    private val starter: PlaybackStarter,
    /** This entry's destination key: what the starter knows this screen's start by (MOB-011). */
    private val owner: Any,
    private val availability: RadioAvailability,
    private val picker: StationPicker,
    store: RadioStore,
    /** Set when a share opened the screen (MOB-011); its draft waits in [drafts]. */
    private val shareId: Long?,
    private val drafts: SharedDrafts,
    private val shareUse: ShareUse,
) : ViewModel() {
    private val _state = MutableStateFlow(StartPlaybackUiState())
    val state: StateFlow<StartPlaybackUiState> = _state.asStateFlow()

    private var snapshot: HubSnapshot? = null

    /** What the hub lists, before stations shown in the radio section are left out. */
    private var baseContent: StartPlaybackContent? = null

    // Radio (MOB-009). The chosen station is only ever read through the effective value in `derive`.
    private var rawStation: Station? = savedState.get<String>(STATION_KEY)?.let(::decodeStation)
    private var offer = RadioOffer.Unknown
    private var recent: List<Station> = emptyList()
    private val recentFlow = store.recent

    /** Names captured when Play was tapped, for the hand-off to Now Playing. */
    private var pendingNames: StartNames? = null

    /**
     * The start succeeded and the screen is leaving. Later snapshots already hold the new playback
     * and would show it as "already playing" or "will stop" while the screen animates out.
     */
    private var started = false

    /** A start of another screen, or of a direct share, that is still pending (MOB-011). */
    private var other: PendingStart? = null

    init {
        if (fixedTarget != null && savedState.get<String>(FIXED_NAME_KEY) == null && fixedName != null) {
            savedState[FIXED_NAME_KEY] = fixedName
        }
        if (shareId != null) takeSharedDraft(shareId)
        val linkText = savedState.get<String>(LINK_KEY).orEmpty()
        _state.update {
            it.copy(
                linkText = linkText,
                // Shared text that is no address says so at once, as a paste does.
                linkMessageShown = shareId != null && checkLink(linkText) == LinkCheck.Invalid,
                message = savedState.get<String>(SHARE_MESSAGE_KEY),
                selectedSourceId = savedState.get<String>(SOURCE_KEY),
                selectedTarget = fixedTarget ?: savedState.get<String>(TARGET_KEY)?.let(::decodeTarget),
                changeSource = fixedTarget != null,
            )
        }
        viewModelScope.launch { session.state.collect(::onSession) }
        viewModelScope.launch { starter.attempt.collect(::onAttempt) }
        viewModelScope.launch {
            starter.pending.collect { pending ->
                other = pending?.takeIf { it.owner != owner }
                if (!started) _state.update(::derive)
            }
        }
        viewModelScope.launch {
            availability.state.collect { state ->
                val previous = offer
                offer = state
                // A station chosen under an offer that is gone (or was never confirmed) does not wait for a
                // later one: it is dropped for good, so it cannot return with another answer or hub.
                if (state == RadioOffer.NotOffered || (previous == RadioOffer.Offered && state != RadioOffer.Offered)) clearStation()
                if (started) return@collect
                _state.update(::derive)
            }
        }
        viewModelScope.launch {
            recentFlow.collect { list ->
                recent = list
                if (started) return@collect
                _state.update(::derive)
            }
        }
        viewModelScope.launch {
            picker.gone.filter { it }.collect {
                picker.consumeGone()
                clearStation()
                if (!started) _state.update { derive(it.copy(message = RadioText.RADIO_GONE)) }
            }
        }
        viewModelScope.launch {
            picker.picked.filterNotNull().collect { station ->
                onSelectStation(station)
                picker.consumePicked()
            }
        }
    }

    /**
     * The first time, the draft moves into the saved state, which from then on is all there is; the
     * opening preselection is skipped.
     */
    private fun takeSharedDraft(id: Long) {
        drafts.take(id)?.let { draft ->
            savedState[LINK_KEY] = draft.link
            savedState[TARGET_KEY] = draft.target?.let(::encodeTarget)
            savedState[SHARE_MESSAGE_KEY] = draft.message
            savedState[EXIT_ON_CLOSE_KEY] = draft.exitOnClose
            savedState[PRESELECTED_KEY] = true
        }
        if (savedState.get<Boolean>(EXIT_ON_CLOSE_KEY) == true) drafts.rememberExitOnClose(id)
    }

    /** The user moved on from the failed direct share: its message must not be restored. */
    private fun forgetShareMessage() {
        savedState[SHARE_MESSAGE_KEY] = null
    }

    // ---- Session -------------------------------------------------------------------------------

    private fun onSession(s: SessionState) {
        if (started) return
        when (s) {
            SessionState.Initial -> Unit
            SessionState.NoAddress -> _state.update { it.copy(address = null) }
            is SessionState.Connected -> {
                _state.update { it.copy(address = s.address, connection = s.connection) }
                // While a start runs the hub may already list the new playback; the lists wait for the answer.
                if (_state.value.starting) return
                snapshot = s.snapshot
                s.snapshot?.let { rebuild(StartPlaybackBuilder.build(it)) }
                    ?: _state.update(::derive)
            }
        }
    }

    /** New content: prune what vanished, apply the opening preselection once, refresh derived fields. */
    private fun rebuild(content: StartPlaybackContent) {
        baseContent = content
        // Dropped for good, as under an offer that is gone.
        if (stationsCannotPlay()) clearStation()
        val fixed = fixedTarget?.let { t ->
            snapshot?.let { FixedTarget.of(it, t, savedState.get<String>(FIXED_NAME_KEY)) }
                ?.also { savedState[FIXED_NAME_KEY] = it.name }
        }
        _state.update { current ->
            var sourceId = current.selectedSourceId?.takeIf { id -> content.sources.any { it.id == id } }
            var target = if (fixedTarget != null) fixedTarget
            else current.selectedTarget?.takeIf { t -> content.targets.any { it.target == t && it.selectable } }
            if (fixedTarget == null && !savedState.get<Boolean>(PRESELECTED_KEY).let { it == true }) {
                savedState[PRESELECTED_KEY] = true
                if (target == null && initialTargetId != null) {
                    target = content.targets.firstOrNull { it.target == Target.Room(initialTargetId) && it.selectable }?.target
                }
            }
            if (sourceId != current.selectedSourceId || target != current.selectedTarget) save(sourceId, target, current.linkText)
            derive(current.copy(content = content, selectedSourceId = sourceId, selectedTarget = target, fixed = fixed))
        }
    }

    /** What would be played: the chosen station, else the selected source, else a valid link. */
    private fun whatOf(s: StartPlaybackUiState, station: Station?): StartWhat? = when {
        station != null -> StartWhat.Station(station)
        s.selectedSourceId != null -> StartWhat.Source(s.selectedSourceId)
        else -> (checkLink(s.linkText) as? LinkCheck.Valid)?.let { StartWhat.Link(it.uri) }
    }

    private fun stationsCannotPlay() = snapshot?.let { stationsCannotPlay(it.sources) } == true

    /** Fields that follow from the others: the Play label, the consequence, whether Play can be tapped. */
    private fun derive(s: StartPlaybackUiState): StartPlaybackUiState {
        // A chosen station counts only while the hub offers radio and can play stations; everything below
        // reads these two values.
        val radioOffered = offer == RadioOffer.Offered && !stationsCannotPlay()
        val station = rawStation?.takeIf { radioOffered }
        val pendingElsewhere = other?.let(::otherStartOf)
        val rows = radioRows(
            radioOffered, recent,
            if (pendingElsewhere != null) pendingElsewhere.station else station,
        )
        val shownSourceId = if (pendingElsewhere != null) pendingElsewhere.sourceId else s.selectedSourceId
        val content = baseContent?.let { it.copy(sources = hideListedStations(it.sources, rows, shownSourceId)) }
        val what = whatOf(s, station)
        val source = content?.sources?.firstOrNull { it.id == s.selectedSourceId }
        val sourceName = source?.name
        val targetName = if (fixedTarget != null) s.fixed?.takeIf { it.unusable == null }?.name
        else content?.targets?.firstOrNull { it.target == s.selectedTarget }?.name
        val hasWhat = if (what is StartWhat.Source) sourceName != null else what != null
        val ready = hasWhat && targetName != null
        val busy = s.starting || pendingElsewhere != null
        val label = when {
            busy -> PlayLabel.Starting
            ready && what is StartWhat.Source -> PlayLabel.PlaySource(sourceName!!, targetName!!)
            ready && what is StartWhat.Station -> PlayLabel.PlaySource(stationDisplayName(what.station), targetName!!)
            ready -> PlayLabel.PlayLink(targetName!!)
            else -> PlayLabel.Play
        }
        // What the screen's own choices would stop is not what is on screen while another start runs.
        val cannotPlay = source?.cannotPlay?.takeIf { pendingElsewhere == null }
        val consequence = snapshot?.takeIf { ready && pendingElsewhere == null && cannotPlay == null }
            ?.let { StartConsequence.of(it, what!!, s.selectedTarget!!) }
        return s.copy(
            content = content,
            selectedStation = station,
            radio = rows,
            playLabel = label,
            // A start the hub would refuse as "already playing" is not offered.
            playEnabled = ready && !busy && cannotPlay == null && s.connection == Connection.Live &&
                consequence?.line !is ConsequenceLine.AlreadyPlaying,
            consequence = consequence,
            cannotPlay = cannotPlay,
            otherStart = pendingElsewhere,
        )
    }

    private fun otherStartOf(pending: PendingStart): OtherStart {
        val what = pending.what
        return OtherStart(
            link = (what as? StartWhat.Link)?.uri,
            sourceId = (what as? StartWhat.Source)?.id,
            station = (what as? StartWhat.Station)?.station,
            target = pending.target,
            line = pendingStartText(pending.names.source, pending.names.target),
        )
    }

    private fun save(sourceId: String?, target: Target?, link: String) {
        savedState[SOURCE_KEY] = sourceId
        savedState[TARGET_KEY] = target?.let(::encodeTarget)
        savedState[LINK_KEY] = link
    }

    // ---- Selection -----------------------------------------------------------------------------

    fun onSelectSource(id: String) {
        _state.update { current ->
            val option = current.content?.sources?.firstOrNull { it.id == id }
            if (current.locked || option == null || option.cannotPlay != null) return@update current
            // At most one selection: a source clears the link (FR-005).
            forgetShareMessage()
            clearStation()
            save(id, current.selectedTarget, "")
            derive(current.copy(selectedSourceId = id, linkText = "", linkMessageShown = false))
        }
    }

    // ---- A radio station (MOB-009) -------------------------------------------------------------

    /** Chosen on the radio screen or from a recent row: deselects a source and empties the link. */
    fun onSelectStation(station: Station) {
        _state.update { current ->
            if (current.locked) return@update current
            forgetShareMessage()
            rawStation = station
            savedState[STATION_KEY] = encodeStation(station)
            save(null, current.selectedTarget, "")
            derive(current.copy(selectedSourceId = null, linkText = "", linkMessageShown = false))
        }
    }

    private fun clearStation() {
        if (rawStation == null) return
        rawStation = null
        savedState[STATION_KEY] = null
    }

    /** "Find a radio station" or "Change": asks the screen to push the radio screen. */
    fun onOpenRadio() = _state.update { it.copy(openRadio = true) }

    fun consumeOpenRadio() = _state.update { it.copy(openRadio = false) }


    fun onSelectTarget(target: Target) {
        if (fixedTarget != null) return
        _state.update { current ->
            if (current.locked || current.content?.targets?.any { it.target == target && it.selectable } != true) {
                return@update current
            }
            forgetShareMessage()
            save(current.selectedSourceId, target, current.linkText)
            derive(current.copy(selectedTarget = target))
        }
    }

    // ---- Link ----------------------------------------------------------------------------------

    /** Typing or pasting: a non-empty link deselects the source (FR-005). A bigger jump is a paste (R11). */
    fun onLinkChange(text: String) {
        val pasted = text.length - _state.value.linkText.length > 1
        setLink(text, showMessage = pasted)
    }

    /** The field's value was replaced by pasted [text]. */
    fun onLinkPasted(text: String) = setLink(text, showMessage = true)

    fun onLinkFocusLost() = setLink(_state.value.linkText, showMessage = true)

    fun onLinkDone() = setLink(_state.value.linkText, showMessage = true)

    private fun setLink(text: String, showMessage: Boolean) {
        _state.update { current ->
            if (current.locked) return@update current
            val check = checkLink(text)
            if (text != current.linkText) forgetShareMessage()
            val sourceId = if (check == LinkCheck.Empty) current.selectedSourceId else null
            // The message appears on request and only for invalid text; it clears once the text is fine.
            val shown = check == LinkCheck.Invalid && (showMessage || current.linkMessageShown)
            save(sourceId, current.selectedTarget, text)
            // Typing a link deselects a chosen station as it deselects a source.
            if (check != LinkCheck.Empty) clearStation()
            derive(current.copy(linkText = text, linkMessageShown = shown, selectedSourceId = sourceId))
        }
    }

    // ---- Play ----------------------------------------------------------------------------------

    fun onPlay() {
        val s = _state.value
        if (!s.playEnabled) return
        val content = s.content ?: return
        val what = whatOf(s, s.selectedStation) ?: return
        val (target, targetName) = if (fixedTarget != null) {
            fixedTarget to (s.fixed?.name ?: return)
        } else {
            content.targets.firstOrNull { it.target == s.selectedTarget }?.let { it.target to it.name } ?: return
        }
        val sourceName = when (what) {
            is StartWhat.Source -> content.sources.firstOrNull { it.id == what.id }?.name ?: return
            is StartWhat.Station -> stationDisplayName(what.station)
            is StartWhat.Link -> null
        }
        val names = StartNames(sourceName, targetName)
        pendingNames = names
        forgetShareMessage()
        val origin = if (shareId != null) StartOrigin.Share else StartOrigin.StartPlayback
        if (shareId != null) shareUse.record(target)
        starter.start(what, target, names, origin, owner)
    }

    private fun onAttempt(attempt: StartAttempt?) {
        // Another screen's start is none of this one's business (MOB-011).
        if (attempt != null && attempt.owner != owner) return
        when (attempt) {
            null -> if (!started && _state.value.starting) {
                _state.update { derive(it.copy(starting = false)) }
                // What the hub reported while the start ran was left aside.
                onSession(session.state.value)
            }
            is StartAttempt.Starting -> _state.update { derive(it.copy(starting = true)) }
            is StartAttempt.Done -> {
                val name = pendingNames?.target ?: ""
                // Stays as it was ("Starting…", selections locked) until the screen is gone.
                started = true
                _state.update { it.copy(exit = StartExit.Started(attempt.route.id, attempt.startedAfterSeq, name)) }
                starter.consume(owner)
            }
            is StartAttempt.Failed -> {
                _state.update { derive(it.copy(starting = false, message = startFailureMessage(attempt.failure))) }
                starter.consume(owner)
                // What the hub reported while the start ran was left aside, and may be all it says.
                onSession(session.state.value)
            }
        }
    }

    // ---- Closing and lifecycle -----------------------------------------------------------------

    /** Close or Back. A start in flight carries on and reports to Rooms (research R9). */
    fun onClose() {
        starter.detach(owner)
        val exit = if (savedState.get<Boolean>(EXIT_ON_CLOSE_KEY) == true) StartExit.ExitApp else StartExit.Closed
        _state.update { it.copy(exit = exit) }
    }

    /** Foreground only: the screen calls this while it is visible (FR-002). */
    fun onVisible() {
        session.acquire()
        // Asked each time the screen opens, never on the poll: the inventory changes only on a hub restart.
        askJob?.cancel()
        askJob = viewModelScope.launch {
            if (availability.refresh() || availability.state.value != RadioOffer.Unknown) return@launch
            // The hub did not answer: once more, after the first refresh that started after that failure.
            // The session may still say "live" from before the network was lost, so that is not waited on.
            val fence = session.startedSeq
            session.requestRefresh()
            session.state.first { it is SessionState.Connected && it.refreshSeq > fence }
            availability.refresh()
        }
    }

    private var askJob: Job? = null

    fun onHidden() {
        askJob?.cancel()
        session.release()
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun consumeExit() = _state.update { it.copy(exit = null) }

    override fun onCleared() {
        starter.detach(owner)
    }

    private companion object {
        const val SOURCE_KEY = "sourceId"
        const val STATION_KEY = "station"
        const val TARGET_KEY = "target"
        const val LINK_KEY = "link"
        const val PRESELECTED_KEY = "preselected"
        const val FIXED_NAME_KEY = "fixedName"
        const val SHARE_MESSAGE_KEY = "shareMessage"
        const val EXIT_ON_CLOSE_KEY = "exitOnClose"

        fun encodeTarget(t: Target): String = when (t) {
            is Target.Room -> "room:${t.id}"
            is Target.Group -> "group:${t.id}"
            is Target.Unknown -> "unknown:${t.id}"
        }

        fun decodeTarget(s: String): Target? = when {
            s.startsWith("room:") -> Target.Room(s.removePrefix("room:"))
            s.startsWith("group:") -> Target.Group(s.removePrefix("group:"))
            else -> null
        }
    }
}
