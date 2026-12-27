package sonora.multiroom.mobile.domain

/** Why the hub cannot play a source now; the wording is in `cannotPlayText` (never the hub's). */
enum class CannotPlay { RadioNotRunning, Other }

/**
 * A station source the hub cannot play means it can play no station now, whether chosen on the radio
 * screen or taken from "Recent", even while the radio extension is still listed as active.
 */
fun stationsCannotPlay(sources: List<Source>): Boolean = sources.any { cannotPlay(it) == CannotPlay.RadioNotRunning }

/** Null when the source can play. A station that cannot needs the radio extension. */
fun cannotPlay(source: Source): CannotPlay? = when {
    source.playable -> null
    isStationAddress(source.uri) -> CannotPlay.RadioNotRunning
    else -> CannotPlay.Other
}
