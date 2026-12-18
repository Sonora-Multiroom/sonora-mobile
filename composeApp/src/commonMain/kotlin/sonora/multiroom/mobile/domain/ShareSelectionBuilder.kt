package sonora.multiroom.mobile.domain

// The rows of "Play from other apps" (MOB-011).

data class ShareSelectionRow(
    val key: ShareTargetKey,
    val name: String,
    /** A group's rooms in its order; empty for a room. */
    val memberNames: List<String>,
    /** The switch is on: not excluded on this phone. */
    val selected: Boolean,
    /** Turned off on the hub, so not offered whatever the switch says. */
    val turnedOff: Boolean,
)

data class ShareSelectionContent(
    val rooms: List<ShareSelectionRow>,
    val groups: List<ShareSelectionRow>,
    /** Rows whose switch is on, turned off or not. */
    val selectedCount: Int,
    val total: Int,
)

object ShareSelectionBuilder {
    fun build(snapshot: HubSnapshot, excluded: Set<String>): ShareSelectionContent {
        val names = snapshot.rooms.associate { it.id to it.name }
        fun row(target: Target, name: String, members: List<String>, enabled: Boolean): ShareSelectionRow {
            val key = ShareTargetKey(target)
            return ShareSelectionRow(key, name, members, selected = key.storeKey() !in excluded, turnedOff = !enabled)
        }
        val order = compareBy<ShareSelectionRow>({ it.name.lowercase() }, { it.key.storeKey() })
        val rooms = snapshot.rooms.map { row(Target.Room(it.id), it.name, emptyList(), it.enabled) }.sortedWith(order)
        val groups = snapshot.groups
            .map { row(Target.Group(it.id), it.name, it.memberIds.mapNotNull(names::get), it.enabled) }
            .sortedWith(order)
        val all = rooms + groups
        return ShareSelectionContent(rooms, groups, selectedCount = all.count { it.selected }, total = all.size)
    }
}
