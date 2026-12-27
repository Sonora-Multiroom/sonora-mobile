package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.Country
import sonora.multiroom.mobile.domain.ExtensionInventory
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubChange
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.Language
import sonora.multiroom.mobile.domain.Route
import sonora.multiroom.mobile.domain.StationPage
import sonora.multiroom.mobile.domain.StationQuery
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.domain.TagPage
import kotlinx.coroutines.flow.Flow

/**
 * The only boundary between the app and the hub (Constitution I). There is deliberately no group
 * volume method: `PUT /api/v2/groups/{id}/volume` must never be called.
 */
interface HubRepository {
    /** The five GETs, run concurrently; [HubResult.Ok] only if all succeed. */
    suspend fun snapshot(): HubResult<HubSnapshot>

    /**
     * The hub's event stream (MOB-010, HUB-046). A cold flow: one collection is one stream, and
     * cancelling it closes the connection. It never throws except for cancellation and always ends
     * with exactly one [StreamSignal.Ended]. Nothing is replayed, so the whole state is read after
     * [StreamSignal.Opened]. [clientId] makes a new stream replace this client's old one.
     */
    fun events(clientId: String): Flow<StreamSignal>

    /** [volume] is clamped to 0..100. */
    suspend fun setRoomVolume(roomId: String, volume: Int): HubResult<Unit>

    suspend fun stopRoute(routeId: String): HubResult<Unit>

    suspend fun setRoutePaused(routeId: String, paused: Boolean): HubResult<Unit>

    suspend fun setMasterMute(muted: Boolean): HubResult<Unit>

    suspend fun setRoomMute(roomId: String, muted: Boolean): HubResult<Unit>

    /** Mutes or unmutes every member of the group (idempotent on the hub). */
    suspend fun setGroupMute(groupId: String, muted: Boolean): HubResult<Unit>

    /** Turns a room (output) on or off. The body of the answer is ignored; the next refresh confirms. */
    suspend fun setRoomEnabled(roomId: String, enabled: Boolean): HubResult<Unit>

    suspend fun setGroupEnabled(groupId: String, enabled: Boolean): HubResult<Unit>

    suspend fun setSourceEnabled(sourceId: String, enabled: Boolean): HubResult<Unit>

    /** Removes a run-time or kept source. 404 stays Rejected(404) here; the caller treats it as removed. */
    suspend fun removeSource(sourceId: String): HubResult<Unit>

    /**
     * Keeps a run-time source across hub restarts (HUB-041). Its playback is not touched. Already
     * kept is Ok. The body of the answer is ignored; the hub's state confirms.
     */
    suspend fun keepSource(sourceId: String): HubResult<Unit>

    /** The hub's extension inventory (captured at hub start-up; connection states change later). */
    suspend fun extensions(): HubResult<ExtensionInventory>

    /**
     * The connection test: how many rooms the hub at this repository's address lists, on or off.
     * A reply that is not a list of outputs is Unexpected.
     */
    suspend fun countRooms(): HubResult<Int>

    /**
     * Moves a playback. [target] is [Target.Room] or [Target.Group] (`Target.Unknown` throws
     * [IllegalArgumentException] and is never sent). Since API 0.1.22 the answer is the same
     * route with the same id; before that it was a new route and the old id was gone. Callers
     * follow the returned id either way.
     */
    suspend fun transferRoute(routeId: String, target: Target): HubResult<Route>

    /**
     * Starts a configured source on a room or group. No join mode is sent, so the hub applies the
     * source's default, else replace. Returns the hub's route, which may be an existing one when
     * the source already plays on exactly that target. [target] is [Target.Room] or [Target.Group]
     * (`Target.Unknown` throws [IllegalArgumentException] and is never sent).
     */
    suspend fun startSource(inputId: String, target: Target): HubResult<Route>

    /**
     * Plays a link (an http/https address, already normalised) on a room or group; the hub adds it
     * as a runtime source. No name, volume or join mode is sent. Allows 30 s (the hub resolves the
     * link first), unlike every other call.
     */
    suspend fun playLink(uri: String, target: Target): HubResult<Route>

    /**
     * One page of stations for [query], starting at [offset] (0, then the previous page's
     * nextOffset). The hub never lists stations the catalogue marks as broken. A radio request
     * waits up to 6 s (the hub bounds it at 5 s).
     */
    suspend fun searchStations(query: StationQuery, offset: Int): HubResult<StationPage>

    /** Every country with stations, largest first. */
    suspend fun radioCountries(): HubResult<List<Country>>

    /** Every language with stations, largest first. */
    suspend fun radioLanguages(): HubResult<List<Language>>

