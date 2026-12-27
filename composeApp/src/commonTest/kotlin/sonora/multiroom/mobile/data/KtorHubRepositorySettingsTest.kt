package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.Extension
import sonora.multiroom.mobile.domain.ExtensionConnection
import sonora.multiroom.mobile.domain.ExtensionInventory
import sonora.multiroom.mobile.domain.ExtensionStatus
import sonora.multiroom.mobile.domain.HubAddress
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Contract tests 1–8 of specs/004-settings-sources/contracts/hub-repository.md. */
class KtorHubRepositorySettingsTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")

    private class Recorded(val method: HttpMethod, val path: String, val query: String, val body: String)

    private fun repository(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String = "{}",
        headers: io.ktor.http.Headers = json,
        log: MutableList<Recorded> = mutableListOf(),
    ): Pair<KtorHubRepository, MutableList<Recorded>> {
        val engine = MockEngine { request: HttpRequestData ->
            log += Recorded(request.method, request.url.encodedPath, request.url.encodedQuery, request.body.toByteArray().decodeToString())
            respond(body, status, headers)
        }
        return KtorHubRepository(HubAddress("http://hub:8080"), createHubHttpClient(engine)) to log
    }

    private suspend fun KtorHubRepository.enableCalls(id: String, enabled: Boolean) = listOf(
        setRoomEnabled(id, enabled),
        setGroupEnabled(id, enabled),
        setSourceEnabled(id, enabled),
    )

    // ---- 1: the three PUTs ------------------------------------------------------------------

    @Test
    fun theEnabledCallsPutExactlyTheEnabledFlag() = runTest {
        for (enabled in listOf(false, true)) {
            val (repo, log) = repository(body = """{"outputId":"a","enabled":$enabled}""")
            assertEquals(List(3) { HubResult.Ok(Unit) }, repo.enableCalls("a", enabled))
            assertEquals(listOf("/api/v2/outputs/a/enabled", "/api/v2/groups/a/enabled", "/api/v2/inputs/a/enabled"), log.map { it.path })
            for (r in log) {
                assertEquals(HttpMethod.Put, r.method)
                assertEquals("""{"enabled":$enabled}""", r.body)
            }
        }
    }

    @Test
    fun anEmptyBodyIsStillOk() = runTest {
        val (repo, _) = repository(status = HttpStatusCode.NoContent, body = "")
        assertEquals(List(3) { HubResult.Ok(Unit) }, repo.enableCalls("a", true))
    }

    // ---- 2: encoding ------------------------------------------------------------------------

    @Test
    fun anIdNeedingEncodingArrivesEncoded() = runTest {
        val (repo, log) = repository()
        // The generated client splits its path on "/", so a slash in an id is not supported (hub ids
        // are slugs); spaces are encoded.
        repo.enableCalls("a b", true)
        assertEquals(
            listOf("/api/v2/outputs/a%20b/enabled", "/api/v2/groups/a%20b/enabled", "/api/v2/inputs/a%20b/enabled"),
            log.map { it.path },
        )
    }

    // ---- 6: errors --------------------------------------------------------------------------

    @Test
    fun problemDetailsBecomeRejected() = runTest {
        val (repo, _) = repository(status = HttpStatusCode.NotFound, body = Fixtures.PROBLEM_NOT_FOUND, headers = problem)
        val expected = HubResult.Err(HubError.Rejected(404, "urn:multiroom:error:not-found", null, null))
        assertEquals(List(3) { expected }, repo.enableCalls("a", false))
    }

    @Test
    fun anIoFailureIsUnreachable() = runTest {
        val engine = MockEngine { throw kotlinx.io.IOException("down") }
        val repo = KtorHubRepository(HubAddress("http://hub:8080"), createHubHttpClient(engine))
        assertEquals(List(3) { HubResult.Err(HubError.Unreachable) }, repo.enableCalls("a", false))
    }

    // ---- 7: never group volume --------------------------------------------------------------

    @Test
    fun neverCallsGroupVolume() = runTest {
        val (repo, log) = repository()
        repo.enableCalls("g", false)
        assertTrue(log.none { it.path.endsWith("/volume") })
    }

    // ---- 3: removeSource --------------------------------------------------------------------

    @Test
    fun removeSourceDeletesTheInput() = runTest {
        val (repo, log) = repository(status = HttpStatusCode.NoContent, body = "")
        assertEquals(HubResult.Ok(Unit), repo.removeSource("x"))
        assertEquals(HttpMethod.Delete, log.single().method)
        assertEquals("/api/v2/inputs/x", log.single().path)
    }

    @Test
    fun removeSourceMapsErrors() = runTest {
        val bad = """{"type":"urn:multiroom:error:bad-request","title":"Bad","status":400}"""
        val (repo400, _) = repository(status = HttpStatusCode.BadRequest, body = bad, headers = problem)
        assertEquals(HubResult.Err(HubError.Rejected(400, "urn:multiroom:error:bad-request", null, null)), repo400.removeSource("x"))
        val (repo404, _) = repository(status = HttpStatusCode.NotFound, body = Fixtures.PROBLEM_NOT_FOUND, headers = problem)
        assertEquals(HubResult.Err(HubError.Rejected(404, "urn:multiroom:error:not-found", null, null)), repo404.removeSource("x"))
        val down = KtorHubRepository(HubAddress("http://hub:8080"), createHubHttpClient(MockEngine { throw kotlinx.io.IOException("down") }))
        assertEquals(HubResult.Err(HubError.Unreachable), down.removeSource("x"))
    }

    // ---- 5: countRooms ----------------------------------------------------------------------

    @Test
    fun countRoomsRequestsEveryOutputAndCountsThem() = runTest {
        val (repo, log) = repository(body = Fixtures.OUTPUTS)
        assertEquals(HubResult.Ok(3), repo.countRooms())
        assertEquals(HttpMethod.Get, log.single().method)
        assertEquals("/api/v2/outputs", log.single().path)
        assertEquals("includeDisabled=true", log.single().query)
    }

    @Test
    fun anEmptyListIsZeroRooms() = runTest {
        val (repo, _) = repository(body = "[]")
        assertEquals(HubResult.Ok(0), repo.countRooms())
    }

    @Test
    fun aReplyThatIsNotAListOfOutputsIsUnexpected() = runTest {
        val (html, _) = repository(body = "<html>hello</html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
        assertEquals(HubResult.Err(HubError.Unexpected), html.countRooms())
        val (obj, _) = repository(body = """{"hello":"world"}""")
        assertEquals(HubResult.Err(HubError.Unexpected), obj.countRooms())
    }

    @Test
    fun countRoomsMapsErrors() = runTest {
        val (repo500, _) = repository(status = HttpStatusCode.InternalServerError, body = "oops", headers = headersOf(HttpHeaders.ContentType, "text/plain"))
        assertEquals(HubResult.Err(HubError.Rejected(500, null, null, null)), repo500.countRooms())
        val down = KtorHubRepository(HubAddress("http://hub:8080"), createHubHttpClient(MockEngine { throw kotlinx.io.IOException("down") }))
        assertEquals(HubResult.Err(HubError.Unreachable), down.countRooms())
    }

    @Test
    fun aReplyAfterTheTimeoutIsUnreachable() = runTest {
        val engine = MockEngine {
            kotlinx.coroutines.delay(4_000)
            respond("[]", HttpStatusCode.OK, json)
        }
        val repo = KtorHubRepository(HubAddress("http://hub:8080"), createHubHttpClient(engine))
        assertEquals(HubResult.Err(HubError.Unreachable), repo.countRooms())
    }

    // ---- 4: extensions ----------------------------------------------------------------------

    private suspend fun inventoryOf(body: String): ExtensionInventory {
        val (repo, log) = repository(body = body)
        val result = repo.extensions()
        assertEquals("/api/v2/extensions", log.single().path)
        return (result as HubResult.Ok).value
    }

    @Test
    fun theSampleMapsToFiveExtensions() = runTest {
        val inventory = inventoryOf(Fixtures.EXTENSIONS)
        assertTrue(inventory.loadingEnabled)
        assertEquals(
            listOf(
                Extension("tts", "Text to speech", ExtensionStatus.Active, ExtensionConnection.NotApplicable),
                Extension("dlna", "DLNA renderer", ExtensionStatus.Active, ExtensionConnection.Connected),
                Extension("mqtt", "MQTT bridge", ExtensionStatus.Active, ExtensionConnection.Disconnected),
                Extension("legacy", "Legacy plugin", ExtensionStatus.Rejected, ExtensionConnection.NotApplicable),
                Extension("spare", "Spare", ExtensionStatus.Inactive, ExtensionConnection.NotApplicable),
            ),
            inventory.extensions,
        )
    }

    @Test
    fun anUnknownStatusOrConnectionIsUnknownAndNeverFailsTheCall() = runTest {
        val e = inventoryOf("""{"extensions":[{"id":"x","name":"X","status":"SOMETHING_NEW","connectionState":"SOMETHING_ELSE"}]}""").extensions.single()
        assertEquals(ExtensionStatus.Unknown, e.status)
        assertEquals(ExtensionConnection.Unknown, e.connection)
        val missing = inventoryOf("""{"extensions":[{"id":"x","name":"X"}]}""").extensions.single()
        assertEquals(ExtensionStatus.Unknown, missing.status)
    }

    @Test
    fun aMissingNameIsTheIdAndAnEntryWithNeitherIsDropped() = runTest {
        val inventory = inventoryOf("""{"extensions":[{"id":"x","status":"ACTIVE"},{"status":"ACTIVE"},{"id":" ","name":" "}]}""")
        assertEquals(listOf("x"), inventory.extensions.map { it.name })
    }

    @Test
    fun loadingEnabledFalseAndMissing() = runTest {
        val off = inventoryOf("""{"loadingEnabled":false,"extensions":[]}""")
        assertEquals(false, off.loadingEnabled)
        assertTrue(off.extensions.isEmpty())
        assertEquals(true, inventoryOf("""{"extensions":[]}""").loadingEnabled)
    }

    @Test
    fun extensionsUnreachable() = runTest {
        val down = KtorHubRepository(HubAddress("http://hub:8080"), createHubHttpClient(MockEngine { throw kotlinx.io.IOException("down") }))
        assertEquals(HubResult.Err(HubError.Unreachable), down.extensions())
    }

    // ---- 012: the requests that write the hub's store wait 6 s ------------------------------------

    private fun slow(millis: Long) = KtorHubRepository(
        HubAddress("http://hub:8080"),
        createHubHttpClient(
            MockEngine {
                kotlinx.coroutines.delay(millis)
                respond("{}", HttpStatusCode.OK, json)
            },
        ),
    )

    @Test
    fun aStoreWriteMayTakeUpToSixSeconds() = runTest {
        assertEquals(HubResult.Ok(Unit), slow(5_500).setSourceEnabled("x", false))
        assertEquals(HubResult.Ok(Unit), slow(5_500).removeSource("x"))
        assertEquals(HubResult.Err(HubError.Unreachable), slow(6_500).setSourceEnabled("x", false))
        assertEquals(HubResult.Err(HubError.Unreachable), slow(6_500).removeSource("x"))
    }

    @Test
    fun theOtherSwitchesStillGiveUpAfterThreeSeconds() = runTest {
        assertEquals(HubResult.Err(HubError.Unreachable), slow(3_500).setRoomEnabled("x", false))
        assertEquals(HubResult.Err(HubError.Unreachable), slow(3_500).snapshot())
    }

    // ---- 012: keepSource ------------------------------------------------------------------------

    @Test
    fun keepSourcePutsWithoutABody() = runTest {
        val (repo, log) = repository(body = """{"inputId":"x","origin":"STORED","playable":true}""")
        assertEquals(HubResult.Ok(Unit), repo.keepSource("x"))
        val r = log.single()
        assertEquals(HttpMethod.Put, r.method)
        assertEquals("/api/v2/inputs/x/persistent", r.path)
        assertEquals("", r.body)
    }

    @Test
    fun aFullStoreKeepsItsReason() = runTest {
        val full = """{"type":"urn:multiroom:error:conflict","status":409,"reason":"INPUT_STORE_FULL"}"""
        val (repo, _) = repository(status = HttpStatusCode.Conflict, body = full, headers = problem)
        val error = assertIs<HubResult.Err>(repo.keepSource("x")).error
        assertEquals(RefusalReason.INPUT_STORE_FULL, assertIs<HubError.Rejected>(error).reason)
    }

    @Test
    fun otherRefusalsOfKeepingAreRejected() = runTest {
        for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.NotFound, HttpStatusCode.InternalServerError)) {
            val (repo, _) = repository(status = status, body = "{}", headers = problem)
            val error = assertIs<HubResult.Err>(repo.keepSource("x")).error
            assertEquals(status.value, assertIs<HubError.Rejected>(error).status)
        }
    }

    @Test
    fun keepingMayTakeUpToSixSeconds() = runTest {
        assertEquals(HubResult.Ok(Unit), slow(5_500).keepSource("x"))
        assertEquals(HubResult.Err(HubError.Unreachable), slow(6_500).keepSource("x"))
    }
}
