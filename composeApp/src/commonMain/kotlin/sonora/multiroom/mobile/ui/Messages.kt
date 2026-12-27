package sonora.multiroom.mobile.ui

import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.domain.CannotPlay
import sonora.multiroom.mobile.data.RefusalReason
import sonora.multiroom.mobile.domain.StartNames

/** What the user was doing when a request failed. */
sealed interface UserAction {
    data object Volume : UserAction
    data object Stop : UserAction
    data object Pause : UserAction
    data object Resume : UserAction

    /** [on] is the state being asked for: true = mute everything. */
    data class MasterMute(val on: Boolean) : UserAction

    /** Mute or unmute one room or group; [on] is the state being asked for. */
    data class Mute(val on: Boolean) : UserAction

    /** Move a playback; the target name passed to [actionErrorMessage] is the source's name. */
    data class Move(val destination: String) : UserAction
}

/**
 * The only place error copy is written (contracts/hub-repository.md "User-facing messages"). It
 * never includes anything the hub said, so hub wording cannot reach the screen (Constitution V).
 */
fun actionErrorMessage(
    action: UserAction,
    targetName: String,
    error: HubError,
    roomName: (outputId: String) -> String? = { null },
): String {
    val unreachable = error is HubError.Unreachable
    val gone = error is HubError.Rejected && error.status == 404
    val reason = " Can't reach the hub."
    return when (action) {
        UserAction.Volume -> when {
            unreachable -> "Couldn't change the volume in $targetName.$reason"
            gone -> "$targetName is no longer on the hub."
            else -> "Couldn't change the volume in $targetName."
        }

        UserAction.Stop -> verbMessage("stop", targetName, unreachable, gone)
        UserAction.Pause -> verbMessage("pause", targetName, unreachable, gone)
        UserAction.Resume -> verbMessage("resume", targetName, unreachable, gone)

        is UserAction.MasterMute -> {
            val verb = if (action.on) "mute" else "unmute"
            if (unreachable) "Couldn't $verb all rooms.$reason" else "Couldn't $verb all rooms."
        }

        is UserAction.Mute -> {
            val verb = if (action.on) "mute" else "unmute"
            when {
                unreachable -> "Couldn't $verb $targetName.$reason"
                gone -> "$targetName is no longer on the hub."
                else -> "Couldn't $verb $targetName."
            }
        }

        // A 404 cannot tell a vanished playback from a vanished destination: general text.
        is UserAction.Move -> {
            val off = turnedOff(error, action.destination, targetName, roomName)
            val refused = moveRefusal(error, targetName, action.destination, roomName)
            when {
                off != null -> turnedOffMessage(off)
                refused != null -> startFailureMessage(refused)
                // Only after the one quiet retry: a room is still rejoining the playback.
                error is HubError.Rejected && error.reason == RefusalReason.ROUTE_CHANGING_OUTPUTS ->
                    "Couldn't move $targetName to ${action.destination}. Try again in a moment."
                unreachable -> "Couldn't move $targetName to ${action.destination}.$reason"
                else -> "Couldn't move $targetName to ${action.destination}."
            }
        }
    }
}

private fun verbMessage(verb: String, targetName: String, unreachable: Boolean, gone: Boolean): String = when {
    unreachable -> "Couldn't $verb $targetName. Can't reach the hub."
    gone -> "That playback has already ended."
    else -> "Couldn't $verb $targetName."
}

/** What a refusal said is turned off; the copy is in [turnedOffMessage]. */
sealed interface TurnedOff {
    data class Room(val name: String) : TurnedOff
    data class Group(val name: String) : TurnedOff
    data class Source(val name: String) : TurnedOff

    /** Every room of the group [group] is turned off. */
    data class AllRooms(val group: String) : TurnedOff
}

/**
 * The thing a start or move refusal says is turned off, or null when the refusal says nothing of
 * the kind. The reason decides whatever the HTTP status. [target] is the chosen target's name,
 * used when the hub names no room or one this app does not know; [source] is null for a link,
 * which then has nothing to name.
 */
fun turnedOff(error: HubError, target: String, source: String?, roomName: (outputId: String) -> String?): TurnedOff? {
    if (error !is HubError.Rejected) return null
    return when (error.reason) {
        RefusalReason.OUTPUT_DISABLED -> TurnedOff.Room(error.outputId?.let(roomName) ?: target)
        RefusalReason.GROUP_DISABLED -> TurnedOff.Group(target)
        RefusalReason.ALL_MEMBERS_DISABLED -> TurnedOff.AllRooms(target)
        RefusalReason.INPUT_DISABLED -> source?.let { TurnedOff.Source(it) }
        else -> null
    }
}

