package sonora.multiroom.mobile.domain

/** Why the hub cannot play a source now; the wording is in `cannotPlayText` (never the hub's). */
enum class CannotPlay { RadioNotRunning, Other }

/** Null when the source can play. A station that cannot needs the radio extension. */
fun cannotPlay(source: Source): CannotPlay? = when {
    source.playable -> null
    isStationAddress(source.uri) -> CannotPlay.RadioNotRunning
    else -> CannotPlay.Other
}
