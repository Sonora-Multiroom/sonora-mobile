package sonora.multiroom.mobile.domain

/** Where one of the app's own starts came from (MOB-011). */
enum class StartOrigin { StartPlayback, Share, DirectShare }

/** The app's start that the hub has not answered yet, or has answered but not yet shown. */
data class PendingStart(
    val what: StartWhat,
    val target: Target,
    /** [StartNames.source] is null for a link. */
    val names: StartNames,
    val origin: StartOrigin,
    /** The hub it was sent to. */
    val address: HubAddress,
    /** The screen waiting for it; null for a direct share and for a screen that has closed. */
    val owner: Any?,
    /** Set when the hub answered with a route. */
    val routeId: String? = null,
    /** The session's `startedSeq` at that answer (fence rule, `HubSession`). */
    val answeredAfterSeq: Long? = null,
)

/**
 * The playback [pending] started, as far as [snapshot] shows it. After the answer it is the route the
 * hub named. Before it, or when the answer was lost, it is a live route on the addressed target that
 * plays what is starting; several matches take the last one listed.
 */
fun startedRoute(snapshot: HubSnapshot, pending: PendingStart): Route? {
    pending.routeId?.let { id -> return snapshot.routes.firstOrNull { it.id == id } }
    val inputIds = when (val what = pending.what) {
        is StartWhat.Source -> setOf(what.id)
        is StartWhat.Station -> snapshot.runtimeInputs { sameStation(it.uri, what.station.uri) }
        is StartWhat.Link -> snapshot.runtimeInputs { sameLink(it.uri, what.uri) }
    }
    return snapshot.routes.lastOrNull {
        it.status != RouteStatus.Stopped && it.target == pending.target && it.inputId in inputIds
    }
}

private fun HubSnapshot.runtimeInputs(matches: (Source) -> Boolean): Set<String> =
    sources.filter { it.origin == SourceOrigin.Runtime && matches(it) }.map { it.id }.toSet()

/** Trimmed, with the scheme and host compared case-insensitively. */
internal fun sameLink(stored: String?, sent: String): Boolean {
    if (stored == null) return false
    return normaliseForCompare(stored) == normaliseForCompare(sent)
}

private fun normaliseForCompare(link: String): String {
    val trimmed = link.trim()
    val schemeEnd = trimmed.indexOf("://")
    if (schemeEnd < 0) return trimmed
    val hostEnd = trimmed.indexOfAny(charArrayOf('/', '?', '#'), schemeEnd + 3).let { if (it < 0) trimmed.length else it }
    return trimmed.substring(0, hostEnd).lowercase() + trimmed.substring(hostEnd)
}