    /** One page of tags, largest first; [name] is part of a tag's name, already cleaned, or null. */
    suspend fun radioTags(name: String?, offset: Int): HubResult<TagPage>
}

/** What [HubRepository.events] emits. */
sealed interface StreamSignal {
    /** The stream is open: every later change follows on it. */
    data object Opened : StreamSignal

    data class Change(val change: HubChange) : StreamSignal

    /** The last signal of the flow. */
    data class Ended(val end: StreamEnd) : StreamSignal
}

sealed interface StreamEnd {
    /** The hub ended an open stream, or the connection broke. */
    data object Closed : StreamEnd

    /** Nothing at all, keep-alives included, for two of the hub's keep-alive intervals. */
    data object Silent : StreamEnd

    /** The stream could not be opened. */
    data object Failed : StreamEnd

    /** The hub answers but gives no stream: it has none, or its messages do not arrive. */
    data object NotOffered : StreamEnd

    /** Not now: every place is taken, or the hub is stopping. */
    data class Refused(val retryAfterMillis: Long) : StreamEnd
}

sealed interface HubResult<out T> {
    data class Ok<T>(val value: T) : HubResult<T>
    data class Err(val error: HubError) : HubResult<Nothing>
}

sealed interface HubError {
    /** Connect failure, timeout or other IO problem. */
    data object Unreachable : HubError

    /**
     * The hub answered with an error status; [problemType] is the RFC 7807 `type` if present.
     * [reason] (e.g. `ROUTE_LIMIT_REACHED`) and [outputId] name an admission refusal (API 0.1.21).
     * They are never shown as text.
     */
    data class Rejected(
        val status: Int,
        val problemType: String?,
        val reason: String? = null,
        val outputId: String? = null,
    ) : HubError

    /** Undecodable body or anything else unexpected. */
    data object Unexpected : HubError
}

/** The refusal reasons the hub sends in [HubError.Rejected.reason]. */
object RefusalReason {
    /** The hub keeps as many sources as it can (API 0.1.35). */
    const val INPUT_STORE_FULL = "INPUT_STORE_FULL"

    /** The room carries as many playbacks as it can (API 0.1.21). */
    const val ROUTE_LIMIT_REACHED = "ROUTE_LIMIT_REACHED"

    /** The source already plays on that room (API 0.1.21). */
    const val INPUT_ALREADY_ON_OUTPUT = "INPUT_ALREADY_ON_OUTPUT"

    /** The room is turned off (API 0.1.22). */
    const val OUTPUT_DISABLED = "OUTPUT_DISABLED"

    /** The group is turned off (API 0.1.22). */
    const val GROUP_DISABLED = "GROUP_DISABLED"

    /** The source is turned off (API 0.1.22). */
    const val INPUT_DISABLED = "INPUT_DISABLED"

    /** Every room of the group is turned off (API 0.1.22). */
    const val ALL_MEMBERS_DISABLED = "ALL_MEMBERS_DISABLED"

    /** A room is rejoining the playback; clears by itself within moments (API 0.1.25). */
    const val ROUTE_CHANGING_OUTPUTS = "ROUTE_CHANGING_OUTPUTS"

    /** The room's output cannot be opened until the hub is reconfigured and restarted (API 0.1.37). */
    const val OUTPUT_UNREACHABLE = "OUTPUT_UNREACHABLE"

    /** A newer command stopped the playback while it was starting (API 0.1.37). */
    const val STOPPED_BY_COMMAND = "STOPPED_BY_COMMAND"

    /** The playback ended while the request was handled (API 0.1.37). */
    const val ROUTE_ENDED = "ROUTE_ENDED"

    /** The playback is still starting (API 0.1.37). */
    const val ROUTE_NOT_LIVE = "ROUTE_NOT_LIVE"

    /** Nothing on the hub can play the source now (API 0.1.37). */
    const val INPUT_UNPLAYABLE = "INPUT_UNPLAYABLE"

    // Why a link could not be played, sent with 422 (API 0.1.36, 0.1.37).
    const val INVALID_INPUT = "INVALID_INPUT"
    const val UNSUPPORTED_RESOURCE = "UNSUPPORTED_RESOURCE"
    const val PRIVATE_RESOURCE = "PRIVATE_RESOURCE"
    const val BLOCKED_RESOURCE = "BLOCKED_RESOURCE"
    const val UPSTREAM_UNAVAILABLE = "UPSTREAM_UNAVAILABLE"
    const val UPSTREAM_AUTH_FAILED = "UPSTREAM_AUTH_FAILED"
    const val UPSTREAM_PROTOCOL_ERROR = "UPSTREAM_PROTOCOL_ERROR"
}

fun interface HubRepositoryFactory {
    fun create(address: HubAddress): HubRepository
}
