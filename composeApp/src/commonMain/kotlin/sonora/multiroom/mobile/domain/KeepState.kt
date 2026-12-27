package sonora.multiroom.mobile.domain

/** Whether the playing source's station can be kept on the hub (HUB-041). */
enum class KeepState { None, Offer, Kept }

/**
 * Decided here and only here. A station is kept when any kept source, on or off, carries it; one
 * that a configured source (or one of unknown origin) carries is in everyone's list already.
 */
fun keepState(snapshot: HubSnapshot, source: Source?): KeepState {
    if (source == null || stationId(source.uri) == null) return KeepState.None
    val origins = snapshot.sources.filter { sameStation(it.uri, source.uri) }.map { it.origin }.toSet()
    return when {
        SourceOrigin.Kept in origins -> KeepState.Kept
        SourceOrigin.Configured in origins || SourceOrigin.Unknown in origins -> KeepState.None
        source.canBeKept -> KeepState.Offer
        else -> KeepState.None
    }
}
