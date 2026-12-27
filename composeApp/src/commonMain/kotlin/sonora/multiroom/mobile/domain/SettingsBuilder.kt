package sonora.multiroom.mobile.domain

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

/**
 * What the Settings tabs list, decided here and nowhere else (research R3): room status,
 * group rows and the sources by origin. The strings are made by `ui/settings/SettingsText.kt`.
 */
data class SettingsContent(
    val rooms: List<RoomRow>,
    val groups: List<GroupRow>,
    /** From the hub's configuration, and those of an origin this app does not know. */
    val configuredSources: List<HubSourceRow>,
    val keptSources: List<HubSourceRow>,
    val runtimeSources: List<RuntimeSourceRow>,
)

data class RoomRow(val id: String, val name: String, val enabled: Boolean, val status: RoomStatus)

sealed interface RoomStatus {
    /** Turned off; wins over everything else. */
    data object Off : RoomStatus

    /** Turned on, but the hardware is not connected. */
    data object NotConnected : RoomStatus

    /** At least one live route covers the room, its own or a group's; source names, hub order. */
    data class Playing(val sources: List<String>) : RoomStatus

    data class InGroups(val groups: List<String>) : RoomStatus
    data object Speaker : RoomStatus
}

/** [members] are the known rooms in the group's order; [playing] the sources of its own live routes. */
data class GroupRow(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val members: List<String>,
    val playing: List<String>,
)

/**
 * A source the hub has by itself, configured or kept. Whether it can be removed is said by the list
 * it is in, so a configured row never offers it.
 */
data class HubSourceRow(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val kind: SourceKind,
    val detail: String?,
    /** Where a live playback uses it; empty when idle or off, so non-empty exactly when its switch asks. */
    val playingIn: List<String>,
    val cannotPlay: CannotPlay? = null,
)

/** A source added at run time; [added] is the line under its name. */
data class RuntimeSourceRow(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val added: AddedLine,
    /** Only for the tile: [SourceKind.Radio] for a station, [SourceKind.Link] for anything else added at run time. */
    val kind: SourceKind,
    val cannotPlay: CannotPlay? = null,
)

/** The parts of "Off · Added today 14:30 · removed when it stops". */
data class AddedLine(val off: Boolean, val at: AddedAt?, val autoRemove: Boolean)

/** When a runtime source was added, in the phone's time zone and 24 h time. */
sealed interface AddedAt {
    data class Today(val time: String) : AddedAt
    data class Yesterday(val time: String) : AddedAt
    data class Earlier(val day: Int, val month: Int, val time: String) : AddedAt
}

object SettingsBuilder {
    /** [now] and [zone] are for the added-when lines of runtime sources. */
    fun build(snapshot: HubSnapshot, now: Instant, zone: TimeZone): SettingsContent {
        val byRoom = routesByRoom(snapshot)
        val names = sourceNames(snapshot)
        val roomsById = snapshot.rooms.associateBy { it.id }

        val rooms = snapshot.rooms.sortedWith(ByName { it.name to it.id }).map { room ->
            val playing = playingNames(byRoom[room.id].orEmpty(), names)
            RoomRow(
                id = room.id,
                name = room.name,
                enabled = room.enabled,
                status = when {
                    !room.enabled -> RoomStatus.Off
                    !room.available -> RoomStatus.NotConnected
                    playing.isNotEmpty() -> RoomStatus.Playing(playing)
                    else -> {
                        val groups = snapshot.groups.filter { room.id in it.memberIds }.sortedWith(ByName { it.name to it.id })
                        if (groups.isEmpty()) RoomStatus.Speaker else RoomStatus.InGroups(groups.map { it.name })
                    }
                },
            )
        }

        val live = liveRoutes(snapshot)
        val groups = snapshot.groups.sortedWith(ByName { it.name to it.id }).map { group ->
            GroupRow(
                id = group.id,
                name = group.name,
                enabled = group.enabled,
                members = group.memberIds.mapNotNull { roomsById[it]?.name },
                playing = if (group.enabled) playingNames(live.filter { it.target == Target.Group(group.id) }, names) else emptyList(),
            )
        }

        fun hubRows(vararg origins: SourceOrigin) = snapshot.sources
            .filter { it.origin in origins }
            .sortedWith(ByName { it.name to it.id })
            .map {
                HubSourceRow(
                    it.id, it.name, it.enabled, it.kind, sourceDetail(it.kind, it.uri),
                    playingIn = if (it.enabled) sourcePlaces(it.id, snapshot) else emptyList(),
                    cannotPlay = cannotPlay(it),
                )
            }

        val runtime = snapshot.sources
            .filter { it.origin == SourceOrigin.Runtime }
            .sortedWith(
                compareByDescending<Source> { it.createdAt }.then(ByName { it.name to it.id }),
            )
            .map { RuntimeSourceRow(it.id, it.name, it.enabled, addedLine(it, now, zone), if (it.kind == SourceKind.Radio) SourceKind.Radio else SourceKind.Link, cannotPlay(it)) }

        return SettingsContent(
            rooms, groups,
            configuredSources = hubRows(SourceOrigin.Configured, SourceOrigin.Unknown),
            keptSources = hubRows(SourceOrigin.Kept),
            runtimeSources = runtime,
        )
    }
}

