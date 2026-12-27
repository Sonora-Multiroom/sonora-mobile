package sonora.multiroom.mobile.domain

// The rooms and groups offered as direct-share targets, and how a share maps back to one (MOB-011).

/** The app's own name for a room or a group, independent of the hub. */
data class ShareTargetKey(val target: Target)

private const val ROOM = "room"
private const val GROUP = "group"

fun ShareTargetKey.storeKey(): String = when (target) {
    is Target.Room -> "$ROOM:${target.id}"
    is Target.Group -> "$GROUP:${target.id}"
    // Never offered, so never stored; a value that cannot parse back.
    is Target.Unknown -> "unknown:${target.id}"
}

/** The shortcut id: the hub, the kind and the room's or group's id. */
fun shareTargetId(hubKey: String, key: ShareTargetKey): String = "$hubKey:${key.storeKey()}"

/** Null for anything that is not one of this hub's ids. The id part may contain ':'. */
fun parseShareTargetId(id: String?, hubKey: String): ShareTargetKey? {
    val parts = id?.split(':', limit = 3) ?: return null
    if (parts.size < 3 || parts[0] != hubKey || parts[2].isEmpty()) return null
    return when (parts[1]) {
        ROOM -> ShareTargetKey(Target.Room(parts[2]))
        GROUP -> ShareTargetKey(Target.Group(parts[2]))
        else -> null
    }
}

private const val FNV_OFFSET = 0xcbf29ce484222325UL
private const val FNV_PRIME = 0x100000001b3UL

/**
 * A short key for a hub address, carried by published ids so that one left over from another hub
 * names nothing here. FNV-1a 64 written out: `hashCode` is not the same on every platform.
 */
fun hubKeyOf(address: HubAddress): String =
    address.baseUrl.encodeToByteArray()
        .fold(FNV_OFFSET) { hash, byte -> (hash xor byte.toUByte().toULong()) * FNV_PRIME }
        .toString(16)
        .padStart(16, '0')

data class ShareTarget(val key: ShareTargetKey, val name: String)

/**
 * Every turned-on room and group that is not [excluded]; a room that is not connected stays, since
 * it may reconnect. The [recent] ones come first, in that order, then the rest by name.
 */
fun offeredShareTargets(snapshot: HubSnapshot, excluded: Set<String>, recent: List<String>): List<ShareTarget> {
    val all = snapshot.rooms.filter { it.enabled }.map { ShareTarget(ShareTargetKey(Target.Room(it.id)), it.name) } +
        snapshot.groups.filter { it.enabled }.map { ShareTarget(ShareTargetKey(Target.Group(it.id)), it.name) }
    val rank = recent.withIndex().associate { (index, key) -> key to index }
    return all
        .filter { it.key.storeKey() !in excluded }
        .sortedWith(
            compareBy<ShareTarget> { rank[it.key.storeKey()] ?: Int.MAX_VALUE }
                .thenBy { it.name.lowercase() }
                .thenBy { it.key.storeKey() },
        )
}
