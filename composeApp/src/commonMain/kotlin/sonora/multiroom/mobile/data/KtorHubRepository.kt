package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.Country
import sonora.multiroom.mobile.domain.RADIO_PAGE_SIZE
import sonora.multiroom.mobile.domain.ExtensionInventory
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.Language
import sonora.multiroom.mobile.domain.Route
import sonora.multiroom.mobile.domain.StationOrder
import sonora.multiroom.mobile.domain.StationPage
import sonora.multiroom.mobile.domain.StationQuery
import sonora.multiroom.mobile.domain.TagPage
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.hub.generated.apis.ExtensionsApi
import sonora.multiroom.mobile.hub.generated.apis.GroupsApi
import sonora.multiroom.mobile.hub.generated.apis.InputsApi
import sonora.multiroom.mobile.hub.generated.apis.MasterMuteApi
import sonora.multiroom.mobile.hub.generated.apis.OutputsApi
import sonora.multiroom.mobile.hub.generated.apis.PlaybackApi
import sonora.multiroom.mobile.hub.generated.apis.RadioApi
import sonora.multiroom.mobile.hub.generated.apis.RoutesApi
import sonora.multiroom.mobile.hub.generated.models.CreateRouteRequest
import sonora.multiroom.mobile.hub.generated.models.EnabledRequest
import sonora.multiroom.mobile.hub.generated.models.MuteRequest
import sonora.multiroom.mobile.hub.generated.models.PauseRequest
import sonora.multiroom.mobile.hub.generated.models.PlaybackRequest
import sonora.multiroom.mobile.hub.generated.models.TransferRequest
import sonora.multiroom.mobile.hub.generated.models.VolumeRequest
import sonora.multiroom.mobile.domain.inStartOrder
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The only class that touches the generated client (Constitution I). */
class KtorHubRepository(address: HubAddress, client: HttpClient) : HubRepository {
    private val outputs = OutputsApi(address.baseUrl, client)
    private val groups = GroupsApi(address.baseUrl, client)
    private val routes = RoutesApi(address.baseUrl, client)
    private val inputs = InputsApi(address.baseUrl, client)
    private val masterMute = MasterMuteApi(address.baseUrl, client)
    private val extensions = ExtensionsApi(address.baseUrl, client)

    // Same engine, longer request/socket timeouts; connecting still fails fast.
    private val playback = PlaybackApi(
        address.baseUrl,
        client.config {
            install(HttpTimeout) {
                requestTimeoutMillis = LINK_TIMEOUT_MILLIS
                socketTimeoutMillis = LINK_TIMEOUT_MILLIS
                connectTimeoutMillis = HUB_TIMEOUT_MILLIS
            }
        },
    )

    // The radio requests wait a little longer than the hub's own 5 s bound (RADIO_TIMEOUT_MILLIS).
    private val radio = RadioApi(
        address.baseUrl,
        client.config {
            install(HttpTimeout) {
                requestTimeoutMillis = RADIO_TIMEOUT_MILLIS
                socketTimeoutMillis = RADIO_TIMEOUT_MILLIS
                connectTimeoutMillis = HUB_TIMEOUT_MILLIS
            }
        },
    )

    // Keeping a source, turning a kept one on or off and removing it write the hub's store (HUB-041), so these wait
    // longer than the hub's own 5 s bound on a write. Reading the sources stays on [inputs].
    private val storedInputs = InputsApi(
        address.baseUrl,
        client.config {
            install(HttpTimeout) {
                requestTimeoutMillis = STORE_TIMEOUT_MILLIS
                socketTimeoutMillis = STORE_TIMEOUT_MILLIS
                connectTimeoutMillis = HUB_TIMEOUT_MILLIS
            }
        },
    )