fun turnedOffMessage(t: TurnedOff): String = when (t) {
    is TurnedOff.Room -> "${t.name} is turned off"
    is TurnedOff.Group -> "${t.name} is turned off"
    is TurnedOff.Source -> "${t.name} is turned off"
    is TurnedOff.AllRooms -> "All rooms in ${t.group} are turned off"
}

/** Why starting playback failed (research R6); the copy is in [startFailureMessage]. */
sealed interface StartFailure {
    /** The lists on screen are out of date: the caller asks the hub for a fresh snapshot. */
    val needsRefresh: Boolean get() = this is TurnedOff || this is StoppedByCommand || this is RouteEnded

    data class TurnedOff(val what: sonora.multiroom.mobile.ui.TurnedOff) : StartFailure
    data class RoomFull(val room: String) : StartFailure
    data class AlreadyThere(val source: String, val room: String) : StartFailure
    data object LinkUnusable : StartFailure
    data object LinkUnreachable : StartFailure
    data object ServiceDown : StartFailure
    data class NoLongerOnHub(val name: String) : StartFailure
    data object HubUnreachable : StartFailure
    data object Other : StartFailure

    /** A station could not be started; the hub gave no reason worth showing (MOB-009). */
    data class StationFailed(val name: String) : StartFailure

    /** The hub could not resolve a link and said why (HUB-042, HUB-044). */
    data class LinkRefused(val why: LinkRefusal) : StartFailure

    // Refusals a move shares with a start. [source] is null for a link, which has no name yet.
    data class OutputUnreachable(val room: String) : StartFailure
    data class StoppedByCommand(val source: String?) : StartFailure
    data class RouteEnded(val source: String?) : StartFailure
    data class RouteNotLive(val source: String?) : StartFailure
    data class SourceUnplayable(val source: String?) : StartFailure
}

/** What the hub found wrong with a link; the copy is in [startFailureMessage]. */
enum class LinkRefusal { Incomplete, Unsupported, Private, Blocked, Unreachable, AuthFailed, BadAnswer }

enum class StartKind { Source, Link, Station }

private fun linkRefusal(reason: String?): LinkRefusal? = when (reason) {
    RefusalReason.INVALID_INPUT -> LinkRefusal.Incomplete
    RefusalReason.UNSUPPORTED_RESOURCE -> LinkRefusal.Unsupported
    RefusalReason.PRIVATE_RESOURCE -> LinkRefusal.Private
    RefusalReason.BLOCKED_RESOURCE -> LinkRefusal.Blocked
    RefusalReason.UPSTREAM_UNAVAILABLE -> LinkRefusal.Unreachable
    RefusalReason.UPSTREAM_AUTH_FAILED -> LinkRefusal.AuthFailed
    RefusalReason.UPSTREAM_PROTOCOL_ERROR -> LinkRefusal.BadAnswer
    else -> null
}

/** The refusals that read the same for a start and a move (HUB-044). */
private fun sharedRefusal(reason: String?, source: String?, room: String): StartFailure? = when (reason) {
    RefusalReason.OUTPUT_UNREACHABLE -> StartFailure.OutputUnreachable(room)
    RefusalReason.STOPPED_BY_COMMAND -> StartFailure.StoppedByCommand(source)
    RefusalReason.ROUTE_ENDED -> StartFailure.RouteEnded(source)
    RefusalReason.ROUTE_NOT_LIVE -> StartFailure.RouteNotLive(source)
    RefusalReason.INPUT_UNPLAYABLE -> StartFailure.SourceUnplayable(source)
    else -> null
}

private fun moveRefusal(
    error: HubError,
    source: String,
    destination: String,
    roomName: (outputId: String) -> String?,
): StartFailure? {
    if (error !is HubError.Rejected) return null
    val room = error.outputId?.let(roomName) ?: destination
    return when (error.reason) {
        RefusalReason.ROUTE_LIMIT_REACHED -> StartFailure.RoomFull(room)
        RefusalReason.INPUT_ALREADY_ON_OUTPUT -> StartFailure.AlreadyThere(source, room)
        else -> sharedRefusal(error.reason, source, room)
    }
}

/**
 * Maps a hub answer to a [StartFailure]. A `reason` decides whatever the status (the contract does
 * not document the status of admission refusals). [roomName] looks an `outputId` up in the latest
 * snapshot; a missing or unknown one falls back to the chosen target. A 404 cannot tell which of
 * source and target vanished, so the caller refines the name from a fresh snapshot (research R7).
 * `Unreachable` is only the answer when recovery (research R8) found nothing.
 */
