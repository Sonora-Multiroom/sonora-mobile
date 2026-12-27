package sonora.multiroom.mobile.domain

// MOB-009: radio stations. Plain types and pure rules; the wire types stay in data/.

const val RADIO_PAGE_SIZE = 50

/** The hub's catalogue search cannot go past this many results. */
const val RADIO_RESULT_LIMIT = 10_000

const val RECENT_LIMIT = 10

/** The most recent stations Start Playback lists directly. */
const val RECENT_IN_START_PLAYBACK = 3

private const val NAME_LIMIT = 100

/** A radio station as the hub's catalogue lists it. Only what the app shows or sends is kept. */
data class Station(
    /** Identity. */
    val uuid: String,
    /** Passed unchanged to `POST /api/v2/play`. */
    val uri: String,
    val name: String?,
    val countryCode: String?,
    val codec: String?,
    /** kbit/s. */
    val bitrate: Int?,
)

enum class StationOrder { MostVoted, Trending, NameAZ }

/** [name] is already cleaned with [stationName]. */
data class StationQuery(
    val name: String?,
    val countryCode: String?,
    val tag: String?,
    val language: String?,
    val order: StationOrder,
)

data class StationPage(val stations: List<Station>, val nextOffset: Int?)

data class Country(val code: String, val name: String, val stationCount: Long)

data class Language(val name: String, val stationCount: Long)

data class Tag(val name: String, val stationCount: Long)

data class TagPage(val tags: List<Tag>, val nextOffset: Int?)

/** What the radio screen's chips and order control show; kept on the phone. */
data class RadioFilters(
    val country: Country? = null,
    val tag: String? = null,
    val language: String? = null,
    val order: StationOrder = StationOrder.MostVoted,
) {
    fun toQuery(name: String?) = StationQuery(name, country?.code, tag, language, order)

    /** A country, tag or language is chosen: "Clear filters" has something to clear. */
    val narrowed: Boolean get() = country != null || tag != null || language != null

    fun cleared() = copy(country = null, tag = null, language = null)
}

/**
 * A started station waiting to qualify for "Recent". [trackedAt] is the phone's clock (epoch ms)
 * when the start request was sent; [playingSince] is fixed once, by the first refresh that shows
 * the route playing.
 */
data class PendingStation(
    val station: Station,
    val routeId: String,
    val trackedAt: Long,
    val playingSince: Long?,
)

// ---- Names typed by the user --------------------------------------------------------------

/** The name to search for: `%` removed, trimmed, at most 100 characters; null when nothing is left. */
fun stationName(text: String): String? =
    text.replace("%", "").trim().take(NAME_LIMIT).trim().ifEmpty { null }

/** Like [stationName], with `/` removed too. */
fun tagName(text: String): String? =
    text.replace("%", "").replace("/", "").trim().take(NAME_LIMIT).trim().ifEmpty { null }

// ---- What a row says ----------------------------------------------------------------------

fun stationDisplayName(station: Station): String = station.name ?: "Unnamed station"

/** The known parts joined with " · ": country code, codec, "<n> kbps"; null when none is known. */
fun stationDetail(station: Station): String? =
    listOfNotNull(station.countryCode, station.codec, station.bitrate?.let { "$it kbps" })
        .joinToString(" · ")
        .ifEmpty { null }

// ---- Paging -------------------------------------------------------------------------------

/** [listed] plus the stations of [page] not yet listed (by `uuid`), in page order. */
fun mergePage(listed: List<Station>, page: StationPage): List<Station> {
    val seen = listed.mapTo(HashSet()) { it.uuid }
    return listed + page.stations.filter { seen.add(it.uuid) }
}

fun canLoadMore(nextOffset: Int?): Boolean = nextOffset != null && nextOffset < RADIO_RESULT_LIMIT

fun limitReached(nextOffset: Int?): Boolean = nextOffset != null && nextOffset >= RADIO_RESULT_LIMIT

// ---- Filters ------------------------------------------------------------------------------

