package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubChange
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KtorHubRepositoryEventsTest {
    private val streamHeaders = headersOf(HttpHeaders.ContentType, "text/event-stream;charset=UTF-8")

    private class Listening(
        val signals: MutableList<Pair<Long, StreamSignal>>,
        val requests: MutableList<HttpRequestData>,
        val job: Job,
    ) {
        val values get() = signals.map { it.second }
    }

    /** Collects the stream against [answer]; the engine runs on the test's dispatcher, so time is virtual. */
    private fun TestScope.listen(
        clientId: String = "abc",
        answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): Listening {
        val requests = mutableListOf<HttpRequestData>()
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    requests += request
                    answer(request)
                }
            },
        )
        val repository = KtorHubRepository(HubAddress("http://hub:8080"), createHubHttpClient(engine))
        val signals = mutableListOf<Pair<Long, StreamSignal>>()
        val job = backgroundScope.launch {
            repository.events(clientId).collect { signals += currentTime to it }
        }
        runCurrent()
        return Listening(signals, requests, job)
    }

    private fun TestScope.stream(body: ByteReadChannel) = listen { respond(body, HttpStatusCode.OK, streamHeaders) }

    private suspend fun ByteChannel.send(text: String) {
        writeFully(text.encodeToByteArray())
        flush()
    }

    private val hubInfo = "event:hub.info\ndata:{\"version\":\"0.1.38\"}\n\n"
    private val muted = "id:2\nevent:master-mute.updated\ndata:{\"muted\":true}\n\n"
    private val mutedChange = StreamSignal.Change(HubChange.MasterMute(true))

    @Test
    fun asksForTheStreamWithTheClientIdUncompressed() = runTest {
        val l = stream(ByteChannel())
        val request = l.requests.single()
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("/api/v2/events", request.url.encodedPath)
        assertEquals("abc", request.url.parameters["clientId"])
        assertTrue(request.headers.getAll(HttpHeaders.Accept).orEmpty().any { "text/event-stream" in it })
        assertEquals("identity", request.headers[HttpHeaders.AcceptEncoding])
    }

    @Test
    fun hubInfoOpensAndLaterEventsAreChanges() = runTest {
        val body = ByteChannel()
        val l = stream(body)
        assertEquals(emptyList(), l.values)
        body.send(hubInfo); runCurrent()
        assertEquals<List<StreamSignal>>(listOf(StreamSignal.Opened), l.values)
        body.send(muted + ":keep-alive\nevent:something.new\ndata:{}\n\n"); runCurrent()
        assertEquals(listOf(StreamSignal.Opened, mutedChange), l.values)
    }

    @Test
    fun aNameSplitAcrossTwoWritesArrivesWhole() = runTest {
        val body = ByteChannel()
        val l = stream(body)
        body.send(hubInfo); runCurrent()
        val bytes = "event:output.updated\ndata:{\"outputId\":\"k\",\"displayName\":\"Küche\"}\n\n".encodeToByteArray()
        val cut = bytes.indexOfFirst { it < 0 } + 1
        body.writeFully(bytes, 0, cut); body.flush(); runCurrent()
        body.writeFully(bytes, cut, bytes.size); body.flush(); runCurrent()
        val change = (l.values.last() as StreamSignal.Change).change as HubChange.RoomUpdated
        assertEquals("Küche", change.room.name)
    }

    @Test
    fun theEndOfTheBodyAfterOpenedIsClosed() = runTest {
        val body = ByteChannel()
        val l = stream(body)
        body.send(hubInfo + muted); body.flushAndClose(); runCurrent()
        assertEquals(listOf(StreamSignal.Opened, mutedChange, StreamSignal.Ended(StreamEnd.Closed)), l.values)
        assertTrue(l.job.isCompleted)
    }

    @Test
    fun anIoErrorAfterOpenedIsClosed() = runTest {
        val body = ByteChannel()
        val l = stream(body)
        body.send(hubInfo); runCurrent()
        body.cancel(IOException("reset")); runCurrent()
        assertEquals(listOf(StreamSignal.Opened, StreamSignal.Ended(StreamEnd.Closed)), l.values)
    }

    private fun assertEnd(end: StreamEnd, l: Listening, at: Long? = null) {
        assertEquals<List<StreamSignal>>(listOf(StreamSignal.Ended(end)), l.values)
        if (at != null) assertEquals(at, l.signals.single().first)
        assertTrue(l.job.isCompleted)
    }

    @Test
    fun aConnectionThatCannotBeMadeIsFailed() = runTest {
        assertEnd(StreamEnd.Failed, listen { throw IOException("refused") })
    }

    @Test
    fun noResponseWithinThreeSecondsIsFailed() = runTest {
        val l = listen { awaitCancellation() }
        advanceTimeBy(2999); runCurrent()
        assertEquals(emptyList(), l.values)
        advanceTimeBy(2); runCurrent()
        assertEnd(StreamEnd.Failed, l, at = 3000)
    }

    @Test
    fun aBodyThatEndsBeforeHubInfoIsFailed() = runTest {
        assertEnd(StreamEnd.Failed, stream(ByteReadChannel(":keep-alive\n")))
    }

    @Test
    fun aStreamWithoutHubInfoWithinThreeSecondsIsNotOffered() = runTest {
        val body = ByteChannel()
        val l = stream(body)
        advanceTimeBy(2000); body.send(":keep-alive\n"); runCurrent()
        advanceTimeBy(999); runCurrent()
        assertEquals(emptyList(), l.values)
        advanceTimeBy(2); runCurrent()
        assertEnd(StreamEnd.NotOffered, l, at = 3000)
    }

    @Test
    fun tenSecondsWithoutALineIsSilent() = runTest {
        val body = ByteChannel()
        val l = stream(body)
        body.send(hubInfo); runCurrent()
        advanceTimeBy(9999); runCurrent()
        assertEquals<List<StreamSignal>>(listOf(StreamSignal.Opened), l.values)
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf(StreamSignal.Opened, StreamSignal.Ended(StreamEnd.Silent)), l.values)
        assertEquals(10_000, l.signals.last().first)
        assertTrue(l.job.isCompleted)
    }

    @Test
    fun keepAlivesHoldItOpenForMinutes() = runTest {
        val body = ByteChannel()
        val l = stream(body)
        body.send(hubInfo); runCurrent()
        repeat(60) {
            advanceTimeBy(5000)
            body.send(":keep-alive\n\n"); runCurrent()
        }
        assertEquals<List<StreamSignal>>(listOf(StreamSignal.Opened), l.values)
    }

    @Test
    fun theStreamHasNoRequestLimitAndASocketLimitOnlyPastTheSilenceLimit() = runTest {
        // The socket limit never ends a healthy stream; it closes the socket of a silent one.
        val timeouts = assertNotNull(stream(ByteChannel()).requests.single().getCapabilityOrNull(HttpTimeoutCapability))
        assertEquals(HttpTimeoutConfig.INFINITE_TIMEOUT_MS, timeouts.requestTimeoutMillis)
        assertEquals(15_000, timeouts.socketTimeoutMillis)
        assertEquals(3_000, timeouts.connectTimeoutMillis)
    }

    private fun TestScope.refusal(status: HttpStatusCode, retryAfter: String? = null) = listen {
        respond(
            """{"type":"urn:multiroom:error","status":${status.value}}""",
            status,
            if (retryAfter == null) headersOf(HttpHeaders.ContentType, "application/json")
            else headersOf(HttpHeaders.ContentType to listOf("application/json"), HttpHeaders.RetryAfter to listOf(retryAfter)),
        )
    }

    @Test
    fun aBusyOrFailingHubRefusesForAsLongAsItSays() = runTest {
        assertEnd(StreamEnd.Refused(7_000), refusal(HttpStatusCode.ServiceUnavailable, "7"))
        assertEnd(StreamEnd.Refused(30_000), refusal(HttpStatusCode.ServiceUnavailable))
        assertEnd(StreamEnd.Refused(30_000), refusal(HttpStatusCode.ServiceUnavailable, "Wed, 21 Oct 2026 07:28:00 GMT"))
        assertEnd(StreamEnd.Refused(30_000), refusal(HttpStatusCode.InternalServerError))
    }

    @Test
    fun aHubWithoutTheStreamDoesNotOfferIt() = runTest {
        assertEnd(StreamEnd.NotOffered, refusal(HttpStatusCode.NotFound))
        assertEnd(StreamEnd.NotOffered, refusal(HttpStatusCode.BadRequest))
        assertEnd(StreamEnd.NotOffered, refusal(HttpStatusCode.NotAcceptable))
        assertEnd(StreamEnd.NotOffered, refusal(HttpStatusCode.OK))
    }

    @Test
    fun cancellingTheCollectionCancelsTheRequest() = runTest {
        val body = ByteChannel()
        val l = stream(body)
        body.send(hubInfo); runCurrent()
        val call = l.requests.single().executionContext
        assertTrue(call.isActive)
        l.job.cancel(); runCurrent()
        assertTrue(l.job.isCompleted)
        assertTrue(call.isCompleted, "the request is still running")
    }
}