fun startFailure(
    kind: StartKind,
    error: HubError,
    names: StartNames,
    roomName: (outputId: String) -> String?,
): StartFailure = when (error) {
    HubError.Unreachable -> StartFailure.HubUnreachable
    HubError.Unexpected -> if (kind == StartKind.Station) StartFailure.StationFailed(names.source ?: names.target) else StartFailure.Other
    is HubError.Rejected -> {
        val room = error.outputId?.let(roomName) ?: names.target
        val source = names.source
        val off = turnedOff(error, names.target, source, roomName)
        val refused = sharedRefusal(error.reason, source, room)
        when {
            error.reason == RefusalReason.ROUTE_LIMIT_REACHED -> StartFailure.RoomFull(room)
            error.reason == RefusalReason.INPUT_ALREADY_ON_OUTPUT ->
                if (kind == StartKind.Source && source != null) StartFailure.AlreadyThere(source, room) else StartFailure.Other
            off != null -> StartFailure.TurnedOff(off)
            refused != null -> refused
            error.status == 404 ->
                StartFailure.NoLongerOnHub(if (kind == StartKind.Source) source ?: names.target else names.target)
            // A hub without reasons still says something through the status.
            kind == StartKind.Link -> linkRefusal(error.reason)?.let { StartFailure.LinkRefused(it) }
                ?: when (error.status) {
                    400, 422 -> StartFailure.LinkUnusable
                    502 -> StartFailure.LinkUnreachable
                    503 -> StartFailure.ServiceDown
                    else -> StartFailure.Other
                }
            kind == StartKind.Station -> StartFailure.StationFailed(names.source ?: names.target)
            else -> StartFailure.Other
        }
    }
}

fun startFailureMessage(failure: StartFailure): String = when (failure) {
    is StartFailure.TurnedOff -> turnedOffMessage(failure.what)
    is StartFailure.RoomFull -> "${failure.room} can't play more at once"
    is StartFailure.AlreadyThere -> "${failure.source} is already playing in ${failure.room}"
    StartFailure.LinkUnusable -> "The hub couldn't play this link"
    StartFailure.LinkUnreachable -> "Couldn't reach that link"
    StartFailure.ServiceDown -> "That service isn't available right now. Try again later."
    is StartFailure.NoLongerOnHub -> "${failure.name} is no longer on the hub"
    StartFailure.HubUnreachable -> "Couldn't reach the hub"
    StartFailure.Other -> "Couldn't start playback"
    is StartFailure.StationFailed -> "Couldn't start ${failure.name}"
    is StartFailure.LinkRefused -> linkRefusalMessage(failure.why)
    is StartFailure.OutputUnreachable -> "The hub can't play to ${failure.room}. Its setup needs fixing."
    is StartFailure.StoppedByCommand -> "${failure.source ?: UNNAMED} was stopped by a newer command"
    is StartFailure.RouteEnded -> "${failure.source ?: UNNAMED} ended before the request was done"
    is StartFailure.RouteNotLive -> "${failure.source ?: UNNAMED} is still starting. Try again once it plays."
    is StartFailure.SourceUnplayable -> "The hub can't play ${failure.source ?: "this"} right now"
}

/** Stands for a source that has no name. */
private const val UNNAMED = "Playback"

private fun linkRefusalMessage(why: LinkRefusal): String = when (why) {
    LinkRefusal.Incomplete -> "That link isn't complete. Check it and try again."
    LinkRefusal.Unsupported -> "The hub can't play this kind of link"
    LinkRefusal.Private -> "That link is private"
    LinkRefusal.Blocked -> "The service doesn't allow this link to play here"
    LinkRefusal.Unreachable -> "Couldn't reach that service. Try again later."
    LinkRefusal.AuthFailed -> "The service turned the hub away. Try again later."
    LinkRefusal.BadAnswer -> "The hub couldn't understand that service. Try again later."
}

/** What the user was doing in Settings when a request failed. */
sealed interface SettingsAction {
    /** Turn a room, group or source on or off; [on] is the state asked for. */
    data class Turn(val on: Boolean) : SettingsAction

    /** Remove a runtime source. */
    data object Remove : SettingsAction
}

/** Why a Settings request failed (FR-013); the copy is in [settingsFailureMessage]. */
sealed interface SettingsFailure {
    /** The caller asks the hub for a fresh snapshot, because the list is out of date. */
    val needsRefresh: Boolean get() = false

