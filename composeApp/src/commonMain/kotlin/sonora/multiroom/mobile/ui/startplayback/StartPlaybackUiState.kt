package sonora.multiroom.mobile.ui.startplayback

import sonora.multiroom.mobile.domain.CannotPlay
import sonora.multiroom.mobile.domain.Consequence
import sonora.multiroom.mobile.domain.FixedTargetCard
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.RadioRows
import sonora.multiroom.mobile.domain.Station
import sonora.multiroom.mobile.domain.StartPlaybackContent
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.session.Connection

/** What the Play button says (FR-012). */
sealed interface PlayLabel {
    data object Play : PlayLabel
    data class PlaySource(val source: String, val target: String) : PlayLabel
    data class PlayLink(val target: String) : PlayLabel
    data object Starting : PlayLabel
}

/** How the screen is over; the screen consumes it and the navigation acts on it. */
sealed interface StartExit {
    data object Closed : StartExit

    /** Leave the app: the share that opened this screen is what started it (MOB-011). */
    data object ExitApp : StartExit

    /** Replace this screen with Now Playing for [routeId] (FR-015). */
    data class Started(val routeId: String, val startedAfterSeq: Long, val targetName: String) : StartExit
}

/**
 * Another start that is still pending, shown in place of the screen's own choices, which wait
 * untouched until it has finished (MOB-011).
 */
data class OtherStart(
    val link: String?,
    val sourceId: String?,
    val station: Station?,
    val target: Target,
    /** "Starting <what> in <target>…". */
    val line: String,
)

data class StartPlaybackUiState(
    /** Null: no hub address saved. */
    val address: HubAddress? = null,
    val connection: Connection = Connection.Loading,
    /** Null before the first snapshot. */
    val content: StartPlaybackContent? = null,
    val linkText: String = "",
    /** "Enter a web address (https://…)" is showing (FR-006). */
    val linkMessageShown: Boolean = false,
    val selectedSourceId: String? = null,
    /**
     * The station chosen on the radio screen, only while the hub offers radio (the "effective
     * station"): a restored one stays unseen until the hub has said so. Excludes a source and a link.
     */
    val selectedStation: Station? = null,
    /** The "Or a radio station" section; null while radio is not offered. */
    val radio: RadioRows? = null,
    /** One-shot: push the radio screen. The screen consumes it. */
    val openRadio: Boolean = false,
    /** In Change source mode always the fixed target. */
    val selectedTarget: Target? = null,
    /**
     * Change source: opened with a fixed target, even before the first snapshot, so the title and
     * layout do not jump. The screen then draws [fixed] in place of the target picker.
     */
    val changeSource: Boolean = false,
    /** Change source only; null until the first snapshot. */
    val fixed: FixedTargetCard? = null,
    /** Why the selected source cannot play; Play is then off. */
    val cannotPlay: CannotPlay? = null,
    /** Only while something to play and a target are both selected. */
    val consequence: Consequence? = null,
    val starting: Boolean = false,
    val playLabel: PlayLabel = PlayLabel.Play,
    val playEnabled: Boolean = false,
    /** One-shot failure text (FR-016). */
    val message: String? = null,
    val exit: StartExit? = null,
    val otherStart: OtherStart? = null,
) {
    /** What the screen draws as chosen: its own choices, or the pending start's. */
    val shownLinkText: String get() = if (otherStart != null) otherStart.link.orEmpty() else linkText
    val shownSourceId: String? get() = if (otherStart != null) otherStart.sourceId else selectedSourceId
    val shownTarget: Target? get() = otherStart?.target ?: selectedTarget

    /** Nothing can be changed or started. */
    val locked: Boolean get() = starting || otherStart != null
}
