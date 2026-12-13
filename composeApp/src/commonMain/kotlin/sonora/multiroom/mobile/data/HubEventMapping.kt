package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.HubChange
import sonora.multiroom.mobile.hub.generated.models.GroupResponse
import sonora.multiroom.mobile.hub.generated.models.InputRemovedPayload
import sonora.multiroom.mobile.hub.generated.models.InputResponse
import sonora.multiroom.mobile.hub.generated.models.MasterMuteResponse
import sonora.multiroom.mobile.hub.generated.models.OutputResponse
import sonora.multiroom.mobile.hub.generated.models.RouteRemovedPayload
import sonora.multiroom.mobile.hub.generated.models.RouteResponse

/**
 * What one stream message changes, or null when the app shows nothing of it (`hub.info`, the
 * ducking state, events a newer hub adds). The data has the shape of the matching GET, so it is
 * mapped exactly as a full read maps it.
 */
internal fun toHubChange(event: String, data: String): HubChange? = when (event) {
    "output.updated" -> read<OutputResponse>(data) { it.toRoom()?.let(HubChange::RoomUpdated) }
    "group.updated" -> read<GroupResponse>(data) { it.toGroup()?.let(HubChange::GroupUpdated) }
    "input.created", "input.updated" -> read<InputResponse>(data) { it.toSource()?.let(HubChange::SourceUpdated) }
    "input.removed" -> read<InputRemovedPayload>(data) { payload ->
        payload.inputId?.takeIf { it.isNotBlank() }?.let(HubChange::SourceRemoved)
    }
    "route.created", "route.updated" -> read<RouteResponse>(data) { it.toRoute()?.let(HubChange::RouteUpdated) }
    "route.removed" -> read<RouteRemovedPayload>(data) { payload ->
        payload.routeId?.takeIf { it.isNotBlank() }?.let(HubChange::RouteRemoved)
    }
    "master-mute.updated" -> read<MasterMuteResponse>(data) { it.muted?.let(HubChange::MasterMute) }
    else -> null
}

/** [HubChange.Unreadable] for data that does not decode or lacks what [change] needs. */
private inline fun <reified T> read(data: String, change: (T) -> HubChange?): HubChange =
    try {
        change(HubJson.decodeFromString<T>(data)) ?: HubChange.Unreadable
    } catch (e: IllegalArgumentException) {
        // SerializationException is one of these.
        HubChange.Unreadable
    }
