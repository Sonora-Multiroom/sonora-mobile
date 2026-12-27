package sonora.multiroom.mobile.ui.startplayback

import sonora.multiroom.mobile.domain.HubChange
import sonora.multiroom.mobile.data.StreamSignal
import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.InMemoryHubAddressStore
import sonora.multiroom.mobile.data.InMemoryRadioStore
import sonora.multiroom.mobile.data.encodeStation
import sonora.multiroom.mobile.domain.CannotPlay
import sonora.multiroom.mobile.domain.ConsequenceLine
import sonora.multiroom.mobile.domain.Extension
import sonora.multiroom.mobile.domain.ExtensionConnection
import sonora.multiroom.mobile.domain.ExtensionInventory
import sonora.multiroom.mobile.domain.ExtensionStatus
import sonora.multiroom.mobile.domain.Station
import sonora.multiroom.mobile.domain.Group
import sonora.multiroom.mobile.domain.TargetStatus
import sonora.multiroom.mobile.domain.Unusable
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.Room
import sonora.multiroom.mobile.domain.Route
import sonora.multiroom.mobile.domain.RouteStatus
import sonora.multiroom.mobile.domain.Source
import sonora.multiroom.mobile.domain.SourceKind
import sonora.multiroom.mobile.domain.SourceOrigin
import sonora.multiroom.mobile.domain.StartNames
import sonora.multiroom.mobile.domain.StartOrigin
import sonora.multiroom.mobile.domain.StartWhat
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.runViewModelTest
import sonora.multiroom.mobile.ui.rooms.FakeFactory
import sonora.multiroom.mobile.ui.rooms.unreachable
import sonora.multiroom.mobile.ui.session.AppMessages
import sonora.multiroom.mobile.ui.session.Connection
import sonora.multiroom.mobile.ui.session.HubSession
import sonora.multiroom.mobile.ui.session.PlaybackStarter
import sonora.multiroom.mobile.ui.session.RadioAvailability
import sonora.multiroom.mobile.ui.session.SharedDraft
import sonora.multiroom.mobile.ui.session.SharedDrafts
import sonora.multiroom.mobile.ui.session.ShareUse
import sonora.multiroom.mobile.data.InMemoryShareSelectionStore
import sonora.multiroom.mobile.ui.session.FakeShareTargetPublisher
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.shareTargetId
import sonora.multiroom.mobile.ui.session.StartAttempt
import sonora.multiroom.mobile.ui.StartFailure
import sonora.multiroom.mobile.ui.session.StationPicker
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StartPlaybackViewModelTest {
    /** The token of the screen under test; "other" stands for any other screen. */
    private val SCREEN = "screen"

    private val address = HubAddress("http://hub:8080")
    private val bedroom = Target.Room("bedroom")

    private fun room(id: String, name: String, enabled: Boolean = true) =
        Room(id, name, 50, muted = false, enabled = enabled, available = true)

    private fun source(id: String, name: String, enabled: Boolean = true) =
        Source(id, name, "http://x/$id", SourceOrigin.Configured, false, enabled, SourceKind.Stream)

    private fun snapshot(
        sources: List<Source> = listOf(source("jazz", "Jazz24"), source("news", "News")),
        rooms: List<Room> = listOf(room("bedroom", "Bedroom"), room("kitchen", "Kitchen"), room("office", "Office")),
        groups: List<Group> = listOf(Group("down", "Downstairs", listOf("kitchen", "office"), muted = false, enabled = true)),
        routes: List<Route> = emptyList(),
    ) = HubSnapshot(rooms, groups, routes, sources, masterMuted = false)

    private class Setup(
        val vm: StartPlaybackViewModel,
        val session: HubSession,
        val factory: FakeFactory,
        val starter: PlaybackStarter,
        val posted: MutableList<String>,
        val handle: SavedStateHandle,
        val picker: StationPicker,
        val availability: RadioAvailability,
        val store: InMemoryRadioStore,
        val addresses: InMemoryHubAddressStore,
        val drafts: SharedDrafts,
        val publisher: FakeShareTargetPublisher,
    ) {
        val repo get() = factory.last
        val ui get() = vm.state.value
    }

    private fun TestScope.live(
        initialTargetId: String? = null,
        fixedTarget: Target? = null,
        fixedName: String? = null,
        snapshot: HubSnapshot = snapshot(),
        handle: SavedStateHandle = SavedStateHandle(),
        visible: Boolean = true,
        radio: Boolean = false,
        store: InMemoryRadioStore = InMemoryRadioStore(),
        shared: SharedDraft? = null,
        drafts: SharedDrafts = SharedDrafts(now = { 1L }),
        shareId: Long? = shared?.let(drafts::put),
        script: (sonora.multiroom.mobile.ui.rooms.FakeRepository) -> Unit = {},
    ): Setup {
        val factory = FakeFactory { currentTime }
        val addresses = InMemoryHubAddressStore(address)
        val session = HubSession(addresses, factory, backgroundScope, now = { currentTime })
        val messages = AppMessages()
        val posted = mutableListOf<String>()
        backgroundScope.launch { messages.messages.collect { posted += it } }
        runCurrent()
        factory.last.snapshotResult = { HubResult.Ok(snapshot) }
        val starter = PlaybackStarter(backgroundScope, session, messages)
        if (radio) factory.last.extensionsResult = { HubResult.Ok(radioInventory) }
        script(factory.last)
        val availability = RadioAvailability(session, backgroundScope)
        val picker = StationPicker()
        val publisher = FakeShareTargetPublisher()
        val vm = StartPlaybackViewModel(
            initialTargetId, fixedTarget, fixedName, handle, session, starter, SCREEN, availability, picker, store,
            shareId, drafts, ShareUse(session, publisher, InMemoryShareSelectionStore(), backgroundScope),
        )
        if (visible) vm.onVisible()
        runCurrent()
        return Setup(
            vm, session, factory, starter, posted, handle, picker, availability, store, addresses, drafts, publisher,
        )
    }

    private fun Setup.refresh(snapshot: HubSnapshot) {
        repo.snapshotResult = { HubResult.Ok(snapshot) }
        session.requestRefresh()
    }

    /** Types [text] one character at a time, as a keyboard does. */
    private fun StartPlaybackViewModel.type(text: String) {
        for (i in text.indices) onLinkChange(text.substring(0, i + 1))
    }

    private fun Setup.pickJazzInBedroom() {
        vm.onSelectSource("jazz")
        vm.onSelectTarget(bedroom)
    }

    // ---- opening --------------------------------------------------------------------------------

    @Test
    fun opensWithNothingSelectedAndPlayDisabled() = runViewModelTest {
        val s = live()
        assertNull(s.ui.selectedSourceId)
        assertNull(s.ui.selectedTarget)
        assertEquals(PlayLabel.Play, s.ui.playLabel)
        assertFalse(s.ui.playEnabled)
        assertEquals(listOf("jazz", "news"), s.ui.content?.sources?.map { it.id })
        s.vm.onHidden()
    }

    @Test
    fun anInitialRoomIsPreselectedWhenSelectable() = runViewModelTest {
        val s = live(initialTargetId = "bedroom")
        assertEquals(bedroom, s.ui.selectedTarget)
        s.vm.onHidden()
    }

    @Test
    fun anInitialRoomThatIsUnselectableOrUnknownIsDropped() = runViewModelTest {
        val off = live(initialTargetId = "bedroom", snapshot = snapshot(rooms = listOf(room("bedroom", "Bedroom", enabled = false))))
        assertNull(off.ui.selectedTarget)
        off.vm.onHidden()
        val unknown = live(initialTargetId = "ghost")
        assertNull(unknown.ui.selectedTarget)
        unknown.vm.onHidden()
    }

    @Test
    fun theSessionIsHeldOnlyWhileVisible() = runViewModelTest {
        val s = live(visible = false)
        runCurrent()
        assertEquals(0, s.repo.snapshotCalls)
        s.vm.onVisible(); runCurrent()
        assertEquals(1, s.repo.snapshotCalls)
        s.vm.onHidden()
        advanceTimeBy(10_000); runCurrent()
        assertEquals(1, s.repo.snapshotCalls)
    }

    // ---- selection and the Play button ----------------------------------------------------------

    @Test
    fun aSourceAndATargetGiveThePlayLabelAndEnablePlayWhileLive() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        assertEquals(PlayLabel.PlaySource("Jazz24", "Bedroom"), s.ui.playLabel)
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun onlyOneSideSelectedKeepsThePlainLabel() = runViewModelTest {
        val s = live()
        s.vm.onSelectSource("jazz")
        assertEquals(PlayLabel.Play, s.ui.playLabel)
        assertFalse(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun anUnselectableTargetIgnoresSelection() = runViewModelTest {
        val s = live(snapshot = snapshot(rooms = listOf(room("bedroom", "Bedroom", enabled = false), room("kitchen", "Kitchen"))))
        s.vm.onSelectTarget(bedroom)
        assertNull(s.ui.selectedTarget)
        s.vm.onSelectTarget(Target.Room("ghost"))
        assertNull(s.ui.selectedTarget)
        s.vm.onHidden()
    }

    @Test
    fun anUnknownOrTurnedOffSourceCannotBeSelected() = runViewModelTest {
        val s = live(snapshot = snapshot(sources = listOf(source("off", "Off", enabled = false))))
        s.vm.onSelectSource("off")
        s.vm.onSelectSource("ghost")
        assertNull(s.ui.selectedSourceId)
        s.vm.onHidden()
    }

    @Test
    fun staleKeepsListsAndSelectionsButDisablesPlayUntilTheNextSuccess() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.repo.snapshotResult = { unreachable }
        s.session.requestRefresh(); runCurrent()
        assertIs<Connection.Unreachable>(s.ui.connection)
        assertNotNull(s.ui.content)
        assertEquals("jazz", s.ui.selectedSourceId)
        assertEquals(bedroom, s.ui.selectedTarget)
        assertFalse(s.ui.playEnabled)
        s.refresh(snapshot()); runCurrent()
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun aSelectionThatVanishesIsDeselectedAtTheNextSnapshot() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.refresh(snapshot(sources = listOf(source("news", "News")))); runCurrent()
        assertNull(s.ui.selectedSourceId)
        assertEquals(bedroom, s.ui.selectedTarget)
        s.refresh(snapshot(rooms = listOf(room("bedroom", "Bedroom", enabled = false), room("kitchen", "Kitchen")))); runCurrent()
        assertNull(s.ui.selectedTarget)
        s.vm.onHidden()
    }

    @Test
    fun aSourceTurnedOffIsDeselected() = runViewModelTest {
        val s = live()
        s.vm.onSelectSource("jazz")
        s.refresh(snapshot(sources = listOf(source("jazz", "Jazz24", enabled = false)))); runCurrent()
        assertNull(s.ui.selectedSourceId)
        s.vm.onHidden()
    }

    // ---- Play -----------------------------------------------------------------------------------

    @Test
    fun playSendsOneStartLocksTheSelectionAndShowsStarting() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.repo.startDelayMs = 200
        s.vm.onPlay(); runCurrent()
        assertEquals(1, s.repo.calls.count { it.name == "startSource" })
        assertEquals(listOf<Any>("jazz", bedroom), s.repo.calls.single { it.name == "startSource" }.args)
        assertTrue(s.ui.starting)
        assertEquals(PlayLabel.Starting, s.ui.playLabel)
        assertFalse(s.ui.playEnabled)
        s.vm.onSelectSource("news")
        s.vm.onSelectTarget(Target.Room("kitchen"))
        assertEquals("jazz", s.ui.selectedSourceId)
        assertEquals(bedroom, s.ui.selectedTarget)
        s.vm.onPlay(); runCurrent()
        assertEquals(1, s.repo.calls.count { it.name == "startSource" })
        advanceTimeBy(300); runCurrent()
        s.vm.onHidden()
    }

    @Test
    fun successExitsWithTheNewRouteTheFenceAndTheTargetName() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.repo.startResults += HubResult.Ok(Route("r9", "jazz", bedroom, RouteStatus.Starting, false, false, true))
        val seq = s.session.startedSeq
        s.vm.onPlay(); runCurrent()
        assertEquals(StartExit.Started("r9", seq, "Bedroom"), s.ui.exit)
        s.vm.consumeExit()
        assertNull(s.ui.exit)
        s.vm.onHidden()
    }

    @Test
    fun whileStartingASnapshotWithTheNewPlaybackLeavesTheListsAlone() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.repo.startDelayMs = 5_000
        val before = s.ui
        s.vm.onPlay(); runCurrent()
        s.refresh(snapshot(routes = listOf(Route("r9", "jazz", bedroom, RouteStatus.Starting, false, false, true)))); runCurrent()
        assertEquals(before.content, s.ui.content)
        assertEquals(before.consequence, s.ui.consequence)
        assertTrue(s.ui.starting)
        advanceTimeBy(6_000); runCurrent()
        s.vm.onHidden()
    }

    @Test
    fun afterSuccessTheScreenKeepsItsStateWhileItLeaves() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        val r9 = Route("r9", "jazz", bedroom, RouteStatus.Active, false, false, true)
        s.repo.startResults += HubResult.Ok(r9)
        val before = s.ui
        s.vm.onPlay(); runCurrent()
        s.vm.consumeExit()
        // The snapshot after the start holds the new playback: the closing screen must not show it.
        s.refresh(snapshot(routes = listOf(r9))); runCurrent()
        assertTrue(s.ui.starting)
        assertEquals(PlayLabel.Starting, s.ui.playLabel)
        assertFalse(s.ui.playEnabled)
        assertEquals(before.content, s.ui.content)
        assertEquals(before.consequence, s.ui.consequence)
        assertEquals("jazz", s.ui.selectedSourceId)
        assertEquals(bedroom, s.ui.selectedTarget)
        s.vm.onHidden()
    }

    @Test
    fun aFailureKeepsTheSelectionsAndShowsTheCopy() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.repo.startResults += HubResult.Err(HubError.Rejected(409, null, "ROUTE_LIMIT_REACHED", "kitchen"))
        s.vm.onPlay(); runCurrent()
        assertFalse(s.ui.starting)
        assertEquals("Kitchen can't play more at once", s.ui.message)
        assertEquals("jazz", s.ui.selectedSourceId)
        assertEquals(bedroom, s.ui.selectedTarget)
        assertNull(s.ui.exit)
        s.vm.consumeMessage()
        assertNull(s.ui.message)
        s.vm.onHidden()
    }

    @Test
    fun playWithoutBothSelectionsOrWhileStaleSendsNothing() = runViewModelTest {
        val s = live()
        s.vm.onPlay(); runCurrent()
        s.vm.onSelectSource("jazz")
        s.vm.onPlay(); runCurrent()
        s.vm.onSelectTarget(bedroom)
        s.repo.snapshotResult = { unreachable }
        s.session.requestRefresh(); runCurrent()
        s.vm.onPlay(); runCurrent()
        assertEquals(0, s.repo.calls.count { it.name == "startSource" })
        s.vm.onHidden()
    }

    // ---- closing --------------------------------------------------------------------------------

    @Test
    fun closeExitsAndDetachesSoALateFailureReachesRooms() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(422, null))
        s.vm.onPlay(); runCurrent()
        s.vm.onClose()
        assertEquals(StartExit.Closed, s.ui.exit)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("Couldn't start playback"), s.posted)
        s.vm.onHidden()
    }

    @Test
    fun closingAScreenDoesNotDetachAnotherScreensStart() = runViewModelTest {
        val s = live()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(422, null))
        s.starter.start(StartWhat.Source("jazz"), bedroom, StartNames("Jazz24", "Bedroom"), StartOrigin.StartPlayback, "other")
        runCurrent()
        s.vm.onClose()
        advanceTimeBy(100); runCurrent()
        assertEquals(StartAttempt.Failed("other", StartFailure.Other), s.starter.attempt.value)
        assertEquals(emptyList(), s.posted)
        s.vm.onHidden()
    }

    @Test
    fun systemBackSendsALateFailureToRoomsAndNotToTheClosingScreen() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(422, null))
        s.vm.onPlay(); runCurrent()
        // AppNavigation detaches the entry at once; the view model is cleared only after the animation.
        s.starter.detach(SCREEN)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("Couldn't start playback"), s.posted)
        assertNull(s.ui.message)
        s.vm.onHidden()
    }

    // ---- opened by a share (MOB-011) ------------------------------------------------------------

    private fun draft(
        link: String = "https://soundcloud.com/forss/flickermood",
        target: Target? = null,
        message: String? = null,
        exitOnClose: Boolean = false,
    ) = SharedDraft(link, target, message, exitOnClose)

    private val playingInBedroom = Route("r1", "news", Target.Room("bedroom"), RouteStatus.Active, false, false, true)

    @Test
    fun aSharedLinkIsInTheFieldWithNoSourceAndNoTarget() = runViewModelTest {
        val s = live(shared = draft())
        assertEquals("https://soundcloud.com/forss/flickermood", s.ui.linkText)
        assertNull(s.ui.selectedSourceId)
        assertNull(s.ui.selectedTarget)
        assertNull(s.ui.message)
        assertFalse(s.ui.linkMessageShown)
        s.vm.onHidden()
    }

    @Test
    fun aSharedBusyTargetIsSelectedAndSaysWhatWillStop() = runViewModelTest {
        val s = live(shared = draft(target = bedroom), snapshot = snapshot(routes = listOf(playingInBedroom)))
        assertEquals(bedroom, s.ui.selectedTarget)
        assertIs<ConsequenceLine.WillStop>(s.ui.consequence?.line)
        assertEquals(PlayLabel.PlayLink("Bedroom"), s.ui.playLabel)
        assertTrue(s.ui.playEnabled)
        assertTrue(s.repo.calls.none { it.name == "playLink" })
        s.vm.onHidden()
    }

    @Test
    fun playOnAScreenAShareOpenedCountsAsAUseOfTheTarget() = runViewModelTest {
        val s = live(shared = draft(target = bedroom))
        assertEquals(emptyList(), s.publisher.used)
        s.vm.onPlay(); runCurrent()
        assertEquals(listOf(shareTargetId(hubKeyOf(address), ShareTargetKey(bedroom))), s.publisher.used)
        s.vm.onHidden()
    }

    @Test
    fun playOnAScreenOpenedInTheAppCountsAsNoUse() = runViewModelTest {
        val s = live(initialTargetId = "bedroom")
        s.vm.onLinkPasted("https://x.org/a.mp3")
        s.vm.onPlay(); runCurrent()
        assertTrue(s.repo.calls.any { it.name == "playLink" })
        assertEquals(emptyList(), s.publisher.used)
        s.vm.onHidden()
    }

    @Test
    fun aSharedLinkThatAlreadyPlaysThereSaysWhatWillStopAsAPastedOneDoes() = runViewModelTest {
        val link = "https://soundcloud.com/forss/flickermood"
        val input = Source("shared", "Flickermood", link, SourceOrigin.Runtime, true, true, SourceKind.Link)
        val base = snapshot(routes = listOf(playingInBedroom.copy(inputId = "shared")))
        val s = live(shared = draft(target = bedroom), snapshot = base.copy(sources = base.sources + input))
        assertIs<ConsequenceLine.WillStop>(s.ui.consequence?.line)
        assertTrue(s.repo.calls.none { it.name == "playLink" })
        s.vm.onHidden()
    }

    @Test
    fun choosingWhatAlreadyPlaysInTheSharedTargetOffersNoStart() = runViewModelTest {
        val s = live(shared = draft(target = bedroom), snapshot = snapshot(routes = listOf(playingInBedroom)))
        s.vm.onSelectSource("news"); runCurrent()
        assertIs<ConsequenceLine.AlreadyPlaying>(s.ui.consequence?.line)
        assertFalse(s.ui.playEnabled)
        assertTrue(s.repo.calls.none { it.name == "startSource" })
        s.vm.onHidden()
    }

    @Test
    fun aSharedMessageShowsAsAStartFailureDoes() = runViewModelTest {
        val s = live(shared = draft(target = bedroom, message = "Couldn't reach that link"))
        assertEquals("Couldn't reach that link", s.ui.message)
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun aSharedTextThatIsNoAddressSaysSo() = runViewModelTest {
        val s = live(shared = draft(link = "plain words"))
        assertEquals("plain words", s.ui.linkText)
        assertTrue(s.ui.linkMessageShown)
        s.vm.onHidden()
    }

    @Test
    fun theSharedDraftSurvivesANewViewModelOnTheSameSavedState() = runViewModelTest {
        val handle = SavedStateHandle()
        val drafts = SharedDrafts(now = { 1L })
        val id = drafts.put(draft(target = bedroom, message = "Couldn't reach that link", exitOnClose = true))
        live(handle = handle, drafts = drafts, shareId = id).vm.onHidden()
        // Process death: the drafts are gone, the saved state is not.
        val fresh = SharedDrafts(now = { 100L })
        val again = live(handle = handle, drafts = fresh, shareId = id)
        assertEquals("https://soundcloud.com/forss/flickermood", again.ui.linkText)
        assertEquals(bedroom, again.ui.selectedTarget)
        assertEquals("Couldn't reach that link", again.ui.message)
        assertTrue(fresh.exitsOnClose(id))
        again.vm.onHidden()
    }

    @Test
    fun theDraftIsTakenOnce() = runViewModelTest {
        val drafts = SharedDrafts(now = { 1L })
        val id = drafts.put(draft())
        live(drafts = drafts, shareId = id).vm.onHidden()
        assertNull(drafts.take(id))
    }

    @Test
    fun theMessageDoesNotComeBackOnceTheUserChangedSomething() = runViewModelTest {
        val changes: List<Pair<String, Setup.() -> Unit>> = listOf(
            "link" to { vm.onLinkChange("https://youtu.be/other") },
            "source" to { vm.onSelectSource("jazz") },
            "target" to { vm.onSelectTarget(Target.Room("kitchen")) },
            "play" to { vm.onPlay() },
        )
        for ((what, change) in changes) {
            val handle = SavedStateHandle()
            val first = live(handle = handle, shared = draft(target = bedroom, message = "Couldn't reach that link"))
            first.repo.startDelayMs = 100
            first.change()
            runCurrent()
            first.vm.onHidden()
            val again = live(handle = handle, shareId = 1L)
            assertNull(again.ui.message, what)
            again.vm.onHidden()
        }
    }

    @Test
    fun leavingTheLinkAsItIsKeepsTheMessageForARestore() = runViewModelTest {
        val handle = SavedStateHandle()
        val first = live(handle = handle, shared = draft(target = bedroom, message = "Couldn't reach that link"))
        first.vm.onLinkFocusLost()
        first.vm.onHidden()
        val again = live(handle = handle, shareId = 1L)
        assertEquals("Couldn't reach that link", again.ui.message)
        again.vm.onHidden()
    }

    @Test
    fun closeOnAShareThatStartedTheAppLeavesTheApp() = runViewModelTest {
        val s = live(shared = draft(exitOnClose = true))
        s.vm.onClose()
        assertEquals(StartExit.ExitApp, s.ui.exit)
        s.vm.onHidden()
    }

    @Test
    fun closeOnAShareIntoTheRunningAppJustCloses() = runViewModelTest {
        val s = live(shared = draft(exitOnClose = false))
        s.vm.onClose()
        assertEquals(StartExit.Closed, s.ui.exit)
        s.vm.onHidden()
    }

    @Test
    fun aStartFromAShareSaysItCameFromAShare() = runViewModelTest {
        val shared = live(shared = draft(target = bedroom))
        shared.repo.startDelayMs = 100
        shared.vm.onPlay(); runCurrent()
        assertEquals(StartOrigin.Share, shared.starter.pending.value?.origin)
        shared.vm.onHidden()

        val opened = live()
        opened.pickJazzInBedroom()
        opened.repo.startDelayMs = 100
        opened.vm.onPlay(); runCurrent()
        assertEquals(StartOrigin.StartPlayback, opened.starter.pending.value?.origin)
        opened.vm.onHidden()
    }

    // ---- while another start is pending (MOB-011) -----------------------------------------------

    private fun Setup.startElsewhere(what: StartWhat, target: Target, names: StartNames) {
        starter.start(what, target, names, StartOrigin.StartPlayback, "other")
    }

    @Test
    fun anotherPendingStartIsShownLockedWithWhatAndWhere() = runViewModelTest {
        val s = live()
        s.repo.startDelayMs = 100
        s.startElsewhere(StartWhat.Link("https://youtu.be/abc"), bedroom, StartNames(null, "Bedroom"))
        runCurrent()
        assertEquals("Starting link in Bedroom…", s.ui.otherStart?.line)
        assertEquals("https://youtu.be/abc", s.ui.shownLinkText)
        assertEquals(bedroom, s.ui.shownTarget)
        assertNull(s.ui.shownSourceId)
        assertTrue(s.ui.locked)
        assertFalse(s.ui.playEnabled)
        assertEquals(PlayLabel.Starting, s.ui.playLabel)
        assertNull(s.ui.consequence)
        s.vm.onLinkChange("https://x.org/mine")
        s.vm.onSelectSource("jazz")
        s.vm.onSelectTarget(Target.Room("kitchen"))
        assertEquals("", s.ui.linkText)
        assertNull(s.ui.selectedSourceId)
        assertNull(s.ui.selectedTarget)
        advanceTimeBy(100); runCurrent()
        s.vm.onHidden()
    }

    @Test
    fun aPendingSourceStartNamesTheSource() = runViewModelTest {
        val s = live()
        s.repo.startDelayMs = 100
        s.startElsewhere(StartWhat.Source("jazz"), bedroom, StartNames("Jazz24", "Bedroom"))
        runCurrent()
        assertEquals("Starting Jazz24 in Bedroom…", s.ui.otherStart?.line)
        assertEquals("jazz", s.ui.shownSourceId)
        advanceTimeBy(100); runCurrent()
        s.vm.onHidden()
    }

    @Test
    fun theScreensOwnDraftComesBackUnlockedAndTheOtherOutcomeIsNotConsumed() = runViewModelTest {
        val s = live()
        s.vm.onSelectSource("news")
        s.vm.onSelectTarget(Target.Room("kitchen"))
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(422, null))
        s.startElsewhere(StartWhat.Source("jazz"), bedroom, StartNames("Jazz24", "Bedroom"))
        runCurrent()
        assertEquals("jazz", s.ui.shownSourceId)
        advanceTimeBy(100); runCurrent()
        assertNull(s.ui.otherStart)
        assertFalse(s.ui.locked)
        assertEquals("news", s.ui.shownSourceId)
        assertEquals(Target.Room("kitchen"), s.ui.shownTarget)
        assertTrue(s.ui.playEnabled)
        assertNull(s.ui.message)
        assertEquals(StartAttempt.Failed("other", StartFailure.Other), s.starter.attempt.value)
        s.vm.onHidden()
    }

    @Test
    fun aScreenOpenedWhileAStartIsPendingStillListsWhatTheHubHas() = runViewModelTest {
        val s = live(visible = false)
        s.repo.startDelayMs = 10_000
        s.session.acquire(); runCurrent()
        s.startElsewhere(StartWhat.Link("https://youtu.be/abc"), bedroom, StartNames(null, "Bedroom"))
        runCurrent()
        s.vm.onVisible()
        s.refresh(snapshot(sources = listOf(source("fresh", "Fresh"))))
        runCurrent()
        assertEquals(listOf("fresh"), s.ui.content?.sources?.map { it.id })
        advanceTimeBy(10_000); runCurrent()
        s.vm.onHidden()
        s.session.release()
    }

    @Test
    fun theScreensOwnStartHasNoPendingLine() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom()
        s.repo.startDelayMs = 100
        s.vm.onPlay(); runCurrent()
        assertNull(s.ui.otherStart)
        assertTrue(s.ui.locked)
        advanceTimeBy(100); runCurrent()
        s.vm.onHidden()
    }

    // ---- saved state ----------------------------------------------------------------------------

    @Test
    fun selectionsAreRestoredFromTheSavedState() = runViewModelTest {
        val handle = SavedStateHandle()
        val first = live(handle = handle)
        first.vm.onSelectSource("news")
        first.vm.onSelectTarget(Target.Group("down"))
        first.vm.onHidden()

        val restored = live(initialTargetId = "bedroom", handle = handle)
        assertEquals("news", restored.ui.selectedSourceId)
        assertEquals(Target.Group("down"), restored.ui.selectedTarget)
        restored.vm.onHidden()
    }

    // ---- consequence (US2) -----------------------------------------------------------------------

    private val busyBedroom = snapshot(routes = listOf(Route("r1", "news", bedroom, RouteStatus.Active, false, false, true)))

    @Test
    fun theConsequenceIsNullUntilASourceAndATargetAreSelected() = runViewModelTest {
        val s = live(snapshot = busyBedroom)
        assertNull(s.ui.consequence)
        s.vm.onSelectSource("jazz")
        assertNull(s.ui.consequence)
        s.vm.onSelectTarget(bedroom)
        assertEquals("News", (s.ui.consequence?.line as ConsequenceLine.WillStop).items.single().source)
        s.vm.onHidden()
    }

    @Test
    fun theConsequenceFollowsTheNextSnapshot() = runViewModelTest {
        val s = live(snapshot = busyBedroom)
        s.pickJazzInBedroom()
        assertIs<ConsequenceLine.WillStop>(s.ui.consequence?.line)
        s.refresh(snapshot()); runCurrent()
        assertNull(s.ui.consequence?.line)
        s.vm.onHidden()
    }

    @Test
    fun theConsequenceStaysVisibleWhilePlayIsDisabledByAStaleConnection() = runViewModelTest {
        val s = live(snapshot = busyBedroom)
        s.pickJazzInBedroom()
        s.repo.snapshotResult = { unreachable }
        s.session.requestRefresh(); runCurrent()
        assertFalse(s.ui.playEnabled)
        assertIs<ConsequenceLine.WillStop>(s.ui.consequence?.line)
        s.vm.onHidden()
    }

    // ---- links (US3) ---------------------------------------------------------------------------------

    @Test
    fun typingALinkDeselectsTheSourceAndPickingASourceClearsTheLink() = runViewModelTest {
        val s = live()
        s.vm.onSelectSource("jazz")
        s.vm.onLinkChange("soundcloud.com/a")
        assertNull(s.ui.selectedSourceId)
        assertEquals("soundcloud.com/a", s.ui.linkText)
        s.vm.onSelectSource("news")
        assertEquals("", s.ui.linkText)
        assertEquals("news", s.ui.selectedSourceId)
        s.vm.onHidden()
    }

    @Test
    fun anEmptiedLinkKeepsTheSourceSelectionClear() = runViewModelTest {
        val s = live()
        s.vm.onSelectSource("jazz")
        s.vm.onLinkChange("x")
        s.vm.onLinkChange("")
        assertNull(s.ui.selectedSourceId)
        s.vm.onHidden()
    }

    @Test
    fun invalidTextWhileTypingShowsNoMessageAndKeepsPlayDisabled() = runViewModelTest {
        val s = live()
        s.vm.onSelectTarget(bedroom)
        for (text in listOf("h", "h.", "h..")) s.vm.onLinkChange(text)
        assertFalse(s.ui.linkMessageShown)
        assertFalse(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun pasteFocusLossAndDoneShowTheMessageForInvalidText() = runViewModelTest {
        val s = live()
        s.vm.type("a..")
        assertFalse(s.ui.linkMessageShown)
        s.vm.onLinkFocusLost()
        assertTrue(s.ui.linkMessageShown)

        val d = live()
        d.vm.type("a..")
        d.vm.onLinkDone()
        assertTrue(d.ui.linkMessageShown)

        val p = live()
        p.vm.onLinkPasted("not a link at all")
        assertTrue(p.ui.linkMessageShown)
        assertEquals("not a link at all", p.ui.linkText)
        s.vm.onHidden(); d.vm.onHidden(); p.vm.onHidden()
    }

    @Test
    fun aValueChangeInsertingMoreThanOneCharacterIsAPaste() = runViewModelTest {
        val s = live()
        s.vm.onLinkChange("not a link at all")
        assertTrue(s.ui.linkMessageShown)
        s.vm.onHidden()
    }

    @Test
    fun theMessageClearsAsSoonAsTheTextIsValidOrEmpty() = runViewModelTest {
        val s = live()
        s.vm.onLinkPasted("a b")
        assertTrue(s.ui.linkMessageShown)
        s.vm.onLinkChange("ab")
        assertFalse(s.ui.linkMessageShown)
        s.vm.onLinkPasted("a b")
        s.vm.onLinkChange("")
        assertFalse(s.ui.linkMessageShown)
        s.vm.onHidden()
    }

    @Test
    fun aValidLinkAndATargetGiveThePlayLinkLabel() = runViewModelTest {
        val s = live()
        s.vm.onLinkChange("soundcloud.com/a/b")
        s.vm.onSelectTarget(bedroom)
        assertEquals(PlayLabel.PlayLink("Bedroom"), s.ui.playLabel)
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun playSendsTheNormalisedLinkAndStaysStartingUntilTheAnswer() = runViewModelTest {
        val s = live()
        s.vm.onLinkChange("  soundcloud.com/a/b ")
        s.vm.onSelectTarget(bedroom)
        s.repo.startDelayMs = 20_000
        s.repo.startResults += HubResult.Ok(Route("r9", "link-1", bedroom, RouteStatus.Starting, false, false, true))
        s.vm.onPlay(); runCurrent()
        assertEquals(listOf<Any>("https://soundcloud.com/a/b", bedroom), s.repo.calls.single { it.name == "playLink" }.args)
        advanceTimeBy(5_000); runCurrent()
        assertTrue(s.ui.starting)
        assertEquals(PlayLabel.Starting, s.ui.playLabel)
        advanceTimeBy(15_001); runCurrent()
        assertIs<StartExit.Started>(s.ui.exit)
        s.vm.onHidden()
    }

    @Test
    fun aLinkFailureKeepsTheLinkAndTheTargetAndShowsTheCopy() = runViewModelTest {
        val s = live()
        s.vm.onLinkChange("soundcloud.com/a/b")
        s.vm.onSelectTarget(bedroom)
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        s.vm.onPlay(); runCurrent()
        assertEquals("Couldn't reach that link", s.ui.message)
        assertEquals("soundcloud.com/a/b", s.ui.linkText)
        assertEquals(bedroom, s.ui.selectedTarget)
        assertFalse(s.ui.starting)
        s.vm.onHidden()
    }

    @Test
    fun theLinkConsequenceAlwaysReplaces() = runViewModelTest {
        val s = live(snapshot = busyBedroom)
        s.vm.onLinkChange("soundcloud.com/a/b")
        s.vm.onSelectTarget(bedroom)
        assertIs<ConsequenceLine.WillStop>(s.ui.consequence?.line)
        s.vm.onHidden()
    }

    @Test
    fun theLinkTextIsRestoredFromTheSavedState() = runViewModelTest {
        val handle = SavedStateHandle()
        val first = live(handle = handle)
        first.vm.onLinkChange("soundcloud.com/a/b")
        first.vm.onHidden()
        val restored = live(handle = handle)
        assertEquals("soundcloud.com/a/b", restored.ui.linkText)
        restored.vm.onHidden()
    }

    // ---- Change source: a fixed target (MOB-008) ----------------------------------------------------

    private val kitchen = Target.Room("kitchen")
    private val downstairs = Target.Group("down")
    private val kitchenJazz = Route("r1", "jazz", kitchen, RouteStatus.Active, false, false, true)

    private fun TestScope.fixed(
        target: Target = kitchen,
        name: String? = "Kitchen",
        snapshot: HubSnapshot = snapshot(),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = live(fixedTarget = target, fixedName = name, snapshot = snapshot, handle = handle)

    @Test
    fun fixedModeIsOnBeforeTheFirstSnapshotAndSelectsOnlyTheFixedTarget() = runViewModelTest {
        val s = live(fixedTarget = kitchen, fixedName = "Kitchen", visible = false)
        assertTrue(s.ui.changeSource)
        assertNull(s.ui.fixed)
        s.vm.onVisible(); runCurrent()
        assertEquals(kitchen, s.ui.selectedTarget)
        assertEquals("Kitchen", s.ui.fixed?.name)
        assertNull(s.ui.selectedSourceId)
        assertFalse(s.ui.playEnabled)
        assertFalse(live().ui.changeSource)
        s.vm.onHidden()
    }

    @Test
    fun anotherTargetCannotBeSelectedInFixedMode() = runViewModelTest {
        val s = fixed()
        s.vm.onSelectTarget(bedroom)
        s.vm.onSelectTarget(downstairs)
        assertEquals(kitchen, s.ui.selectedTarget)
        s.vm.onHidden()
    }

    @Test
    fun aSavedTargetKeyDoesNotOverrideTheFixedTarget() = runViewModelTest {
        val handle = SavedStateHandle(mapOf("target" to "room:bedroom"))
        val s = fixed(handle = handle)
        assertEquals(kitchen, s.ui.selectedTarget)
        s.vm.onHidden()
    }

    @Test
    fun pickingASourceOnABusyRoomWarnsAndEnablesPlayWithTheCardsName() = runViewModelTest {
        val s = fixed(snapshot = snapshot(routes = listOf(kitchenJazz)))
        s.vm.onSelectSource("news")
        assertIs<ConsequenceLine.WillStop>(s.ui.consequence?.line)
        assertTrue(s.ui.playEnabled)
        assertEquals(PlayLabel.PlaySource("News", "Kitchen"), s.ui.playLabel)
        s.vm.onHidden()
    }

    @Test
    fun aRoomTurnedOffDisablesPlayAndComesBackWithTheSameSource() = runViewModelTest {
        val s = fixed()
        s.vm.onSelectSource("news")
        s.refresh(snapshot(rooms = listOf(room("kitchen", "Kitchen", enabled = false), room("office", "Office")))); runCurrent()
        assertEquals(Unusable.TurnedOff, s.ui.fixed?.unusable)
        assertNull(s.ui.consequence)
        assertFalse(s.ui.playEnabled)
        s.refresh(snapshot()); runCurrent()
        assertNull(s.ui.fixed?.unusable)
        assertEquals("news", s.ui.selectedSourceId)
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun aRemovedRoomKeepsTheCardWithItsLastKnownNameAndDisablesPlay() = runViewModelTest {
        val s = fixed()
        s.vm.onSelectSource("news")
        s.refresh(snapshot(rooms = listOf(room("office", "Office")))); runCurrent()
        assertEquals(Unusable.Removed, s.ui.fixed?.unusable)
        assertEquals(TargetStatus.Removed, s.ui.fixed?.status)
        assertEquals("Kitchen", s.ui.fixed?.name)
        assertFalse(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun theLastKnownNameSurvivesARestoreWithoutTheNameArgument() = runViewModelTest {
        val handle = SavedStateHandle()
        val first = fixed(handle = handle)
        first.vm.onHidden()
        val restored = live(
            fixedTarget = kitchen, fixedName = null, handle = handle,
            snapshot = snapshot(rooms = listOf(room("office", "Office"))),
        )
        assertEquals("Kitchen", restored.ui.fixed?.name)
        restored.vm.onHidden()
    }

    @Test
    fun aFixedStartSendsToTheFixedTargetAndExitsStarted() = runViewModelTest {
        val s = fixed()
        s.vm.onSelectSource("jazz")
        s.repo.startResults += HubResult.Ok(Route("r9", "jazz", kitchen, RouteStatus.Starting, false, false, true))
        val seq = s.session.startedSeq
        s.vm.onPlay(); runCurrent()
        assertEquals(listOf<Any>("jazz", kitchen), s.repo.calls.single { it.name == "startSource" }.args)
        assertEquals(StartExit.Started("r9", seq, "Kitchen"), s.ui.exit)
        s.vm.onHidden()
    }

    @Test
    fun aGroupPlayingOnFewerRoomsKeepsTheGroupAndNamesWhatWontPlay() = runViewModelTest {
        val groupRoute = Route("r1", "jazz", downstairs, RouteStatus.Active, false, false, true, outputs = listOf("kitchen"))
        val s = fixed(
            target = downstairs, name = "Downstairs",
            snapshot = snapshot(
                rooms = listOf(room("kitchen", "Kitchen"), room("office", "Office", enabled = false)),
                routes = listOf(groupRoute),
            ),
        )
        s.vm.onSelectSource("news")
        assertEquals(downstairs, s.ui.selectedTarget)
        val line = s.ui.consequence?.line as ConsequenceLine.WillStop
        assertEquals("Jazz24", line.items.single().source)
        assertEquals(listOf("Office"), s.ui.consequence?.wontPlay?.turnedOff)
        s.repo.startResults += HubResult.Ok(Route("r9", "news", downstairs, RouteStatus.Starting, false, false, true))
        s.vm.onPlay(); runCurrent()
        assertEquals(listOf<Any>("news", downstairs), s.repo.calls.single { it.name == "startSource" }.args)
        s.vm.onHidden()
    }

    // ---- "already playing" blocks Play (MOB-008) ---------------------------------------------------

    @Test
    fun theSourceAlreadyPlayingOnTheSelectedRoomDisablesPlayAndSendsNothing() = runViewModelTest {
        val s = live(snapshot = snapshot(routes = listOf(kitchenJazz)))
        s.vm.onSelectSource("jazz")
        s.vm.onSelectTarget(kitchen)
        assertIs<ConsequenceLine.AlreadyPlaying>(s.ui.consequence?.line)
        assertFalse(s.ui.playEnabled)
        s.vm.onPlay(); runCurrent()
        assertEquals(0, s.repo.calls.count { it.name == "startSource" })
        s.vm.onSelectSource("news")
        assertTrue(s.ui.playEnabled)
        s.vm.onSelectSource("jazz")
        s.vm.onSelectTarget(bedroom)
        assertTrue(s.ui.playEnabled)
        s.vm.onSelectTarget(kitchen)
        s.vm.onLinkChange("soundcloud.com/a/b")
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun aSourcePlayingOnAGroupContainingTheRoomStillWillStopAndPlays() = runViewModelTest {
        val viaGroup = Route("r1", "jazz", downstairs, RouteStatus.Active, false, false, true)
        val s = live(snapshot = snapshot(routes = listOf(viaGroup)))
        s.vm.onSelectSource("jazz")
        s.vm.onSelectTarget(kitchen)
        assertIs<ConsequenceLine.WillStop>(s.ui.consequence?.line)
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun alreadyPlayingAlsoBlocksPlayInFixedModeForRoomsAndGroups() = runViewModelTest {
        val room = fixed(snapshot = snapshot(routes = listOf(kitchenJazz)))
        room.vm.onSelectSource("jazz")
        assertIs<ConsequenceLine.AlreadyPlaying>(room.ui.consequence?.line)
        assertFalse(room.ui.playEnabled)
        room.vm.onHidden()

        val groupRoute = Route("r2", "jazz", downstairs, RouteStatus.Active, false, false, true)
        val group = fixed(target = downstairs, name = "Downstairs", snapshot = snapshot(routes = listOf(groupRoute)))
        group.vm.onSelectSource("jazz")
        assertIs<ConsequenceLine.AlreadyPlaying>(group.ui.consequence?.line)
        assertFalse(group.ui.playEnabled)
        group.vm.onHidden()
    }

    // ---- A radio station (MOB-009) ---------------------------------------------------------------

    private val radioInventory = ExtensionInventory(
        true,
        listOf(Extension("radio", "Radio", ExtensionStatus.Active, ExtensionConnection.Connected)),
    )
    private val mango = Station("u1", "radiobrowser://u1", "MANGORADIO", "DE", "MP3", 128)

    private fun stationInput(id: String = "link-1", uri: String = mango.uri) =
        Source(id, "MANGORADIO", uri, SourceOrigin.Runtime, false, true, SourceKind.Link)

    @Test
    fun theRadioSectionExistsOnlyWhileRadioIsOffered() = runViewModelTest {
        val without = live()
        assertNull(without.ui.radio)
        without.vm.onHidden()
        val with = live(radio = true)
        assertNotNull(with.ui.radio)
        assertNull(with.ui.radio?.found)
        with.vm.onHidden()
    }

    @Test
    fun whileTheAnswerIsUnknownThereIsNoRadioSection() = runViewModelTest {
        val s = live(radio = true, script = { it.extensionsDelayMs = 1_000 })
        assertNull(s.ui.radio)
        advanceTimeBy(1_000); runCurrent()
        assertNotNull(s.ui.radio)
        s.vm.onHidden()
    }

    @Test
    fun aHubWithoutRadioShowsNothingOfIt() = runViewModelTest {
        val s = live(radio = false)
        assertNull(s.ui.radio)
        assertNull(s.ui.selectedStation)
        s.vm.onHidden()
    }

    @Test
    fun aPickedStationBecomesTheSelectionAndIsConsumed() = runViewModelTest {
        val s = live(radio = true)
        s.picker.pick(mango); runCurrent()
        assertEquals(mango, s.ui.selectedStation)
        assertNull(s.picker.picked.value)
        assertEquals(mango.uuid, s.ui.radio?.selectedUuid)
        assertEquals(mango, s.ui.radio?.found)
        s.vm.onHidden()
    }

    @Test
    fun aStationAndASourceExcludeEachOther() = runViewModelTest {
        val s = live(radio = true)
        s.vm.onSelectSource("jazz")
        s.picker.pick(mango); runCurrent()
        assertNull(s.ui.selectedSourceId)
        assertEquals(mango, s.ui.selectedStation)
        s.vm.onSelectSource("news")
        assertNull(s.ui.selectedStation)
        assertEquals("news", s.ui.selectedSourceId)
        s.vm.onHidden()
    }

    @Test
    fun aStationAndALinkExcludeEachOther() = runViewModelTest {
        val s = live(radio = true)
        s.vm.type("https://x.y/a")
        s.picker.pick(mango); runCurrent()
        assertEquals("", s.ui.linkText)
        assertEquals(mango, s.ui.selectedStation)
        s.vm.onLinkChange("h")
        assertNull(s.ui.selectedStation)
        s.vm.onHidden()
    }

    @Test
    fun theStationNamesThePlayButton() = runViewModelTest {
        val s = live(radio = true)
        s.picker.pick(mango); runCurrent()
        assertEquals(PlayLabel.Play, s.ui.playLabel)
        assertFalse(s.ui.playEnabled)
        s.vm.onSelectTarget(bedroom)
        assertEquals(PlayLabel.PlaySource("MANGORADIO", "Bedroom"), s.ui.playLabel)
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun aStationWithoutANameIsCalledUnnamed() = runViewModelTest {
        val s = live(radio = true)
        s.picker.pick(mango.copy(name = null)); runCurrent()
        s.vm.onSelectTarget(bedroom)
        assertEquals(PlayLabel.PlaySource("Unnamed station", "Bedroom"), s.ui.playLabel)
        s.vm.onHidden()
    }

    @Test
    fun playStartsTheStationOnTheChosenTarget() = runViewModelTest {
        val s = live(radio = true)
        s.picker.pick(mango); runCurrent()
        s.vm.onSelectTarget(bedroom)
        s.vm.onPlay(); runCurrent()
        assertEquals(listOf<Any>("radiobrowser://u1", bedroom), s.repo.calls.single { it.name == "playLink" }.args)
        s.vm.onHidden()
    }

    @Test
    fun aFailedStationStartKeepsTheStationAndTheTargetAndShowsTheSnackbarText() = runViewModelTest {
        val s = live(radio = true)
        s.picker.pick(mango); runCurrent()
        s.vm.onSelectTarget(bedroom)
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        s.vm.onPlay(); runCurrent()
        assertEquals("Couldn't start MANGORADIO", s.ui.message)
        assertEquals(mango, s.ui.selectedStation)
        assertEquals(bedroom, s.ui.selectedTarget)
        assertFalse(s.ui.starting)
        s.vm.onHidden()
    }

    @Test
    fun aStationAlreadyPlayingOnTheTargetIsNotOffered() = runViewModelTest {
        val playing = Route("r1", "link-1", bedroom, RouteStatus.Active, false, false, true)
        val s = live(radio = true, snapshot = snapshot(sources = listOf(source("jazz", "Jazz24"), stationInput("link-1", "RadioBrowser://U1")), routes = listOf(playing)))
        s.picker.pick(mango); runCurrent()
        s.vm.onSelectTarget(bedroom)
        assertEquals(ConsequenceLine.AlreadyPlaying("MANGORADIO", "Bedroom"), s.ui.consequence?.line)
        assertFalse(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun aSelectedStationThatAlsoPlaysIsNotListedAgainUnderTheSources() = runViewModelTest {
        val s = live(radio = true, snapshot = snapshot(sources = listOf(source("jazz", "Jazz24"), stationInput())))
        assertEquals(listOf("jazz", "link-1"), s.ui.content?.sources?.map { it.id })
        s.picker.pick(mango); runCurrent()
        assertEquals(listOf("jazz"), s.ui.content?.sources?.map { it.id })
        s.vm.onHidden()
    }

    @Test
    fun theSelectedStationSurvivesARestoreOfSavedState() = runViewModelTest {
        val handle = SavedStateHandle()
        val first = live(radio = true, handle = handle)
        first.picker.pick(mango); runCurrent()
        assertEquals(encodeStation(mango), handle.get<String>("station"))
        first.vm.onHidden()
        val second = live(radio = true, handle = handle)
        assertEquals(mango, second.ui.selectedStation)
        second.vm.onHidden()
    }

    @Test
    fun aRestoredStationIsNotEffectiveUntilRadioIsOffered() = runViewModelTest {
        val playing = Route("r1", "link-1", bedroom, RouteStatus.Active, false, false, true)
        val handle = SavedStateHandle().also { it["station"] = encodeStation(mango) }
        val s = live(
            radio = true, handle = handle,
            snapshot = snapshot(sources = listOf(source("jazz", "Jazz24"), stationInput()), routes = listOf(playing)),
            script = { it.extensionsDelayMs = 1_000 },
        )
        s.vm.onSelectTarget(bedroom)
        // As with nothing selected: no label, no line, the source list untouched.
        assertNull(s.ui.selectedStation)
        assertEquals(PlayLabel.Play, s.ui.playLabel)
        assertFalse(s.ui.playEnabled)
        assertNull(s.ui.consequence)
        assertEquals(listOf("jazz", "link-1"), s.ui.content?.sources?.map { it.id })
        advanceTimeBy(1_000); runCurrent()
        assertEquals(mango, s.ui.selectedStation)
        assertEquals(PlayLabel.PlaySource("MANGORADIO", "Bedroom"), s.ui.playLabel)
        assertEquals(ConsequenceLine.AlreadyPlaying("MANGORADIO", "Bedroom"), s.ui.consequence?.line)
        assertEquals(listOf("jazz"), s.ui.content?.sources?.map { it.id })
        s.vm.onHidden()
    }

    @Test
    fun openRadioIsOneShot() = runViewModelTest {
        val s = live(radio = true)
        assertFalse(s.ui.openRadio)
        s.vm.onOpenRadio()
        assertTrue(s.ui.openRadio)
        s.vm.consumeOpenRadio()
        assertFalse(s.ui.openRadio)
        s.vm.onHidden()
    }

    @Test
    fun availabilityIsAskedEachTimeTheScreenBecomesVisible() = runViewModelTest {
        val s = live(radio = true)
        assertEquals(1, s.repo.extensionsCalls)
        s.vm.onHidden()
        s.vm.onVisible(); runCurrent()
        assertEquals(2, s.repo.extensionsCalls)
        s.vm.onHidden()
    }

    @Test
    fun changeSourceOffersRadioAndStartsOnTheFixedTarget() = runViewModelTest {
        val s = live(radio = true, fixedTarget = bedroom, fixedName = "Bedroom")
        assertNotNull(s.ui.radio)
        s.picker.pick(mango); runCurrent()
        assertEquals(mango, s.ui.selectedStation)
        assertEquals(bedroom, s.ui.selectedTarget)
        assertTrue(s.ui.playEnabled)
        s.vm.onPlay(); runCurrent()
        assertEquals(listOf<Any>("radiobrowser://u1", bedroom), s.repo.calls.single { it.name == "playLink" }.args)
        s.vm.onHidden()
    }

    // ---- Recent stations (MOB-009) ---------------------------------------------------------------

    private fun recentStations(vararg ids: String) = ids.map { Station(it, "radiobrowser://$it", "Station $it", null, null, null) }

    @Test
    fun upToThreeRecentRowsMostRecentFirst() = runViewModelTest {
        val s = live(radio = true, store = InMemoryRadioStore(recent = recentStations("a", "b", "c", "d", "e")))
        assertEquals(listOf("a", "b", "c"), s.ui.radio?.recent?.map { it.uuid })
        s.vm.onHidden()
    }

    @Test
    fun noRecentRowsWhileRadioIsNotOfferedWhateverThePhoneRemembers() = runViewModelTest {
        val s = live(radio = false, store = InMemoryRadioStore(recent = recentStations("a", "b")))
        assertNull(s.ui.radio)
        s.vm.onHidden()
    }

    @Test
    fun selectingARecentRowSelectsTheStationWithoutOpeningTheRadioScreen() = runViewModelTest {
        val recent = recentStations("a", "b", "c")
        val s = live(radio = true, store = InMemoryRadioStore(recent = recent))
        s.vm.onSelectStation(recent[1])
        assertEquals(recent[1], s.ui.selectedStation)
        assertFalse(s.ui.openRadio)
        assertEquals("b", s.ui.radio?.selectedUuid)
        assertNull(s.ui.radio?.found)
        // Tapping the selected row again changes nothing.
        val before = s.ui
        s.vm.onSelectStation(recent[1])
        assertEquals(before, s.ui)
        s.vm.onHidden()
    }

    @Test
    fun removingARecentStationFreesAPlaceForTheNextAndLeavesTheSelectionAlone() = runViewModelTest {
        val recent = recentStations("a", "b", "c", "d")
        val s = live(radio = true, store = InMemoryRadioStore(recent = recent))
        s.vm.onSelectStation(recent[0])
        s.store.removeRecent("a"); runCurrent()
        assertEquals(listOf("b", "c", "d"), s.ui.radio?.recent?.map { it.uuid })
        // The station stays selected; it now takes the place of the "Find" row.
        assertEquals(recent[0], s.ui.selectedStation)
        assertEquals("a", s.ui.radio?.found?.uuid)
        s.vm.onHidden()
    }

    @Test
    fun aRecentStationThatAlsoPlaysIsLeftOutOfTheSourcesAndComesBackWhenItLeavesTheThree() = runViewModelTest {
        val recent = recentStations("a", "b", "c")
        val s = live(
            radio = true,
            store = InMemoryRadioStore(recent = recent),
            snapshot = snapshot(sources = listOf(source("jazz", "Jazz24"), stationInput("link-a", "radiobrowser://a"))),
        )
        assertEquals(listOf("jazz"), s.ui.content?.sources?.map { it.id })
        for (n in listOf("x", "y", "z")) s.store.addRecent(recentStations(n).single())
        runCurrent()
        assertEquals(listOf("jazz", "link-a"), s.ui.content?.sources?.map { it.id })
        s.vm.onHidden()
    }

    // ---- Radio missing, slow or failing (MOB-009) ------------------------------------------------

    private val noRadio = ExtensionInventory(true, emptyList())

    @Test
    fun aHubWithoutRadioIsAsBeforeWithNoMessageAndNoRecentRows() = runViewModelTest {
        val s = live(radio = false, store = InMemoryRadioStore(recent = recentStations("a", "b")))
        assertNull(s.ui.radio)
        assertNull(s.ui.message)
        assertEquals(listOf("jazz", "news"), s.ui.content?.sources?.map { it.id })
        s.vm.onHidden()
    }

    @Test
    fun anUnreachableFirstAnswerIsAskedAgainAfterTheFirstRefreshThatStartedAfterIt() = runViewModelTest {
        var up = false
        val s = live(radio = true, script = {
            it.extensionsResult = { if (up) HubResult.Ok(radioInventory) else unreachable }
            it.snapshotDelayMs = 100
        })
        // The session still says live from before; that must not trigger the second question.
        assertEquals(1, s.repo.extensionsCalls)
        assertNull(s.ui.radio)
        up = true
        advanceTimeBy(2_600); runCurrent()
        assertEquals(2, s.repo.extensionsCalls)
        assertNotNull(s.ui.radio)
        s.vm.onHidden()
    }

    @Test
    fun theSecondQuestionIsTheLastUntilTheScreenIsVisibleAgainWhateverItReturns() = runViewModelTest {
        val s = live(radio = true, script = { it.extensionsResult = { unreachable } })
        advanceTimeBy(30_000); runCurrent()
        assertEquals(2, s.repo.extensionsCalls)
        s.vm.onHidden()
        s.vm.onVisible(); runCurrent()
        advanceTimeBy(30_000); runCurrent()
        assertEquals(4, s.repo.extensionsCalls)
        assertNull(s.ui.radio)
        s.vm.onHidden()
    }

    @Test
    fun noSecondQuestionIsAskedOnceTheScreenIsHidden() = runViewModelTest {
        val s = live(radio = true, script = {
            it.extensionsResult = { unreachable }
            it.snapshotDelayMs = 100
        })
        s.vm.onHidden()
        advanceTimeBy(30_000); runCurrent()
        assertEquals(1, s.repo.extensionsCalls)
    }

    @Test
    fun aGoneReportShowsTheMessageOnceDropsTheRowsAndDeselectsTheStation() = runViewModelTest {
        val s = live(radio = true)
        s.vm.onSelectStation(mango)
        s.availability.markGone()
        s.picker.reportGone(); runCurrent()
        assertEquals("Radio is no longer available on this hub", s.ui.message)
        assertNull(s.ui.radio)
        assertNull(s.ui.selectedStation)
        assertFalse(s.picker.gone.value)
        s.vm.consumeMessage()
        s.vm.onHidden(); s.vm.onVisible(); runCurrent()
        assertNull(s.ui.message)
        s.vm.onHidden()
    }

    @Test
    fun aLaterAnswerThatSaysNotActiveDropsTheRowsAndDeselectsWithoutAMessage() = runViewModelTest {
        val s = live(radio = true)
        s.vm.onSelectStation(mango)
        s.repo.extensionsResult = { HubResult.Ok(noRadio) }
        s.vm.onHidden(); s.vm.onVisible(); runCurrent()
        assertNull(s.ui.radio)
        assertNull(s.ui.selectedStation)
        assertNull(s.ui.message)
        // It does not come back when radio does.
        s.repo.extensionsResult = { HubResult.Ok(radioInventory) }
        s.vm.onHidden(); s.vm.onVisible(); runCurrent()
        assertNotNull(s.ui.radio)
        assertNull(s.ui.selectedStation)
        s.vm.onHidden()
    }

    @Test
    fun aStationRestoredFromSavedStateIsDeselectedWhenTheFirstAnswerIsNotOffered() = runViewModelTest {
        val handle = SavedStateHandle().also { it["station"] = encodeStation(mango) }
        val s = live(radio = false, handle = handle)
        assertNull(s.ui.selectedStation)
        assertNull(handle.get<String>("station"))
        s.vm.onHidden()
    }

    @Test
    fun aHubChangeDeselectsTheStationAndItDoesNotReturnWhenTheNewHubOffersRadio() = runViewModelTest {
        val s = live(radio = true)
        s.vm.onSelectStation(mango)
        s.addresses.save(HubAddress("http://other:8080")); runCurrent()
        assertNull(s.ui.selectedStation)
        s.factory.last.extensionsResult = { HubResult.Ok(radioInventory) }
        s.vm.onHidden(); s.vm.onVisible(); runCurrent()
        assertNotNull(s.ui.radio)
        assertNull(s.ui.selectedStation)
        s.vm.onHidden()
    }

    @Test
    fun oneErrorAnswerWhileOfferedChangesNothing() = runViewModelTest {
        val s = live(radio = true)
        s.vm.onSelectStation(mango)
        s.repo.extensionsResult = { HubResult.Err(HubError.Rejected(500, null)) }
        s.vm.onHidden(); s.vm.onVisible(); runCurrent()
        assertNotNull(s.ui.radio)
        assertEquals(mango, s.ui.selectedStation)
        s.vm.onHidden()
    }

    // ---- Following the stream (MOB-010) --------------------------------------------------------

    @Test
    fun followingRadioIsOfferedWhenTheFirstQuestionIsUnansweredAndTheSecondIsNot() = runViewModelTest {
        var up = false
        val s = live(radio = true, script = {
            it.followStream()
            it.extensionsResult = { if (up) HubResult.Ok(radioInventory) else unreachable }
        })
        assertEquals(1, s.repo.extensionsCalls)
        up = true
        s.repo.send(StreamSignal.Opened); runCurrent()
        assertEquals(2, s.repo.extensionsCalls)
        assertNotNull(s.ui.radio)
        s.vm.onHidden()
    }

    @Test
    fun followingWhatWasReportedDuringAFailedStartIsShownAfterIt() = runViewModelTest {
        val s = live(script = { it.followStream() })
        s.repo.send(StreamSignal.Opened); runCurrent()
        s.vm.onSelectSource("jazz")
        s.vm.onSelectTarget(bedroom)
        s.repo.startDelayMs = 100
        s.repo.startResult = { HubResult.Err(HubError.Rejected(500, null)) }
        s.vm.onPlay(); runCurrent()
        s.repo.send(StreamSignal.Change(HubChange.RoomUpdated(room("bedroom", "Bed Room")))); runCurrent()
        advanceTimeBy(101); runCurrent()
        assertEquals("Bed Room", s.ui.content?.targets?.first { it.target == bedroom }?.name)
        s.vm.onHidden()
    }

    // ---- 012: a source the hub cannot play -----------------------------------------------------

    private fun withJazz(playable: Boolean) =
        snapshot(sources = listOf(source("jazz", "Jazz24").copy(playable = playable), source("news", "News")))

    @Test
    fun anUnplayableSourceCannotBeSelected() = runViewModelTest {
        val s = live(snapshot = withJazz(false))
        s.vm.onSelectSource("jazz"); runCurrent()
        assertNull(s.ui.selectedSourceId)
        assertNull(s.ui.cannotPlay)
        s.vm.onHidden()
    }

    @Test
    fun aSelectedSourceThatBecomesUnplayableStaysSelectedWithPlayOffAndRecovers() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom(); runCurrent()
        val label = s.ui.playLabel
        assertTrue(s.ui.playEnabled)

        s.refresh(withJazz(false)); runCurrent()
        assertEquals("jazz", s.ui.selectedSourceId)
        assertFalse(s.ui.playEnabled)
        assertEquals(label, s.ui.playLabel)
        assertEquals(CannotPlay.Other, s.ui.cannotPlay)
        assertNull(s.ui.consequence)
        s.vm.onPlay(); runCurrent()
        assertTrue(s.repo.calls.none { it.name == "startSource" })

        s.refresh(withJazz(true)); runCurrent()
        assertNull(s.ui.cannotPlay)
        assertTrue(s.ui.playEnabled)
        s.vm.onHidden()
    }

    @Test
    fun changeSourceTreatsAnUnplayableSourceTheSameWay() = runViewModelTest {
        val s = fixed()
        s.vm.onSelectSource("jazz"); runCurrent()
        s.refresh(withJazz(false)); runCurrent()
        assertEquals("jazz", s.ui.selectedSourceId)
        assertFalse(s.ui.playEnabled)
        assertEquals(CannotPlay.Other, s.ui.cannotPlay)
        s.vm.onHidden()
    }

    @Test
    fun theReasonIsHiddenWhileAnotherStartIsPending() = runViewModelTest {
        val s = live()
        s.pickJazzInBedroom(); runCurrent()
        s.refresh(withJazz(false)); runCurrent()
        s.repo.startDelayMs = 1000
        s.startElsewhere(StartWhat.Source("news"), bedroom, StartNames("News", "Bedroom")); runCurrent()
        assertNull(s.ui.cannotPlay)
        s.vm.onHidden()
    }

    private fun keptMango(playable: Boolean) = snapshot(
        sources = listOf(
            source("jazz", "Jazz24"),
            stationInput("kept").copy(origin = SourceOrigin.Kept, playable = playable),
        ),
    )

    @Test
    fun whileTheHubCannotPlayStationsARecentOneIsNotOfferedAndItsSourceStaysListed() = runViewModelTest {
        val s = live(radio = true, snapshot = keptMango(false), store = InMemoryRadioStore(recent = listOf(mango)))
        assertNull(s.ui.radio)
        assertEquals(CannotPlay.RadioNotRunning, s.ui.content?.sources?.first { it.id == "kept" }?.cannotPlay)

        s.refresh(keptMango(true)); runCurrent()
        assertEquals(listOf(mango), s.ui.radio?.recent)
        s.vm.onHidden()
    }

    @Test
    fun aChosenStationIsDroppedOnceTheHubCannotPlayStations() = runViewModelTest {
        val s = live(radio = true, snapshot = keptMango(true))
        s.vm.onSelectTarget(bedroom)
        s.picker.pick(mango); runCurrent()
        assertTrue(s.ui.playEnabled)

        s.refresh(keptMango(false)); runCurrent()
        assertNull(s.ui.selectedStation)
        assertFalse(s.ui.playEnabled)
        s.vm.onPlay(); runCurrent()
        assertTrue(s.repo.calls.none { it.name == "playLink" })

        s.refresh(keptMango(true)); runCurrent()
        assertNull(s.ui.selectedStation)
        s.vm.onHidden()
    }
}
