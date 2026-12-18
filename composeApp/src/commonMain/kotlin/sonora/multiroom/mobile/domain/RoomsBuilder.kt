package sonora.multiroom.mobile.domain

sealed interface RoomsContent {
    data object NoRooms : RoomsContent

    data class Rooms(
        val inUse: Int,
        val total: Int,
        val masterMuted: Boolean,
        val cards: List<NowPlayingCard>,
        val idle: List<IdleRow>,
        /** The app's own pending start while the hub does not show it yet (MOB-011). */
        val starting: StartingCard? = null,
    ) : RoomsContent
}

enum class CardStatus { Playing, Paused, LiveStream, Starting, Stopping, Failed, Unknown }

/** The single action a card offers. */
enum class CardAction { Stop, Pause, Resume }

enum class IdleState { NothingPlaying, TurnedOff, NotConnected }

data class NowPlayingCard(
    /** The route id. */
    val key: String,
    val title: String,
    val isGroup: Boolean,
    val memberNames: List<String>,
    val sourceName: String,
    val kind: SourceKind,
    val status: CardStatus,
    /** The loudest member for a group; null when the target type is unknown (no pill then). */
    val volume: Int?,
    /** Whether the pill has something it can set; false shows the value but ignores drags. */
    val volumeAdjustable: Boolean,
    /** Group only: the volumes of the rooms it plays on, the base for scaling a drag. */
    val memberVolumes: Map<String, Int>,
    val muted: Boolean,
    val notConnected: Boolean,
    val action: CardAction,
    val actionEnabled: Boolean,
    /** A single listed room's id, the target of its volume; null for groups and unknown targets. */
    val roomId: String? = null,
)

data class IdleRow(val roomId: String, val name: String, val state: IdleState)

/** What is starting and where. It has no control: the hub has no playback to act on yet. */
data class StartingCard(
    /** The target's name. */
    val title: String,
    val isGroup: Boolean,
    /** The source's or station's name, or "Link", which the hub has not named yet. */
    val what: String,
    val kind: SourceKind,
)

/** Joins outputs + groups + routes + inputs into what the Rooms screen draws (data-model.md). */
object RoomsBuilder {
    /** [pending] is the app's own start, only when it was sent to the hub [snapshot] came from. */
    fun build(snapshot: HubSnapshot, pending: PendingStart?): RoomsContent {
        if (snapshot.rooms.isEmpty()) return RoomsContent.NoRooms

        val rooms = snapshot.rooms.associateBy { it.id }
        val groups = snapshot.groups.associateBy { it.id }
        val sources = snapshot.sources.associateBy { it.id }
        val master = snapshot.masterMuted

        val live = liveRoutes(snapshot)

        val occupied = mutableSetOf<String>()
        val cards = live.map { route ->
            val source = sources[route.inputId]
            val (status, action, actionEnabled) = statusAndAction(route, source?.uri)
            val target = describeRoute(route, rooms, groups, master)
            occupied += target.occupies
            NowPlayingCard(
                key = route.id,
                title = target.title,
                isGroup = target.isGroup,
                memberNames = target.memberNames,
                sourceName = source?.name ?: route.inputId,
                kind = source?.kind ?: inferSourceKind(SourceOrigin.Configured, null),
                status = status,
                volume = target.volume,
                volumeAdjustable = target.adjustable,
                memberVolumes = target.memberVolumes,
                muted = target.muted,
                notConnected = target.notConnected,
                action = action,
                actionEnabled = actionEnabled,
                roomId = target.roomId,
            )
        }.sortedWith(compareBy({ it.title.lowercase() }, { it.key }))

        val waiting = pending?.takeIf { startedRoute(snapshot, it) == null }
        val addressed = waiting?.let { describeTarget(it.target, rooms, groups, master) }

        // Its rooms are not idle any more, but not in use until the hub says so.
        val idle = snapshot.rooms
            .filter { it.id !in occupied && it.id !in addressed?.occupies.orEmpty() }
            .map { room ->
                val state = when {
                    !room.enabled -> IdleState.TurnedOff
                    !room.available -> IdleState.NotConnected
                    else -> IdleState.NothingPlaying
                }
                IdleRow(room.id, room.name, state)
            }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.roomId }))

        return RoomsContent.Rooms(
            inUse = occupied.size,
            total = snapshot.rooms.size,
            masterMuted = master,
            cards = cards,
            idle = idle,
            starting = waiting?.let { startingCard(it, addressed!!, sources, rooms, groups) },
        )
    }

    private fun startingCard(
        pending: PendingStart,
        addressed: TargetDescription,
        sources: Map<String, Source>,
        rooms: Map<String, Room>,
        groups: Map<String, Group>,
    ): StartingCard {
        val gone = when (val t = pending.target) {
            is Target.Room -> t.id !in rooms
            is Target.Group -> t.id !in groups
            is Target.Unknown -> true
        }
        val (what, kind) = when (val start = pending.what) {
            is StartWhat.Link -> "Link" to SourceKind.Link
            is StartWhat.Station -> stationDisplayName(start.station) to SourceKind.Radio
            is StartWhat.Source -> {
                val source = sources[start.id]
                (pending.names.source ?: source?.name ?: start.id) to
                    (source?.kind ?: inferSourceKind(SourceOrigin.Configured, null))
            }
        }
        return StartingCard(if (gone) pending.names.target else addressed.title, addressed.isGroup, what, kind)
    }

    private fun statusAndAction(route: Route, uri: String?): Triple<CardStatus, CardAction, Boolean> {
        val status = cardStatus(route, uri)
        return when {
            status == CardStatus.Failed || !route.pauseable -> Triple(status, CardAction.Stop, true)
            status == CardStatus.Paused -> Triple(status, CardAction.Resume, true)
            status == CardStatus.Playing || status == CardStatus.LiveStream -> Triple(status, CardAction.Pause, true)
            // Starting, Stopping, Unknown: the button shows but cannot be used yet (FR-016).
            else -> Triple(status, CardAction.Pause, false)
        }
    }
}
