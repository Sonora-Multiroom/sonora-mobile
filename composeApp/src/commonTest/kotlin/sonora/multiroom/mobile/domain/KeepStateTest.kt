package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class KeepStateTest {
    private fun station(
        id: String,
        origin: SourceOrigin = SourceOrigin.Runtime,
        uri: String? = "radiobrowser://u1",
        enabled: Boolean = true,
        canBeKept: Boolean = origin == SourceOrigin.Runtime,
    ) = source(id, origin = origin, uri = uri, enabled = enabled).copy(canBeKept = canBeKept)

    private val playing = station("run")

    private fun state(vararg others: Source, source: Source? = playing) =
        keepState(snapshot(sources = listOfNotNull(source) + others), source)

    @Test
    fun noSourceOrNotAStationOffersNothing() {
        assertEquals(KeepState.None, state(source = null))
        for (uri in listOf("http://x", "radiobrowser://#x", null)) {
            assertEquals(KeepState.None, state(source = station("run", uri = uri)), uri.toString())
        }
    }

    @Test
    fun aKeptSourceIsKeptItself() =
        assertEquals(KeepState.Kept, state(source = station("run", SourceOrigin.Kept)))

    @Test
    fun anotherKeptSourceWithTheStationCountsAlsoOffAndLabelled() {
        val kept = station("k", SourceOrigin.Kept, uri = "radiobrowser://U1#djfm", enabled = false)
        assertEquals(KeepState.Kept, state(kept))
    }

    @Test
    fun aConfiguredOrUnknownSourceWithTheStationLeavesNothingToOffer() {
        val configured = station("c", SourceOrigin.Configured, uri = "radiobrowser://u1#djfm", enabled = false)
        assertEquals(KeepState.None, state(configured))
        assertEquals(KeepState.None, state(station("u", SourceOrigin.Unknown)))
    }

    @Test
    fun keptWinsOverConfigured() =
        assertEquals(KeepState.Kept, state(station("c", SourceOrigin.Configured), station("k", SourceOrigin.Kept)))

    @Test
    fun aRunTimeStationIsOfferedOnlyWhenTheHubCanKeepIt() {
        assertEquals(KeepState.Offer, state())
        assertEquals(KeepState.Offer, state(station("other", uri = "radiobrowser://u2", origin = SourceOrigin.Kept)))
        assertEquals(KeepState.None, state(source = station("run", canBeKept = false)))
    }
}
