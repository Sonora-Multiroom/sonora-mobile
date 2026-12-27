package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.Country
import sonora.multiroom.mobile.domain.Extension
import sonora.multiroom.mobile.domain.ExtensionConnection
import sonora.multiroom.mobile.domain.ExtensionInventory
import sonora.multiroom.mobile.domain.ExtensionStatus
import sonora.multiroom.mobile.domain.Group
import sonora.multiroom.mobile.domain.JoinMode
import sonora.multiroom.mobile.domain.Language
import sonora.multiroom.mobile.domain.Room
import sonora.multiroom.mobile.domain.Route
import sonora.multiroom.mobile.domain.RouteStatus
import sonora.multiroom.mobile.domain.Source
import sonora.multiroom.mobile.domain.SourceOrigin
import sonora.multiroom.mobile.domain.Station
import sonora.multiroom.mobile.domain.StationPage
import sonora.multiroom.mobile.domain.Tag
import sonora.multiroom.mobile.domain.TagPage
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.domain.inferSourceKind
import sonora.multiroom.mobile.hub.generated.models.GroupResponse
import sonora.multiroom.mobile.hub.generated.models.ExtensionInventory as ExtensionInventoryResponse
import sonora.multiroom.mobile.hub.generated.models.Extension as ExtensionResponse
import sonora.multiroom.mobile.hub.generated.models.InputResponse
import sonora.multiroom.mobile.hub.generated.models.OutputResponse
import sonora.multiroom.mobile.hub.generated.models.RadioCountry
import sonora.multiroom.mobile.hub.generated.models.RadioLanguage
import sonora.multiroom.mobile.hub.generated.models.RadioStation
import sonora.multiroom.mobile.hub.generated.models.RadioStationPage
import sonora.multiroom.mobile.hub.generated.models.RadioTag
import sonora.multiroom.mobile.hub.generated.models.RadioTagPage
import sonora.multiroom.mobile.hub.generated.models.RouteResponse
import kotlin.time.Instant

// Generated wire types -> domain types, applying the rules of specs/001-*/data-model.md.
// Every field of the wire types is optional, so each rule says what a missing value becomes.

private fun String?.idOrNull(): String? = this?.takeIf { it.isNotBlank() }

internal fun OutputResponse.toRoom(): Room? {
    val id = outputId.idOrNull() ?: return null
    return Room(
        id = id,
        name = displayName.idOrNull() ?: id,
        volume = (volume ?: 0).coerceIn(0, 100),
        muted = muted ?: false,
        enabled = enabled ?: true,
        available = available ?: true,
    )
}

internal fun GroupResponse.toGroup(): Group? {
    val id = groupId.idOrNull() ?: return null
    return Group(
        id = id,
        name = displayName.idOrNull() ?: id,
        memberIds = outputIds.orEmpty().filter { it.isNotBlank() }.distinct(),
        muted = muted ?: false,
        enabled = enabled ?: true,
    )
}

internal fun InputResponse.toSource(): Source? {
    val id = inputId.idOrNull() ?: return null
    val origin = sourceOrigin()
    return Source(
        id = id,
        name = displayName.idOrNull() ?: id,
        uri = uri,
        origin = origin,
        pauseable = pauseable ?: false,
        enabled = enabled ?: true,
        kind = inferSourceKind(origin, uri),
        // HubJson coerces an unrecognised value to null, so "unknown" and "none" look the same here.
        defaultJoinMode = when (defaultJoinMode) {
            InputResponse.DefaultJoinMode.REPLACE -> JoinMode.Replace
            InputResponse.DefaultJoinMode.MIX -> JoinMode.Mix
            InputResponse.DefaultJoinMode.DUCK_OTHERS -> JoinMode.Announcement
            null -> null
        },
        autoRemove = autoRemove ?: false,
        // A date the app cannot read is "undated", never a failed refresh (research R10).
        createdAt = createdAt?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it) }.getOrNull() },
        canBeKept = this.origin == InputResponse.Origin.RUNTIME,
        playable = playable ?: true,
    )
}

/**
 * `origin` came with `playable` (API 0.1.35). An origin this app does not know is coerced to null,
 * so `playable` is what tells it from an older hub, which only says `source`.
 */
private fun InputResponse.sourceOrigin(): SourceOrigin = when (origin) {
    InputResponse.Origin.CONFIGURATION -> SourceOrigin.Configured
    InputResponse.Origin.STORED -> SourceOrigin.Kept
    InputResponse.Origin.RUNTIME -> SourceOrigin.Runtime
    null -> when {
        playable != null -> SourceOrigin.Unknown
        source == InputResponse.Source.STATIC -> SourceOrigin.Configured
        source == InputResponse.Source.EPHEMERAL -> SourceOrigin.Runtime
        else -> SourceOrigin.Unknown
    }
}