    data class NoLongerOnHub(val name: String) : SettingsFailure {
        override val needsRefresh: Boolean get() = true
    }

    data object HubUnreachable : SettingsFailure
    data class CouldNotTurn(val name: String, val on: Boolean) : SettingsFailure
    data class CannotRemoveConfigured(val name: String) : SettingsFailure
    data class CouldNotRemove(val name: String) : SettingsFailure
}

/** Maps a hub answer to a [SettingsFailure]; null when the answer is not a failure for [action]. */
fun settingsFailure(action: SettingsAction, name: String, error: HubError): SettingsFailure? = when (action) {
    is SettingsAction.Turn -> when {
        error is HubError.Unreachable -> SettingsFailure.HubUnreachable
        error is HubError.Rejected && error.status == 404 -> SettingsFailure.NoLongerOnHub(name)
        else -> SettingsFailure.CouldNotTurn(name, action.on)
    }

    // Already gone is what the user wanted (FR-018).
    SettingsAction.Remove -> when {
        error is HubError.Rejected && error.status == 404 -> null
        error is HubError.Unreachable -> SettingsFailure.HubUnreachable
        error is HubError.Rejected && error.status == 400 -> SettingsFailure.CannotRemoveConfigured(name)
        else -> SettingsFailure.CouldNotRemove(name)
    }
}

fun settingsFailureMessage(failure: SettingsFailure): String = when (failure) {
    is SettingsFailure.NoLongerOnHub -> "${failure.name} is no longer on the hub"
    SettingsFailure.HubUnreachable -> "Couldn't reach the hub"
    is SettingsFailure.CouldNotTurn -> "Couldn't turn ${failure.name} ${if (failure.on) "on" else "off"}"
    is SettingsFailure.CannotRemoveConfigured -> "${failure.name} comes from the hub's configuration and can't be removed"
    is SettingsFailure.CouldNotRemove -> "Couldn't remove ${failure.name}"
}

/** What a failed radio request means for the radio screen (MOB-009); the wording is in `RadioText.kt`. */
enum class RadioFailure {
    /** The catalogue is slow or broken: a plain message with Retry. */
    Catalogue,

    /** No answer at all: the hub may be unreachable, which a fresh refresh decides. */
    HubUnreachable,

    /** The hub has no radio extension (any more). */
    Gone,
}

private const val RADIO_PROBLEM_PREFIX = "urn:multiroom:radio:"

/**
 * Classifies a radio request's error. A 404 that does not carry a radio problem type is the hub's
 * plain answer for a path it does not have, so the extension is gone; everything else the hub
 * says about the catalogue (and an answer the app cannot read) is the catalogue message, never
 * a status code or a title.
 */
fun radioFailure(error: HubError): RadioFailure = when {
    error is HubError.Unreachable -> RadioFailure.HubUnreachable
    error is HubError.Rejected && error.status == 404 && error.problemType?.startsWith(RADIO_PROBLEM_PREFIX) != true ->
        RadioFailure.Gone
    else -> RadioFailure.Catalogue
}

/** Why keeping a station failed (MOB-012). */
sealed interface KeepFailure {
    data object NoRoom : KeepFailure
    data class CouldNotKeep(val name: String) : KeepFailure
}

fun keepFailure(error: HubError, name: String): KeepFailure =
    if (error is HubError.Rejected && error.reason == RefusalReason.INPUT_STORE_FULL) KeepFailure.NoRoom
    else KeepFailure.CouldNotKeep(name)

private const val NO_ROOM_TO_KEEP = "The hub has no room for more kept sources. Remove one in Settings."

/** On the Now Playing that asked, where "this station" is clear. */
fun keepFailureMessage(failure: KeepFailure): String = when (failure) {
    KeepFailure.NoRoom -> NO_ROOM_TO_KEEP
    is KeepFailure.CouldNotKeep -> "Couldn't keep this station"
}

/** Once that screen is gone, so the station is named. */
fun keepFailureElsewhereMessage(failure: KeepFailure): String = when (failure) {
    KeepFailure.NoRoom -> NO_ROOM_TO_KEEP
    is KeepFailure.CouldNotKeep -> "Couldn't keep ${failure.name}"
}

/** The app's own words for why a source cannot play (MOB-012). */
fun cannotPlayText(why: CannotPlay): String = when (why) {
    CannotPlay.RadioNotRunning -> "Radio isn't running on the hub"
    CannotPlay.Other -> "The hub can't play this right now"
}
