package sonora.multiroom.mobile.domain

import kotlin.time.Instant

/** One thing the hub reports as changed (MOB-010), applied to a snapshot by [applyChange]. */
sealed interface HubChange {
    data class RoomUpdated(val room: Room) : HubChange
    data class GroupUpdated(val group: Group) : HubChange

    /** A source was added or changed. */
    data class SourceUpdated(val source: Source) : HubChange
    data class SourceRemoved(val id: String) : HubChange

    /** A playback began or changed. */
    data class RouteUpdated(val route: Route) : HubChange
    data class RouteRemoved(val id: String) : HubChange

    data class MasterMute(val muted: Boolean) : HubChange

    /** A report of a known kind that could not be read: only a full read can tell what changed. */
    data object Unreadable : HubChange
}

/**
 * [snapshot] with [change] in it. An item keeps its place in its list; one the snapshot does not
 * hold is added, and removing one it does not hold changes nothing. Playbacks stay in start order.
 */
fun applyChange(snapshot: HubSnapshot, change: HubChange): HubSnapshot {
    val changed = when (change) {
        is HubChange.RoomUpdated -> snapshot.copy(rooms = snapshot.rooms.replaceOrAdd(change.room) { it.id })
        is HubChange.GroupUpdated -> snapshot.copy(groups = snapshot.groups.replaceOrAdd(change.group) { it.id })
        is HubChange.SourceUpdated -> snapshot.copy(sources = snapshot.sources.replaceOrAdd(change.source) { it.id })
        is HubChange.SourceRemoved -> snapshot.copy(sources = snapshot.sources.filterNot { it.id == change.id })
        is HubChange.RouteUpdated -> snapshot.copy(routes = snapshot.routes.replaceOrAdd(change.route) { it.id })
        is HubChange.RouteRemoved -> snapshot.copy(routes = snapshot.routes.filterNot { it.id == change.id })
        is HubChange.MasterMute -> snapshot.copy(masterMuted = change.muted)
        HubChange.Unreadable -> return snapshot
    }
    return changed.copy(routes = changed.routes.inStartOrder())
}

/**
 * The one order of playbacks: the one that started first comes first, those without a start last,
 * ties by id. Where one playback stands for a room, it is the first. The hub's own order says
 * nothing, so a full read and [applyChange] both use this.
 */
fun List<Route>.inStartOrder(): List<Route> =
    sortedWith(compareBy<Route, Instant?>(nullsLast()) { it.startedAt }.thenBy { it.id })

private fun <T> List<T>.replaceOrAdd(item: T, id: (T) -> String): List<T> {
    val index = indexOfFirst { id(it) == id(item) }
    return if (index < 0) this + item else toMutableList().also { it[index] = item }
}