    override suspend fun snapshot(): HubResult<HubSnapshot> = coroutineScope {
        // The hub omits disabled items by default; Rooms must show them as "Off".
        val o = async { hubCall { outputs.listOutputs(includeDisabled = true) } }
        val g = async { hubCall { groups.listGroups(includeDisabled = true) } }
        val r = async { hubCall { routes.listRoutes() } }
        val i = async { hubCall { inputs.listInputs(includeDisabled = true) } }
        val m = async { hubCall { masterMute.getMasterMute() } }
        val results = listOf(o.await(), g.await(), r.await(), i.await(), m.await())

        // A partial snapshot would misplace rooms, so any failure fails the whole refresh.
        val failure = results.filterIsInstance<HubResult.Err>().firstOrNull()
        if (failure != null) return@coroutineScope failure

        @Suppress("UNCHECKED_CAST")
        HubResult.Ok(
            HubSnapshot(
                rooms = (o.await() as HubResult.Ok).value.mapNotNull { it.toRoom() },
                groups = (g.await() as HubResult.Ok).value.mapNotNull { it.toGroup() },
                routes = (r.await() as HubResult.Ok).value.mapNotNull { it.toRoute() }.inStartOrder(),
                sources = (i.await() as HubResult.Ok).value.mapNotNull { it.toSource() },
                masterMuted = (m.await() as HubResult.Ok).value.muted ?: false,
            ),
        )
    }

    // Written by hand: a generated call returns only when the body ends, and this one never does.
    private val streaming = client.config {
        install(HttpTimeout) {
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            // Silence is judged here, at 10 s. This only frees the socket of a silent hub: closing
            // the stream does not interrupt OkHttp's blocked read.
            socketTimeoutMillis = STREAM_SOCKET_TIMEOUT_MILLIS
            connectTimeoutMillis = HUB_TIMEOUT_MILLIS
        }
    }
    private val eventsUrl = address.baseUrl + "/api/v2/events"

    override fun events(clientId: String): Flow<StreamSignal> = channelFlow {
        val wire = Channel<Wire>(Channel.BUFFERED)
        // Only reads. The time limits are applied here, apart from the socket.
        val reader = launch {
            try {
                readStream(clientId, wire)
            } catch (e: CancellationException) {
                // Rethrows when this reader was cancelled; otherwise the body failed.
                currentCoroutineContext().ensureActive()
            } catch (e: Exception) {
                // The end of the channel says enough.
            } finally {
                wire.close()
            }
        }
        val end = follow(wire) { send(it) }
        reader.cancel()
        send(StreamSignal.Ended(end))
    }

    private suspend fun readStream(clientId: String, wire: SendChannel<Wire>) {
        streaming.prepareGet(eventsUrl) {
            parameter("clientId", clientId)
            header(HttpHeaders.Accept, ContentType.Text.EventStream.toString())
            // A compressed stream would arrive in blocks instead of message by message.
            header(HttpHeaders.AcceptEncoding, "identity")
        }.execute { response ->
            val answer = Wire.Answer(response.status.value, response.contentType(), response.headers[HttpHeaders.RetryAfter])
            wire.send(answer)
            if (answer.refusal() != null) return@execute
            val body = response.bodyAsChannel()
            while (true) wire.send(Wire.Line(body.readUTF8Line() ?: break))
        }
    }

    /** Turns what arrives into signals until the stream is over; returns how it ended. */
    private suspend fun follow(wire: ReceiveChannel<Wire>, emit: suspend (StreamSignal) -> Unit): StreamEnd {
        val parser = SseParser()
        var answered = false

        // Up to `hub.info`, which the answer and the first message share one short limit for.
        var failure: StreamEnd? = null
        val inTime = withTimeoutOrNull(HUB_TIMEOUT_MILLIS) {
            val answer = wire.receiveCatching().getOrNull() as? Wire.Answer
            failure = if (answer == null) StreamEnd.Failed else answer.refusal()
            if (failure != null) return@withTimeoutOrNull
            answered = true
            while (true) {
                val line = wire.receiveCatching().getOrNull() as? Wire.Line
                if (line == null) {
                    failure = StreamEnd.Failed
                    break
                }
                if (parser.feed(line.text)?.event == "hub.info") break
            }
        } != null
        // A hub that answers while its messages are held back is not unreachable.
        if (!inTime) return if (answered) StreamEnd.NotOffered else StreamEnd.Failed
        failure?.let { return it }
        emit(StreamSignal.Opened)

        while (true) {
            val received = withTimeoutOrNull(STREAM_SILENCE_MILLIS) { wire.receiveCatching() } ?: return StreamEnd.Silent
            val line = received.getOrNull() as? Wire.Line ?: return StreamEnd.Closed
            val event = parser.feed(line.text) ?: continue
            toHubChange(event.event, event.data)?.let { emit(StreamSignal.Change(it)) }
        }
    }

