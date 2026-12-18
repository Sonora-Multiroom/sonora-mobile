package sonora.multiroom.mobile.domain

// What a tap on a room or group in the share sheet does (MOB-011).

sealed interface DirectShareDecision {
    /** Nothing plays there and the link is an address: start it without another tap. */
    data class StartNow(val target: Target, val uri: String, val names: StartNames) : DirectShareDecision

    /** Start Playback filled in with [link], and with [target] when it can be selected there. */
    data class OpenStartPlayback(val link: String, val target: Target?) : DirectShareDecision
}

/**
 * Only a target that is free starts at once: anything playing on any of its rooms, an announcement
 * included, is left for the person to confirm on Start Playback. So is anything that cannot be
 * known: a state that could not be read ([snapshot] null) or text no address was found in.
 */
fun decideDirectShare(snapshot: HubSnapshot?, key: ShareTargetKey?, link: SharedLink): DirectShareDecision {
    fun open(target: Target?) = DirectShareDecision.OpenStartPlayback(link.text, target)

    if (snapshot == null) return open(key?.target)
    val target = key?.target ?: return open(null)
    val playable = playableTarget(snapshot, target) ?: return open(null)
    val checked = checkLink(link.text)
    if (!link.explicit || checked !is LinkCheck.Valid) return open(target)
    val byRoom = routesByRoom(snapshot)
    if (playable.rooms.any { !byRoom[it].isNullOrEmpty() }) return open(target)
    return DirectShareDecision.StartNow(target, checked.uri, StartNames(source = null, target = playable.name))
}

/** A target a start could be sent to: its name, and the rooms it covers. */
private class PlayableTarget(val name: String, val rooms: List<String>)

/** Null for a target that is gone, turned off, not connected, or a group with no playable room. */
private fun playableTarget(snapshot: HubSnapshot, target: Target): PlayableTarget? {
    val rooms = snapshot.rooms.associateBy { it.id }
    fun Room.canPlay() = enabled && available
    return when (target) {
        is Target.Room -> rooms[target.id]?.takeIf { it.canPlay() }?.let { PlayableTarget(it.name, listOf(it.id)) }

        is Target.Group -> snapshot.groups.firstOrNull { it.id == target.id && it.enabled }?.let { group ->
            val members = group.memberIds.mapNotNull { rooms[it] }
            if (members.none { it.canPlay() }) null else PlayableTarget(group.name, members.map { it.id })
        }

        is Target.Unknown -> null
    }
}