/** The country whose code equals the phone's region, ignoring case. */
fun regionCountry(region: String, countries: List<Country>): Country? =
    region.takeIf { it.isNotBlank() }?.let { r -> countries.firstOrNull { it.code.equals(r, ignoreCase = true) } }

/** The items whose name contains the trimmed [text], ignoring case; all of them when it is blank. */
fun <T> narrow(items: List<T>, text: String, name: (T) -> String): List<T> {
    val needle = text.trim()
    return if (needle.isEmpty()) items else items.filter { name(it).contains(needle, ignoreCase = true) }
}

/** 6965 becomes "6,965". */
fun groupThousands(count: Long): String {
    val digits = count.toString()
    val negative = digits.startsWith("-")
    val body = digits.removePrefix("-")
    val grouped = body.reversed().chunked(3).joinToString(",").reversed()
    return if (negative) "-$grouped" else grouped
}

// ---- Recent -------------------------------------------------------------------------------

/**
 * [station] first, any older entry with its `uuid` removed, cut to [RECENT_LIMIT]. A station with
 * no details (one made from a source, [stationOf]) does not overwrite an entry that may have them:
 * that entry only moves to the top.
 */
fun addRecent(list: List<Station>, station: Station): List<Station> {
    val bare = station.countryCode == null && station.codec == null && station.bitrate == null
    val entry = list.firstOrNull { bare && it.uuid == station.uuid } ?: station
    return (listOf(entry) + list.filterNot { it.uuid == station.uuid }).take(RECENT_LIMIT)
}

/** The station a source carries, known by its name only; null for any other source. */
fun stationOf(source: Source): Station? = stationId(source.uri)?.let { id ->
    // Without the address's label: this is what a later start of the "Recent" row sends.
    Station(id, "radiobrowser://$id", source.name, countryCode = null, codec = null, bitrate = null)
}

// ---- Availability -------------------------------------------------------------------------

/** An extension with id `radio` (any letter case) and status Active. */
fun radioOffered(inventory: ExtensionInventory): Boolean =
    inventory.extensions.any { it.id.equals("radio", ignoreCase = true) && it.status == ExtensionStatus.Active }

// ---- Judging a started station (research R8) ----------------------------------------------

/** A station listened to for this long becomes "recent". Time spent starting does not count. */
const val RECENT_AFTER_MILLIS = 30_000L

sealed interface RecentVerdict {
    /** Add the station to the recent list and stop watching. */
    data object Recent : RecentVerdict

    /** The playback is gone, failed or is another station: stop watching, add nothing. */
    data object Drop : RecentVerdict

    /** Keep watching; [pending] is the entry to keep, with `playingSince` fixed once it is known. */
    data class Wait(val pending: PendingStation) : RecentVerdict
}

/**
 * Judges one pending station against what the hub reports now. The count starts when the audio
 * does: the first time the route is seen playing it is fixed, once and for all, at
 * `max(route.startedAt ?: now, trackedAt)`: the hub's own statement, but never before the request
 * was sent (a hub clock running behind must not let a station in early).
 */
fun judgeRecent(pending: PendingStation, snapshot: HubSnapshot, nowMillis: Long): RecentVerdict {
    val route = snapshot.routes.firstOrNull { it.id == pending.routeId && it.status != RouteStatus.Stopped }
        ?: return RecentVerdict.Drop
    val input = snapshot.sources.firstOrNull { it.id == route.inputId } ?: return RecentVerdict.Drop
    if (!sameStation(input.uri, pending.station.uri)) return RecentVerdict.Drop
    return when (route.status) {
        RouteStatus.Failed -> RecentVerdict.Drop
        RouteStatus.Active -> {
            val since = pending.playingSince
                ?: maxOf(route.startedAt?.toEpochMilliseconds() ?: nowMillis, pending.trackedAt)
            if (nowMillis - since >= RECENT_AFTER_MILLIS) RecentVerdict.Recent
            else RecentVerdict.Wait(pending.copy(playingSince = since))
        }
        else -> RecentVerdict.Wait(pending)
    }
}
