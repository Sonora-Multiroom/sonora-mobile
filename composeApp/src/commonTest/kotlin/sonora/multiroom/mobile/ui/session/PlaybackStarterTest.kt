package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.StreamSignal
import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.InMemoryHubAddressStore
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.Room
import sonora.multiroom.mobile.domain.Route
import sonora.multiroom.mobile.domain.RouteStatus
import sonora.multiroom.mobile.domain.Source
import sonora.multiroom.mobile.domain.SourceKind
import sonora.multiroom.mobile.domain.SourceOrigin
import sonora.multiroom.mobile.domain.StartOrigin
import sonora.multiroom.mobile.domain.Station
import sonora.multiroom.mobile.domain.StartNames
import sonora.multiroom.mobile.domain.StartWhat
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.StartFailure
import sonora.multiroom.mobile.ui.TurnedOff
import sonora.multiroom.mobile.ui.rooms.FakeFactory
import sonora.multiroom.mobile.ui.rooms.unreachable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlaybackStarterTest {
    private val address = HubAddress("http://hub:8080")
    private val bedroom = Target.Room("bedroom")
    private val names = StartNames("Jazz24", "Bedroom")
    private val screen = "screen-a"
    private val otherScreen = "screen-b"

    private fun room(id: String, name: String) = Room(id, name, 50, muted = false, enabled = true, available = true)
    private fun jazz(enabled: Boolean = true) =
        Source("jazz", "Jazz24", "http://jazz.example/s", SourceOrigin.Configured, false, enabled, SourceKind.Stream)

    private fun snapshot(
        sources: List<Source> = listOf(jazz()),
        rooms: List<Room> = listOf(room("bedroom", "Bedroom"), room("kitchen", "Kitchen")),
        routes: List<Route> = emptyList(),
    ) = HubSnapshot(rooms, emptyList(), routes, sources, masterMuted = false)

    private fun route(id: String, input: String = "jazz", target: Target = bedroom, status: RouteStatus = RouteStatus.Active) =
        Route(id, input, target, status, paused = false, pauseable = false, transferable = true)

    private class Setup(
        val starter: PlaybackStarter,
        val session: HubSession,
        val factory: FakeFactory,
        val posted: MutableList<String>,
    ) {
        val repo get() = factory.last
        val attempt get() = starter.attempt.value
        val pending get() = starter.pending.value
    }

    private fun TestScope.setup(
        initial: HubSnapshot = snapshot(),
        follow: Boolean = false,
        store: InMemoryHubAddressStore = InMemoryHubAddressStore(address),
    ): Setup {
        val factory = FakeFactory { currentTime }
        if (follow) factory.onCreate = { it.followStream() }
        val session = HubSession(store, factory, backgroundScope, now = { currentTime })
        val messages = AppMessages()
        val posted = mutableListOf<String>()
        backgroundScope.launch { messages.messages.collect { posted += it } }
        runCurrent()
        factory.last.snapshotResult = { HubResult.Ok(initial) }
        session.acquire(); runCurrent()
        if (follow) {
            factory.last.send(StreamSignal.Opened)
            runCurrent()
        }
        return Setup(PlaybackStarter(backgroundScope, session, messages), session, factory, posted)
    }

    private fun PlaybackStarter.begin(what: StartWhat, target: Target, names: StartNames, owner: Any = "screen-a") =
        start(what, target, names, StartOrigin.StartPlayback, owner)

    private fun Setup.startJazz() = starter.begin(StartWhat.Source("jazz"), bedroom, names)

    /** A direct share's start; the outcome arrives in the returned deferred. */
    private fun TestScope.runJazz(s: Setup, what: StartWhat = StartWhat.Source("jazz")): CompletableDeferred<StartOutcome> {
        val outcome = CompletableDeferred<StartOutcome>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { outcome.complete(s.starter.run(what, bedroom, names)) }
        return outcome
    }

    // ---- success ------------------------------------------------------------------------------

    @Test
    fun successIsDoneWithTheSeqCapturedAtTheAnswerAndARefreshIsRequested() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Ok(route("r9"))
        val seqAtStart = s.session.startedSeq
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Starting(screen), s.attempt)
        advanceTimeBy(100); runCurrent()
        assertEquals(StartAttempt.Done(screen, route("r9"), seqAtStart), s.attempt)
        // The refresh asked for right after the answer started later than the captured seq.
        assertEquals(seqAtStart + 1, s.session.startedSeq)
        assertEquals(listOf("startSource"), s.repo.calls.map { it.name })
        assertEquals(listOf<Any>("jazz", bedroom), s.repo.calls.single().args)
    }

    @Test
    fun consumeClearsTheAttempt() = runTest {
        val s = setup()
        s.startJazz(); runCurrent()
        assertIs<StartAttempt.Done>(s.attempt)
        s.starter.consume(screen)
        assertNull(s.attempt)
    }

    @Test
    fun aSecondStartWhileOneRunsIsIgnored() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.startJazz(); runCurrent()
        s.startJazz(); runCurrent()
        advanceTimeBy(100); runCurrent()
        assertEquals(1, s.repo.calls.count { it.name == "startSource" })
    }

    // ---- refusals -----------------------------------------------------------------------------

    @Test
    fun anAdmissionRefusalNamesTheRoomFromTheLatestSnapshot() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Err(HubError.Rejected(409, null, "ROUTE_LIMIT_REACHED", "kitchen"))
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.RoomFull("Kitchen")), s.attempt)
    }

    @Test
    fun aTurnedOffRefusalNamesTheRoomAndRefreshesOnce() = runTest {
        val s = setup()
        val before = s.repo.snapshotCalls
        s.repo.startResults += HubResult.Err(HubError.Rejected(409, null, "OUTPUT_DISABLED", "bedroom"))
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.TurnedOff(TurnedOff.Room("Bedroom"))), s.attempt)
        assertEquals(before + 1, s.repo.snapshotCalls)
    }

    @Test
    fun aDetachedTurnedOffRefusalIsPostedAndRefreshes() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(409, null, "OUTPUT_DISABLED", "bedroom"))
        s.startJazz(); runCurrent()
        s.starter.detach(screen)
        val before = s.repo.snapshotCalls
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("Bedroom is turned off"), s.posted)
        assertNull(s.attempt)
        assertEquals(before + 1, s.repo.snapshotCalls)
    }

    @Test
    fun aRoomFullRefusalAsksForNoExtraRefresh() = runTest {
        val s = setup()
        val before = s.repo.snapshotCalls
        s.repo.startResults += HubResult.Err(HubError.Rejected(409, null, "ROUTE_LIMIT_REACHED", "kitchen"))
        s.startJazz(); runCurrent()
        assertEquals(before, s.repo.snapshotCalls)
    }

    @Test
    fun otherFailuresAreMappedWithoutWaiting() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Err(HubError.Rejected(422, null))
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.Other), s.attempt)
        s.starter.consume(screen)
        s.repo.startResults += HubResult.Err(HubError.Unexpected)
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.Other), s.attempt)
    }

    @Test
    fun anUnreadableSuccessIsConfirmedByTheHubStateBeforeItIsReported() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Err(HubError.Unexpected)
        s.repo.snapshotResult = { HubResult.Ok(snapshot(routes = listOf(route("r5")))) }
        s.startJazz(); runCurrent()
        assertEquals("r5", assertIs<StartAttempt.Done>(s.attempt).route.id)
    }

    // ---- 404 (research R7) --------------------------------------------------------------------

    private val notFound = HubResult.Err(HubError.Rejected(404, "urn:multiroom:error:not-found"))

    @Test
    fun a404WaitsForAFreshSnapshotThenNamesTheMissingSource() = runTest {
        val s = setup()
        s.repo.startResults += notFound
        s.repo.snapshotDelayMs = 1_000
        s.repo.snapshotResult = { HubResult.Ok(snapshot(sources = emptyList())) }
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Starting(screen), s.attempt)
        advanceTimeBy(1_001); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.NoLongerOnHub("Jazz24")), s.attempt)
    }

    @Test
    fun a404WithTheSourceTurnedOffNamesTheSource() = runTest {
        val s = setup()
        s.repo.startResults += notFound
        s.repo.snapshotResult = { HubResult.Ok(snapshot(sources = listOf(jazz(enabled = false)))) }
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.NoLongerOnHub("Jazz24")), s.attempt)
    }

    @Test
    fun a404WithTheTargetGoneNamesTheTarget() = runTest {
        val s = setup()
        s.repo.startResults += notFound
        s.repo.snapshotResult = { HubResult.Ok(snapshot(rooms = listOf(room("kitchen", "Kitchen")))) }
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.NoLongerOnHub("Bedroom")), s.attempt)
    }

    @Test
    fun a404WithEverythingStillThereIsOther() = runTest {
        val s = setup()
        s.repo.startResults += notFound
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.Other), s.attempt)
    }

    // ---- unreachable (research R8) ------------------------------------------------------------

    private val unreachableAnswer = HubResult.Err(HubError.Unreachable)

    @Test
    fun anUnreachableAnswerIsConfirmedByTheHubStateBeforeItIsReported() = runTest {
        val s = setup()
        s.repo.startResults += unreachableAnswer
        s.repo.snapshotDelayMs = 1_000
        s.repo.snapshotResult = { HubResult.Ok(snapshot(routes = listOf(route("r5")))) }
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Starting(screen), s.attempt)
        advanceTimeBy(1_001); runCurrent()
        val done = assertIs<StartAttempt.Done>(s.attempt)
        assertEquals("r5", done.route.id)
    }

    @Test
    fun severalMatchesTakeTheLastInHubOrder() = runTest {
        val s = setup()
        s.repo.startResults += unreachableAnswer
        s.repo.snapshotResult = { HubResult.Ok(snapshot(routes = listOf(route("r5"), route("r6"), route("r7", input = "other")))) }
        s.startJazz(); runCurrent()
        assertEquals("r6", assertIs<StartAttempt.Done>(s.attempt).route.id)
    }

    @Test
    fun aRouteOnAnotherTargetOrAStoppedOneDoesNotMatch() = runTest {
        val s = setup()
        s.repo.startResults += unreachableAnswer
        s.repo.snapshotResult = {
            HubResult.Ok(snapshot(routes = listOf(route("r5", target = Target.Room("kitchen")), route("r6", status = RouteStatus.Stopped))))
        }
        s.startJazz(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.HubUnreachable), s.attempt)
    }

    @Test
    fun noFreshSnapshotWithinFiveSecondsIsHubUnreachable() = runTest {
        val s = setup()
        s.repo.startResults += unreachableAnswer
        s.repo.snapshotResult = { unreachable }
        s.startJazz(); runCurrent()
        advanceTimeBy(4_900); runCurrent()
        assertEquals(StartAttempt.Starting(screen), s.attempt)
        advanceTimeBy(200); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.HubUnreachable), s.attempt)
    }

    // ---- the screen was closed (research R9) --------------------------------------------------

    @Test
    fun aDetachedFailureIsPostedOnceAndLeavesNoAttempt() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(409, null, "ROUTE_LIMIT_REACHED", "kitchen"))
        s.startJazz(); runCurrent()
        s.starter.detach(screen)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("Kitchen can't play more at once"), s.posted)
        assertNull(s.attempt)
    }

    @Test
    fun aDetachedSuccessPostsNothing() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.startJazz(); runCurrent()
        s.starter.detach(screen)
        advanceTimeBy(100); runCurrent()
        assertEquals(emptyList(), s.posted)
        assertNull(s.attempt)
    }

    @Test
    fun aDetachedRecoveryThatFindsNothingPostsTheCopy() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.repo.startResults += unreachableAnswer
        s.startJazz(); runCurrent()
        s.starter.detach(screen)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("Couldn't reach the hub"), s.posted)
    }

    // ---- links (research R8) ---------------------------------------------------------------------

    private val linkNames = StartNames(null, "Bedroom")
    private val link = "https://soundcloud.com/artist/track"
    private fun Setup.playLink() = starter.begin(StartWhat.Link(link), bedroom, linkNames)
    private fun runtimeInput(uri: String) =
        Source("link-1", "track", uri, SourceOrigin.Runtime, false, true, SourceKind.Link)

    @Test
    fun aLinkSuccessIsDone() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Ok(route("r9", input = "link-1"))
        s.playLink(); runCurrent()
        assertEquals("r9", assertIs<StartAttempt.Done>(s.attempt).route.id)
        assertEquals(listOf("playLink"), s.repo.calls.map { it.name })
        assertEquals(listOf<Any>(link, bedroom), s.repo.calls.single().args)
    }

    @Test
    fun anUnreachableLinkIsConfirmedByARuntimeInputWithTheSentAddress() = runTest {
        val s = setup()
        s.repo.startResults += unreachableAnswer
        s.repo.snapshotResult = {
            HubResult.Ok(snapshot(sources = listOf(runtimeInput("HTTPS://SoundCloud.com/artist/track")), routes = listOf(route("r5", input = "link-1"))))
        }
        s.playLink(); runCurrent()
        assertEquals("r5", assertIs<StartAttempt.Done>(s.attempt).route.id)
    }

    @Test
    fun aRuntimeInputWithAnotherAddressDoesNotMatch() = runTest {
        val s = setup()
        s.repo.startResults += unreachableAnswer
        s.repo.snapshotResult = {
            HubResult.Ok(snapshot(sources = listOf(runtimeInput("https://soundcloud.com/other/thing")), routes = listOf(route("r5", input = "link-1"))))
        }
        s.playLink(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.HubUnreachable), s.attempt)
    }

    @Test
    fun aConfiguredInputWithTheSameAddressDoesNotMatchALink() = runTest {
        val s = setup()
        s.repo.startResults += unreachableAnswer
        val configured = runtimeInput(link).copy(origin = SourceOrigin.Configured)
        s.repo.snapshotResult = { HubResult.Ok(snapshot(sources = listOf(configured), routes = listOf(route("r5", input = "link-1")))) }
        s.playLink(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.HubUnreachable), s.attempt)
    }

    @Test
    fun aLink404NamesTheTargetAfterAFreshSnapshot() = runTest {
        val s = setup()
        s.repo.startResults += notFound
        s.repo.snapshotResult = { HubResult.Ok(snapshot(rooms = listOf(room("kitchen", "Kitchen")))) }
        s.playLink(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.NoLongerOnHub("Bedroom")), s.attempt)
    }

    @Test
    fun aLinkFailureWhileDetachedIsPosted() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        s.playLink(); runCurrent()
        s.starter.detach(screen)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("Couldn't reach that link"), s.posted)
    }

    // ---- stations (MOB-009) ---------------------------------------------------------------------

    private val mango = Station("u1", "radiobrowser://u1", "MANGORADIO", "DE", "MP3", 128)
    private val stationNames = StartNames("MANGORADIO", "Bedroom")
    private fun Setup.playStation() = starter.begin(StartWhat.Station(mango), bedroom, stationNames)
    private fun stationInput(uri: String) =
        Source("link-1", "MANGORADIO", uri, SourceOrigin.Runtime, false, true, SourceKind.Link)

    @Test
    fun aStationStartSendsTheStationAddressAndNothingElse() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Ok(route("r9", input = "link-1"))
        s.playStation(); runCurrent()
        // playLink has no name, volume or join mode to send; checkLink is never involved.
        assertEquals(listOf("playLink"), s.repo.calls.map { it.name })
        assertEquals(listOf<Any>("radiobrowser://u1", bedroom), s.repo.calls.single().args)
    }

    @Test
    fun aStationAnswerIsReturnedLikeALinks() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Ok(route("r9", input = "link-1"))
        s.playStation(); runCurrent()
        assertEquals("r9", assertIs<StartAttempt.Done>(s.attempt).route.id)
    }

    @Test
    fun aLostStationAnswerIsRecoveredByARuntimeInputWithTheSameAddress() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Err(HubError.Unreachable)
        s.repo.snapshotResult = {
            HubResult.Ok(snapshot(sources = listOf(stationInput("RadioBrowser://U1")), routes = listOf(route("r5", input = "link-1"))))
        }
        s.playStation(); runCurrent()
        assertEquals("r5", assertIs<StartAttempt.Done>(s.attempt).route.id)
    }

    @Test
    fun aLostStationAnswerWithNoSuchPlaybackIsAFailureOfThatStation() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Err(HubError.Unexpected)
        s.playStation(); runCurrent()
        assertEquals(StartAttempt.Failed(screen, StartFailure.StationFailed("MANGORADIO")), s.attempt)
    }

    @Test
    fun aFailedStationStartReportsTheStation() = runTest {
        val s = setup()
        for (status in listOf(422, 502, 503)) {
            s.repo.startResults += HubResult.Err(HubError.Rejected(status, null))
            s.playStation(); runCurrent()
            assertEquals(StartAttempt.Failed(screen, StartFailure.StationFailed("MANGORADIO")), s.attempt, "$status")
            s.starter.consume(screen)
        }
    }

    @Test
    fun aDetachedFailedStationStartIsPostedToRooms() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        s.playStation(); runCurrent()
        s.starter.detach(screen)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("Couldn't start MANGORADIO"), s.posted)
    }

    // ---- Recent stations: what is handed to the tracker (MOB-009) ---------------------------------

    private class Tracked(val starter: PlaybackStarter, val tracker: RecentStationTracker)

    /** A starter that reports to a real tracker, with a clock that starts at 5,000. */
    private fun TestScope.tracked(s: Setup): Tracked {
        val tracker = RecentStationTracker(backgroundScope, s.session, sonora.multiroom.mobile.data.InMemoryRadioStore()) { 5_000L + currentTime }
        val starter = PlaybackStarter(backgroundScope, s.session, AppMessages(), tracker) { 5_000L + currentTime }
        runCurrent()
        return Tracked(starter, tracker)
    }

    @Test
    fun aStationStartIsTrackedWithTheClockAtTheMomentOfSending() = runTest {
        val s = setup()
        val t = tracked(s)
        s.repo.snapshotResult = { HubResult.Ok(snapshot(sources = listOf(stationInput("radiobrowser://u1")), routes = listOf(route("r9", input = "link-1", status = RouteStatus.Starting)))) }
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Ok(route("r9", input = "link-1"))
        t.starter.begin(StartWhat.Station(mango), bedroom, stationNames); runCurrent()
        advanceTimeBy(100); runCurrent()
        val p = t.tracker.pending.value.single()
        assertEquals(Triple("r9", mango, 5_000L), Triple(p.routeId, p.station, p.trackedAt))
    }

    @Test
    fun aRecoveredStationStartIsTrackedWithTheSameSendingTime() = runTest {
        val s = setup()
        val t = tracked(s)
        s.repo.startResults += HubResult.Err(HubError.Unreachable)
        s.repo.snapshotResult = {
            HubResult.Ok(snapshot(sources = listOf(stationInput("radiobrowser://u1")), routes = listOf(route("r5", input = "link-1"))))
        }
        t.starter.begin(StartWhat.Station(mango), bedroom, stationNames); runCurrent()
        val p = t.tracker.pending.value.single()
        assertEquals(Triple("r5", mango, 5_000L), Triple(p.routeId, p.station, p.trackedAt))
    }

    @Test
    fun aStationStartIsTrackedEvenWhenStartPlaybackWasClosed() = runTest {
        val s = setup()
        val t = tracked(s)
        s.repo.snapshotResult = { HubResult.Ok(snapshot(sources = listOf(stationInput("radiobrowser://u1")), routes = listOf(route("r9", input = "link-1", status = RouteStatus.Starting)))) }
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Ok(route("r9", input = "link-1"))
        t.starter.begin(StartWhat.Station(mango), bedroom, stationNames); runCurrent()
        t.starter.detach(screen)
        advanceTimeBy(100); runCurrent()
        assertEquals("r9", t.tracker.pending.value.single().routeId)
    }

    @Test
    fun aSourceOrLinkStartIsNeverTrackedNotEvenAStationAnotherClientStarted() = runTest {
        val s = setup()
        val t = tracked(s)
        s.repo.startResults += HubResult.Ok(route("r1"))
        t.starter.begin(StartWhat.Source("jazz"), bedroom, names); runCurrent()
        t.starter.consume(screen)
        s.repo.startResults += HubResult.Ok(route("r2", input = "link-1"))
        t.starter.begin(StartWhat.Link(link), bedroom, linkNames); runCurrent()
        t.starter.consume(screen)
        assertEquals(emptyList(), t.tracker.pending.value)
    }

    @Test
    fun aFailedStationStartIsNeverTracked() = runTest {
        val s = setup()
        val t = tracked(s)
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        t.starter.begin(StartWhat.Station(mango), bedroom, stationNames); runCurrent()
        assertEquals(emptyList(), t.tracker.pending.value)
    }

    // ---- the pending start (MOB-011) ------------------------------------------------------------

    @Test
    fun aSentStartIsPendingWithEverythingTheCardNeeds() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.starter.start(StartWhat.Source("jazz"), bedroom, names, StartOrigin.Share, screen); runCurrent()
        assertEquals(
            sonora.multiroom.mobile.domain.PendingStart(StartWhat.Source("jazz"), bedroom, names, StartOrigin.Share, address, screen),
            s.pending,
        )
    }

    @Test
    fun theAnswerGivesThePendingStartItsRouteAndTheNextReadEndsIt() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Ok(route("r9"))
        s.startJazz(); runCurrent()
        s.repo.snapshotDelayMs = 500
        val seqAtAnswer = s.session.startedSeq
        advanceTimeBy(100); runCurrent()
        assertEquals("r9", s.pending?.routeId)
        assertEquals(seqAtAnswer, s.pending?.answeredAfterSeq)
        advanceTimeBy(501); runCurrent()
        assertNull(s.pending)
    }

    @Test
    fun aStateThatAlreadyListsTheRouteEndsThePendingStartAtTheAnswer() = runTest {
        val s = setup(initial = snapshot(routes = listOf(route("r9"))))
        s.repo.startResults += HubResult.Ok(route("r9"))
        s.repo.snapshotDelayMs = 500
        s.startJazz(); runCurrent()
        assertNull(s.pending)
    }

    @Test
    fun aFailureEndsThePendingStartAtOnce() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 500
        s.repo.startResults += HubResult.Err(HubError.Rejected(409, null, "ROUTE_LIMIT_REACHED", "kitchen"))
        s.startJazz(); runCurrent()
        assertNull(s.pending)
    }

    @Test
    fun anAddressChangeDropsThePendingStartAndItsOutcome() = runTest {
        val store = InMemoryHubAddressStore(address)
        val s = setup(store = store)
        val first = s.repo
        first.startDelayMs = 100
        first.startResults += HubResult.Err(HubError.Rejected(502, null))
        s.startJazz(); runCurrent()
        store.save(HubAddress("http://other:8080")); runCurrent()
        assertNull(s.pending)
        assertNull(s.attempt)
        advanceTimeBy(100); runCurrent()
        assertNull(s.attempt)
        assertEquals(emptyList(), s.posted)
    }

    @Test
    fun aStartIsRefusedWhileOneIsPendingWhateverItsOrigin() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        val first = runJazz(s)
        runCurrent()
        s.startJazz(); runCurrent()
        assertNull(s.attempt)
        advanceTimeBy(100); runCurrent()
        assertIs<StartOutcome.Started>(first.await())
        assertEquals(1, s.repo.calls.count { it.name == "startSource" })
    }

    // ---- a direct share's start (MOB-011) -------------------------------------------------------

    @Test
    fun runSetsThePendingStartBeforeItSuspendsSoAScreenStartIsRefused() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        runJazz(s)
        // Nothing has been dispatched yet.
        assertNotNull(s.pending)
        assertEquals(StartOrigin.DirectShare, s.pending?.origin)
        assertNull(s.pending?.owner)
        s.startJazz()
        assertNull(s.attempt)
    }

    @Test
    fun runNeverWaitsForAnotherStartAndSendsNothing() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.startJazz(); runCurrent()
        val outcome = runJazz(s)
        assertEquals(StartOutcome.Busy, outcome.await())
        assertEquals(1, s.repo.calls.count { it.name == "startSource" })
    }

    @Test
    fun runReturnsTheRouteAndTheFenceAndNeverWritesAnAttempt() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Ok(route("r9"))
        val seqAtStart = s.session.startedSeq
        val outcome = runJazz(s)
        runCurrent()
        assertEquals(StartOutcome.Started(route("r9"), seqAtStart), outcome.await())
        assertNull(s.attempt)
        assertNull(s.pending)
    }

    @Test
    fun runReturnsAFailureWithoutPostingANotice() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Err(HubError.Rejected(409, null, "ROUTE_LIMIT_REACHED", "kitchen"))
        val outcome = runJazz(s)
        runCurrent()
        assertEquals(StartOutcome.Failed(StartFailure.RoomFull("Kitchen")), outcome.await())
        assertEquals(emptyList(), s.posted)
        assertNull(s.pending)
    }

    @Test
    fun runRecoversALostAnswerAsAScreenStartDoes() = runTest {
        val s = setup()
        s.repo.startResults += unreachableAnswer
        s.repo.snapshotResult = { HubResult.Ok(snapshot(routes = listOf(route("r5")))) }
        val outcome = runJazz(s)
        runCurrent()
        assertEquals("r5", assertIs<StartOutcome.Started>(outcome.await()).route.id)
    }

    @Test
    fun runIsDroppedWhenTheAddressChangesWhileItRuns() = runTest {
        val store = InMemoryHubAddressStore(address)
        val s = setup(store = store)
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        val outcome = runJazz(s)
        runCurrent()
        store.save(HubAddress("http://other:8080")); runCurrent()
        assertNull(s.pending)
        advanceTimeBy(100); runCurrent()
        assertEquals(StartOutcome.Dropped, outcome.await())
        assertEquals(emptyList(), s.posted)
    }

    @Test
    fun aRunFailureLeavesTheOpenScreensAttemptAlone() = runTest {
        val s = setup()
        s.repo.startResults += HubResult.Err(HubError.Rejected(422, null))
        s.startJazz(); runCurrent()
        val before = s.attempt
        assertIs<StartAttempt.Failed>(before)
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        runJazz(s); runCurrent()
        assertEquals(before, s.attempt)
    }

    // ---- owners (MOB-011) -----------------------------------------------------------------------

    @Test
    fun anotherScreensDetachAndConsumeChangeNothing() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        s.starter.begin(StartWhat.Source("jazz"), bedroom, names, owner = otherScreen); runCurrent()
        s.starter.detach(screen)
        assertEquals(StartAttempt.Starting(otherScreen), s.attempt)
        assertEquals(otherScreen, s.pending?.owner)
        advanceTimeBy(100); runCurrent()
        s.starter.consume(screen)
        assertEquals(StartAttempt.Failed(otherScreen, StartFailure.Other), s.attempt)
        assertEquals(emptyList(), s.posted)
    }

    @Test
    fun aDetachedStartStaysPendingButNobodyWaitsForIt() = runTest {
        val s = setup()
        s.repo.startDelayMs = 100
        s.startJazz(); runCurrent()
        s.starter.detach(screen)
        assertNull(s.attempt)
        assertNotNull(s.pending)
        assertNull(s.pending?.owner)
    }

    // ---- Following the stream (MOB-010) --------------------------------------------------------

    @Test
    fun followingAStartedPlaybackIsInTheSnapshotAfterTheReadTheStartAsksFor() = runTest {
        val s = setup(follow = true)
        s.repo.startResults += HubResult.Ok(route("r9", status = RouteStatus.Starting))
        s.repo.snapshotResult = { HubResult.Ok(snapshot(routes = listOf(route("r9", status = RouteStatus.Starting)))) }
        s.startJazz(); runCurrent()
        val state = s.session.state.value as SessionState.Connected
        assertEquals(listOf("r9"), state.snapshot?.routes?.map { it.id })
        s.session.release()
    }

    // ---- 012: a station started from the source list -----------------------------------------------

    private fun listed(origin: SourceOrigin, uri: String = "radiobrowser://U1#djfm") =
        Source("fav", "MANGO", uri, origin, false, true, SourceKind.Radio)

    private val asStation = Station("u1", "radiobrowser://u1", "MANGO", null, null, null)

    @Test
    fun aListedStationSourceIsTrackedWithoutItsLabel() = runTest {
        for (origin in listOf(SourceOrigin.Configured, SourceOrigin.Kept)) {
            val s = setup(snapshot(sources = listOf(listed(origin))))
            val t = tracked(s)
            s.repo.startDelayMs = 100
            // No later read, or the tracker would judge the entry against a hub without the route.
            s.repo.snapshotDelayMs = 60_000
            s.repo.startResults += HubResult.Ok(route("r3", input = "fav"))
            val sentAt = 5_000L + currentTime
            t.starter.begin(StartWhat.Source("fav"), bedroom, names); runCurrent()
            advanceTimeBy(100); runCurrent()
            val p = t.tracker.pending.value.single()
            assertEquals(Triple("r3", asStation, sentAt), Triple(p.routeId, p.station, p.trackedAt), origin.name)
        }
    }

    @Test
    fun aListedStationGoneBeforeTheAnswerIsStillTracked() = runTest {
        val s = setup(snapshot(sources = listOf(listed(SourceOrigin.Kept))))
        val t = tracked(s)
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Ok(route("r3", input = "fav"))
        t.starter.begin(StartWhat.Source("fav"), bedroom, names); runCurrent()
        s.repo.snapshotResult = { HubResult.Ok(snapshot(sources = emptyList())) }
        s.session.requestRefresh(); runCurrent()
        s.repo.snapshotDelayMs = 60_000
        advanceTimeBy(100); runCurrent()
        assertEquals(asStation, t.tracker.pending.value.singleOrNull()?.station)
    }

    @Test
    fun aRecoveredListedStationStartIsTracked() = runTest {
        val s = setup(snapshot(sources = listOf(listed(SourceOrigin.Kept))))
        val t = tracked(s)
        s.repo.startResults += HubResult.Err(HubError.Unreachable)
        s.repo.snapshotResult = {
            HubResult.Ok(snapshot(sources = listOf(listed(SourceOrigin.Kept)), routes = listOf(route("r5", input = "fav"))))
        }
        t.starter.begin(StartWhat.Source("fav"), bedroom, names); runCurrent()
        assertEquals("r5", t.tracker.pending.value.singleOrNull()?.routeId)
    }

    @Test
    fun aFailedListedStationStartAndAnotherKindOfSourceTrackNothing() = runTest {
        val s = setup(snapshot(sources = listOf(listed(SourceOrigin.Kept), jazz())))
        val t = tracked(s)
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        t.starter.begin(StartWhat.Source("fav"), bedroom, names); runCurrent()
        t.starter.consume(screen)
        s.repo.startResults += HubResult.Ok(route("r1"))
        t.starter.begin(StartWhat.Source("jazz"), bedroom, names); runCurrent()
        assertEquals(emptyList(), t.tracker.pending.value)
    }
}
