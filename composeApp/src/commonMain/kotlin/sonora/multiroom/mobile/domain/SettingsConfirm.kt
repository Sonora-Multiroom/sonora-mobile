package sonora.multiroom.mobile.domain

enum class ItemKind { Room, Group, Source }

data class ItemKey(val kind: ItemKind, val id: String)

/** What a change would stop; the dialog text is made from it (`ui/settings/SettingsText.kt`). */
sealed interface Confirmation {
    data class TurnOffRoom(val room: String, val sources: List<String>) : Confirmation

    /**
     * [members] are the rooms the group's own playbacks are on: its members in the group's order,
     * then any other room the hub lists; its known members when no playback reports a room.
     */
    data class TurnOffGroup(val group: String, val sources: List<String>, val members: List<String>) : Confirmation

    /** [where] names the rooms or groups whose playback of the source would stop. */
    data class TurnOffSource(val source: String, val where: List<String>) : Confirmation

    /**
     * [where] names the rooms or groups whose playback of the source would stop. A [kept] source is
     * removed for everyone, so its question is asked even when [where] is empty.
     */
    data class Remove(val source: String, val where: List<String>, val kept: Boolean = false) : Confirmation
}

/**
 * Null means "send at once". A room that is on and covered by any live route, its own or a group's,
 * a group that is on and has its own live route, or a source that is on and plays anywhere, asks
 * first, because the hub stops that playback; turning on and anything the hub no longer lists never
 * do. The room and group rules are those of [SettingsBuilder].
 */
fun turnOffConfirmation(key: ItemKey, snapshot: HubSnapshot): Confirmation? {
    val names = sourceNames(snapshot)
    return when (key.kind) {
        ItemKind.Room -> {
            val room = snapshot.rooms.firstOrNull { it.id == key.id }?.takeIf { it.enabled } ?: return null
            val sources = playingNames(routesByRoom(snapshot)[room.id].orEmpty(), names)
            if (sources.isEmpty()) null else Confirmation.TurnOffRoom(room.name, sources)
        }

        ItemKind.Group -> {
            val group = snapshot.groups.firstOrNull { it.id == key.id }?.takeIf { it.enabled } ?: return null
            val own = liveRoutes(snapshot).filter { it.target == Target.Group(group.id) }
            val sources = playingNames(own, names)
            if (sources.isEmpty()) return null
            val byId = snapshot.rooms.associateBy { it.id }
            val groups = snapshot.groups.associateBy { it.id }
            val on = own.flatMap { occupiedRooms(it, byId, groups) }.distinctBy { it.id }
            val (members, others) = on.partition { it.id in group.memberIds }
            val rooms = members.sortedBy { group.memberIds.indexOf(it.id) } + others
            val names = rooms.ifEmpty { group.memberIds.mapNotNull { byId[it] } }.map { it.name }
            Confirmation.TurnOffGroup(group.name, sources, names)
        }

        ItemKind.Source -> {
            val source = snapshot.sources.firstOrNull { it.id == key.id }?.takeIf { it.enabled } ?: return null
            val where = sourcePlaces(source.id, snapshot)
            if (where.isEmpty()) null else Confirmation.TurnOffSource(source.name, where)
        }
    }
}

/**
 * Removing a source stops what plays from it (the hub does that), so it asks when a live route uses
 * it, naming where (research R4). A kept source asks even when idle. Null: remove at once.
 */
fun removeConfirmation(sourceId: String, snapshot: HubSnapshot): Confirmation.Remove? {
    val source = snapshot.sources.firstOrNull { it.id == sourceId } ?: return null
    val where = sourcePlaces(sourceId, snapshot)
    val kept = source.origin == SourceOrigin.Kept
    return if (where.isEmpty() && !kept) null else Confirmation.Remove(source.name, where, kept)
}

/**
 * Where a live route (any state but stopped) plays [sourceId]: each room or group it was addressed
 * to, named once, in the hub's order. A group is named by its own name, not its members.
 */
internal fun sourcePlaces(sourceId: String, snapshot: HubSnapshot): List<String> {
    val rooms = snapshot.rooms.associateBy { it.id }
    val groups = snapshot.groups.associateBy { it.id }
    return liveRoutes(snapshot)
        .filter { it.inputId == sourceId }
        .map { describeTarget(it.target, rooms, groups, masterMuted = false).title }
        .distinct()
}