    /** What the reader of the stream hands on. */
    private sealed interface Wire {
        class Answer(val status: Int, val contentType: ContentType?, val retryAfter: String?) : Wire {
            /** Null when this answer is a stream. */
            fun refusal(): StreamEnd? = when {
                status == HttpStatusCode.OK.value && contentType?.match(ContentType.Text.EventStream) == true -> null
                status >= HttpStatusCode.InternalServerError.value -> StreamEnd.Refused(
                    retryAfter?.trim()?.toLongOrNull()?.coerceIn(0, SECONDS_PER_DAY)?.times(1000) ?: STREAM_RETRY_MILLIS,
                )
                else -> StreamEnd.NotOffered
            }
        }

        class Line(val text: String) : Wire
    }

    // Response bodies are ignored: the next refresh is the confirmation. There is deliberately no
    // call to GroupsApi.setGroupVolume anywhere (it would flatten the balance between rooms).

    override suspend fun setRoomVolume(roomId: String, volume: Int): HubResult<Unit> =
        hubCallUnit { outputs.setOutputVolume(roomId, VolumeRequest(volume.coerceIn(0, 100))) }

    override suspend fun stopRoute(routeId: String): HubResult<Unit> =
        hubCallUnit { routes.deleteRoute(routeId) }

    override suspend fun setRoutePaused(routeId: String, paused: Boolean): HubResult<Unit> =
        hubCallUnit { routes.setPauseState(routeId, PauseRequest(paused)) }

    override suspend fun setMasterMute(muted: Boolean): HubResult<Unit> =
        hubCallUnit { masterMute.setMasterMute(MuteRequest(muted)) }

    override suspend fun setRoomMute(roomId: String, muted: Boolean): HubResult<Unit> =
        hubCallUnit { outputs.setOutputMute(roomId, MuteRequest(muted)) }

    override suspend fun setGroupMute(groupId: String, muted: Boolean): HubResult<Unit> =
        hubCallUnit { groups.setGroupMute(groupId, MuteRequest(muted)) }

    override suspend fun setRoomEnabled(roomId: String, enabled: Boolean): HubResult<Unit> =
        hubCallUnit { outputs.setOutputEnabled(roomId, EnabledRequest(enabled)) }

    override suspend fun setGroupEnabled(groupId: String, enabled: Boolean): HubResult<Unit> =
        hubCallUnit { groups.setGroupEnabled(groupId, EnabledRequest(enabled)) }

    override suspend fun setSourceEnabled(sourceId: String, enabled: Boolean): HubResult<Unit> =
        hubCallUnit { storedInputs.setInputEnabled(sourceId, EnabledRequest(enabled)) }

    override suspend fun removeSource(sourceId: String): HubResult<Unit> =
        hubCallUnit { storedInputs.deleteInput(sourceId) }

    override suspend fun keepSource(sourceId: String): HubResult<Unit> =
        hubCallUnit { storedInputs.persistInput(sourceId) }

    override suspend fun extensions(): HubResult<ExtensionInventory> =
        when (val result = hubCall { extensions.listExtensions() }) {
            is HubResult.Err -> result
            is HubResult.Ok -> HubResult.Ok(result.value.toInventory())
        }

    override suspend fun countRooms(): HubResult<Int> =
        when (val result = hubCall { outputs.listOutputs(includeDisabled = true) }) {
            is HubResult.Err -> result
            is HubResult.Ok -> HubResult.Ok(result.value.count { it.toRoom() != null })
        }