internal fun RouteResponse.toRoute(): Route? {
    val id = routeId.idOrNull() ?: return null
    val target = targetId.orEmpty()
    return Route(
        id = id,
        inputId = inputId.orEmpty(),
        target = when (targetType) {
            RouteResponse.TargetType.SINGLE_OUTPUT -> Target.Room(target)
            RouteResponse.TargetType.OUTPUT_GROUP -> Target.Group(target)
            null -> Target.Unknown(target)
        },
        status = when (status) {
            RouteResponse.Status.STARTING -> RouteStatus.Starting
            RouteResponse.Status.ACTIVE -> RouteStatus.Active
            RouteResponse.Status.STOPPING -> RouteStatus.Stopping
            RouteResponse.Status.STOPPED -> RouteStatus.Stopped
            RouteResponse.Status.FAILED -> RouteStatus.Failed
            null -> RouteStatus.Unknown
        },
        paused = paused ?: false,
        pauseable = pauseable ?: false,
        transferable = transferable ?: false,
        joinMode = when (joinMode) {
            RouteResponse.JoinMode.REPLACE -> JoinMode.Replace
            RouteResponse.JoinMode.MIX -> JoinMode.Mix
            RouteResponse.JoinMode.DUCK_OTHERS -> JoinMode.Announcement
            null -> JoinMode.Unknown
        },
        outputs = outputs?.filter { it.isNotBlank() }?.distinct(),
        // A date the app cannot read is "not known", never a failed refresh.
        startedAt = startedAt?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it) }.getOrNull() },
    )
}

/**
 * Missing or unrecognised values (coerced to null by `HubJson`) become `Unknown`; a blank name is
 * the id, and an entry with neither is dropped. `rejectionReason`, version and directory are
 * never mapped: the app shows none of them (FR-019).
 */
internal fun ExtensionResponse.toExtension(): Extension? {
    val key = id.idOrNull()
    val label = name.idOrNull() ?: key ?: return null
    return Extension(
        id = key ?: label,
        name = label,
        status = when (status) {
            ExtensionResponse.Status.ACTIVE -> ExtensionStatus.Active
            ExtensionResponse.Status.DISABLED -> ExtensionStatus.Disabled
            ExtensionResponse.Status.REJECTED -> ExtensionStatus.Rejected
            ExtensionResponse.Status.INERT -> ExtensionStatus.Inactive
            null -> ExtensionStatus.Unknown
        },
        connection = when (connectionState) {
            ExtensionResponse.ConnectionState.CONNECTED -> ExtensionConnection.Connected
            ExtensionResponse.ConnectionState.DISCONNECTED -> ExtensionConnection.Disconnected
            ExtensionResponse.ConnectionState.NOT_APPLICABLE -> ExtensionConnection.NotApplicable
            null -> ExtensionConnection.Unknown
        },
    )
}

internal fun ExtensionInventoryResponse.toInventory(): ExtensionInventory = ExtensionInventory(
    loadingEnabled = loadingEnabled ?: true,
    extensions = extensions.orEmpty().mapNotNull { it.toExtension() },
)

// ---- Radio (MOB-009) ----------------------------------------------------------------------

private fun String?.trimmedOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

/** A station without a `uuid` or `uri` cannot be chosen or played, so it is dropped. */
internal fun RadioStation.toStation(): Station? {
    if (uuid.isBlank() || uri.isBlank()) return null
    return Station(
        uuid = uuid,
        uri = uri,
        name = name.trimmedOrNull(),
        countryCode = countryCode.trimmedOrNull(),
        codec = codec.trimmedOrNull()?.takeUnless { it.equals("UNKNOWN", ignoreCase = true) },
        bitrate = bitrate?.takeIf { it > 0 },
    )
}

internal fun RadioStationPage.toStationPage() =
    StationPage(stations.mapNotNull { it.toStation() }, nextOffset)

internal fun RadioCountry.toCountry(): Country? =
    if (code.isBlank() || name.isBlank()) null else Country(code.trim(), name.trim(), stationCount)

internal fun RadioLanguage.toLanguage(): Language? =
    if (name.isBlank()) null else Language(name.trim(), stationCount)

internal fun RadioTag.toTag(): Tag? = if (name.isBlank()) null else Tag(name, stationCount)

internal fun RadioTagPage.toTagPage() = TagPage(tags.mapNotNull { it.toTag() }, nextOffset)