/** The added-when parts of a runtime source, in the phone's time zone (research R10). */
private fun addedLine(source: Source, now: Instant, zone: TimeZone): AddedLine {
    val created = source.createdAt ?: return AddedLine(!source.enabled, null, source.autoRemove)
    val at = created.toLocalDateTime(zone)
    val today = now.toLocalDateTime(zone).date
    val time = at.hour.toString().padStart(2, '0') + ":" + at.minute.toString().padStart(2, '0')
    val added = when (at.date) {
        today -> AddedAt.Today(time)
        today.minus(1, DateTimeUnit.DAY) -> AddedAt.Yesterday(time)
        else -> AddedAt.Earlier(at.day, at.month.ordinal + 1, time)
    }
    return AddedLine(!source.enabled, added, source.autoRemove)
}

/** A→Z, case-insensitive, the id as the tie-break (spec Edge Cases). */
internal class ByName<T>(private val key: (T) -> Pair<String, String>) : Comparator<T> {
    override fun compare(a: T, b: T): Int {
        val (nameA, idA) = key(a)
        val (nameB, idB) = key(b)
        val byName = nameA.lowercase().compareTo(nameB.lowercase())
        return if (byName != 0) byName else idA.compareTo(idB)
    }
}

internal fun sourceNames(snapshot: HubSnapshot): Map<String, String> = snapshot.sources.associate { it.id to it.name }

/** Source names of [routes] in order, without duplicates; an input the hub no longer lists shows its id. */
internal fun playingNames(routes: List<Route>, names: Map<String, String>): List<String> =
    routes.mapNotNull { r -> r.inputId.takeIf { it.isNotBlank() }?.let { names[it] ?: it } }.distinct()

// ---- Extensions (FR-019, FR-020) --------------------------------------------------------------------

sealed interface ExtensionsContent {
    /** The hub has extension loading turned off. */
    data object LoadingOff : ExtensionsContent
    data object Empty : ExtensionsContent
    data class Rows(val rows: List<ExtensionRow>) : ExtensionsContent
}

/** The badge is the status; the line says why, or how the connection is. */
data class ExtensionRow(val id: String, val name: String, val badge: ExtensionBadge, val line: ExtensionLine)

enum class ExtensionBadge { Active, Disabled, Rejected, Inactive, Unknown }

enum class ExtensionLine {
    CouldNotLoad, TurnedOffInConfig, NotInUse, Connected, Disconnected, NoConnectionNeeded, ConnectionUnknown,
}

/** Rejected, Disabled and Inactive override the connection line; otherwise it is the connection. */
fun extensionRows(inventory: ExtensionInventory): ExtensionsContent = when {
    !inventory.loadingEnabled -> ExtensionsContent.LoadingOff
    inventory.extensions.isEmpty() -> ExtensionsContent.Empty
    else -> ExtensionsContent.Rows(
        inventory.extensions.sortedWith(ByName { it.name to it.id }).map { e ->
            ExtensionRow(
                id = e.id,
                name = e.name,
                badge = when (e.status) {
                    ExtensionStatus.Active -> ExtensionBadge.Active
                    ExtensionStatus.Disabled -> ExtensionBadge.Disabled
                    ExtensionStatus.Rejected -> ExtensionBadge.Rejected
                    ExtensionStatus.Inactive -> ExtensionBadge.Inactive
                    ExtensionStatus.Unknown -> ExtensionBadge.Unknown
                },
                line = when {
                    e.status == ExtensionStatus.Rejected -> ExtensionLine.CouldNotLoad
                    e.status == ExtensionStatus.Disabled -> ExtensionLine.TurnedOffInConfig
                    e.status == ExtensionStatus.Inactive -> ExtensionLine.NotInUse
                    else -> when (e.connection) {
                        ExtensionConnection.Connected -> ExtensionLine.Connected
                        ExtensionConnection.Disconnected -> ExtensionLine.Disconnected
                        ExtensionConnection.NotApplicable -> ExtensionLine.NoConnectionNeeded
                        ExtensionConnection.Unknown -> ExtensionLine.ConnectionUnknown
                    }
                },
            )
        },
    )
}