    override suspend fun startSource(inputId: String, target: Target): HubResult<Route> {
        val request = when (target) {
            is Target.Room -> CreateRouteRequest(inputId, target.id, CreateRouteRequest.TargetType.SINGLE_OUTPUT)
            is Target.Group -> CreateRouteRequest(inputId, target.id, CreateRouteRequest.TargetType.OUTPUT_GROUP)
            is Target.Unknown -> throw IllegalArgumentException("Cannot start playback on an unknown target type")
        }
        // joinMode stays null: the hub applies the source's default, else replace.
        return when (val result = hubCall { routes.createRoute(request) }) {
            is HubResult.Err -> result
            is HubResult.Ok -> result.value.toRoute()?.let { HubResult.Ok(it) } ?: HubResult.Err(HubError.Unexpected)
        }
    }

    override suspend fun playLink(uri: String, target: Target): HubResult<Route> {
        val request = when (target) {
            is Target.Room -> PlaybackRequest(uri, target.id, PlaybackRequest.TargetType.SINGLE_OUTPUT)
            is Target.Group -> PlaybackRequest(uri, target.id, PlaybackRequest.TargetType.OUTPUT_GROUP)
            is Target.Unknown -> throw IllegalArgumentException("Cannot play a link on an unknown target type")
        }
        // No displayName, volume or joinMode: the hub names the link and each room keeps its volume.
        return when (val result = hubCall { playback.playback(request) }) {
            is HubResult.Err -> result
            is HubResult.Ok -> result.value.route?.toRoute()?.let { HubResult.Ok(it) } ?: HubResult.Err(HubError.Unexpected)
        }
    }

    override suspend fun transferRoute(routeId: String, target: Target): HubResult<Route> {
        val request = when (target) {
            is Target.Room -> TransferRequest(target.id, TransferRequest.TargetType.SINGLE_OUTPUT)
            is Target.Group -> TransferRequest(target.id, TransferRequest.TargetType.OUTPUT_GROUP)
            is Target.Unknown -> throw IllegalArgumentException("Cannot move a playback to an unknown target type")
        }
        return when (val result = hubCall { routes.transferRoute(routeId, request) }) {
            is HubResult.Err -> result
            // The hub answers with the NEW route; one the app cannot read is unexpected.
            is HubResult.Ok -> result.value.toRoute()?.let { HubResult.Ok(it) } ?: HubResult.Err(HubError.Unexpected)
        }
    }

    override suspend fun searchStations(query: StationQuery, offset: Int): HubResult<StationPage> {
        val order = when (query.order) {
            StationOrder.MostVoted -> RadioApi.OrderSearchRadioStations.VOTES
            StationOrder.Trending -> RadioApi.OrderSearchRadioStations.CLICK_COUNT
            StationOrder.NameAZ -> RadioApi.OrderSearchRadioStations.NAME
        }
        // No direction, codec or bitrateMin: the hub's defaults are what the app wants.
        val result = hubCall {
            radio.searchRadioStations(
                name = query.name,
                tag = query.tag,
                countryCode = query.countryCode,
                language = query.language,
                order = order,
                limit = RADIO_PAGE_SIZE,
                offset = offset,
            )
        }
        return when (result) {
            is HubResult.Err -> result
            is HubResult.Ok -> HubResult.Ok(result.value.toStationPage())
        }
    }

    override suspend fun radioCountries(): HubResult<List<Country>> =
        when (val result = hubCall { radio.listRadioCountries() }) {
            is HubResult.Err -> result
            is HubResult.Ok -> HubResult.Ok(result.value.mapNotNull { it.toCountry() })
        }

    override suspend fun radioLanguages(): HubResult<List<Language>> =
        when (val result = hubCall { radio.listRadioLanguages() }) {
            is HubResult.Err -> result
            is HubResult.Ok -> HubResult.Ok(result.value.mapNotNull { it.toLanguage() })
        }

    override suspend fun radioTags(name: String?, offset: Int): HubResult<TagPage> =
        when (val result = hubCall { radio.listRadioTags(name = name, limit = RADIO_PAGE_SIZE, offset = offset) }) {
            is HubResult.Err -> result
            is HubResult.Ok -> HubResult.Ok(result.value.toTagPage())
        }
}

private const val SECONDS_PER_DAY = 86_400L

class KtorHubRepositoryFactory(private val client: HttpClient) : HubRepositoryFactory {
    override fun create(address: HubAddress): HubRepository = KtorHubRepository(address, client)
}
