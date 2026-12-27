package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubChange
import sonora.multiroom.mobile.domain.HubSnapshot
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** The stream's messages, shaped by api/openapi.json 0.1.38. */
class HubEventMappingTest {
    private val room = """{"outputId":"living","displayName":"Living Room","volume":70,"muted":true,"available":true,"enabled":true}"""
    private val group = """{"groupId":"down","displayName":"Downstairs","outputIds":["living"],"muted":false,"enabled":false,"system":false}"""
    private val input = """{"inputId":"x","displayName":"Radio","uri":"http://radio.example/s","enabled":true,"source":"EPHEMERAL",
        "pauseable":false,"autoRemove":true,"createdAt":"2026-12-13T10:00:00Z","defaultJoinMode":"MIX","origin":"LINK","playable":true}"""
    private val route = """{"routeId":"r1","inputId":"x","targetId":"down","targetType":"OUTPUT_GROUP","status":"ACTIVE",
        "paused":false,"pauseable":true,"transferable":true,"joinMode":"DUCK_OTHERS","outputs":["living"],"startedAt":"2026-12-13T10:00:05Z"}"""

    /** What a full read of the same JSON gives. */
    private suspend fun read(): HubSnapshot {
        val engine = MockEngine { request ->
            val body = when (request.url.encodedPath) {
                "/api/v2/outputs" -> "[$room]"
                "/api/v2/groups" -> "[$group]"
                "/api/v2/routes" -> "[$route]"
                "/api/v2/inputs" -> "[$input]"
                else -> """{"muted":true}"""
            }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val result = KtorHubRepository(HubAddress("http://hub:8080"), createHubHttpClient(engine)).snapshot()
        assertIs<HubResult.Ok<HubSnapshot>>(result, result.toString())
        return result.value
    }

    @Test
    fun eachReportGivesTheSameObjectAsAFullRead() = runTest {
        val snapshot = read()
        assertEquals(HubChange.RoomUpdated(snapshot.rooms.single()), toHubChange("output.updated", room))
        assertEquals(HubChange.GroupUpdated(snapshot.groups.single()), toHubChange("group.updated", group))
        assertEquals(HubChange.SourceUpdated(snapshot.sources.single()), toHubChange("input.created", input))
        assertEquals(HubChange.SourceUpdated(snapshot.sources.single()), toHubChange("input.updated", input))
        assertEquals(HubChange.RouteUpdated(snapshot.routes.single()), toHubChange("route.created", route))
        assertEquals(HubChange.RouteUpdated(snapshot.routes.single()), toHubChange("route.updated", route))
        assertEquals(HubChange.MasterMute(true), toHubChange("master-mute.updated", """{"muted":true}"""))
    }

    @Test
    fun removalsNameWhatWentWhateverTheCause() {
        assertEquals(HubChange.SourceRemoved("x"), toHubChange("input.removed", """{"inputId":"x"}"""))
        for (cause in listOf("STOPPED_BY_COMMAND", "FAILED", "SOMETHING_NEW")) {
            assertEquals(HubChange.RouteRemoved("r1"), toHubChange("route.removed", """{"routeId":"r1","cause":"$cause"}"""), cause)
        }
        assertEquals(HubChange.RouteRemoved("r1"), toHubChange("route.removed", """{"routeId":"r1"}"""))
    }

    @Test
    fun whatTheAppDoesNotShowIsIgnored() {
        assertNull(toHubChange("output.route.updated", """{"outputId":"living","routeId":"r1","ducked":true}"""))
        assertNull(toHubChange("hub.info", """{"version":"0.1.38"}"""))
        assertNull(toHubChange("something.new", "not even json"))
    }

    @Test
    fun aKnownReportThatCannotBeReadIsUnreadable() {
        val known = listOf(
            "output.updated", "group.updated", "input.created", "input.updated", "input.removed",
            "route.created", "route.updated", "route.removed", "master-mute.updated",
        )
        for (event in known) {
            assertEquals(HubChange.Unreadable, toHubChange(event, """{"outputId":"""), "$event: broken JSON")
            assertEquals(HubChange.Unreadable, toHubChange(event, ""), "$event: no data")
            assertEquals(HubChange.Unreadable, toHubChange(event, "{}"), "$event: no id or value")
        }
    }

    @Test
    fun unknownFieldsAndEnumValuesAreTolerated() {
        val updated = toHubChange(
            "route.updated",
            """{"routeId":"r","inputId":"i","targetId":"z","targetType":"ZONE","status":"PAUSING","future":{"x":1}}""",
        )
        assertIs<HubChange.RouteUpdated>(updated)
        assertEquals("r", updated.route.id)
    }

    @Test
    fun aPromotionArrivesAsAKeptSource() {
        val change = toHubChange(
            "input.updated",
            """{"inputId":"x","displayName":"X","uri":"radiobrowser://u1","source":"STATIC","origin":"STORED","playable":true}""",
        )
        assertIs<HubChange.SourceUpdated>(change)
        assertEquals(sonora.multiroom.mobile.domain.SourceOrigin.Kept, change.source.origin)
    }
}
