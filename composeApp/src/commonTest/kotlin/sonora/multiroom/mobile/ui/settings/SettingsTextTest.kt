package sonora.multiroom.mobile.ui.settings

import sonora.multiroom.mobile.domain.HubSourceRow
import sonora.multiroom.mobile.domain.AddedAt
import sonora.multiroom.mobile.domain.AddedLine
import sonora.multiroom.mobile.domain.CannotPlay
import sonora.multiroom.mobile.domain.Confirmation
import sonora.multiroom.mobile.domain.RuntimeSourceRow
import sonora.multiroom.mobile.domain.ExtensionBadge
import sonora.multiroom.mobile.domain.ExtensionLine
import sonora.multiroom.mobile.domain.GroupRow
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.RoomStatus
import sonora.multiroom.mobile.domain.SourceKind
import sonora.multiroom.mobile.ui.session.Connection
import sonora.multiroom.mobile.ui.session.SessionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsTextTest {
    private val address = HubAddress("http://multiroom.lan:8080")

    @Test
    fun hubRowFollowsTheSession() {
        assertEquals(HubRow(HubStatus.Hidden, null), hubRow(SessionState.Initial))
        assertEquals(HubRow(HubStatus.NotSet, null), hubRow(SessionState.NoAddress))
        val url = address.baseUrl
        assertEquals(HubRow(HubStatus.Connecting, url), hubRow(SessionState.Connected(address, Connection.Loading)))
        assertEquals(HubRow(HubStatus.Connected, url), hubRow(SessionState.Connected(address, Connection.Live)))
        assertEquals(HubRow(HubStatus.NotConnected, url), hubRow(SessionState.Connected(address, Connection.Unreachable(null))))
    }

    @Test
    fun hubRowTexts() {
        assertEquals("Not set", hubStatusText(HubStatus.NotSet))
        assertEquals("Connecting…", hubStatusText(HubStatus.Connecting))
        assertEquals("Connected", hubStatusText(HubStatus.Connected))
        assertEquals("Not connected", hubStatusText(HubStatus.NotConnected))
        assertEquals("Set the hub address to start", hubAddressLine(hubRow(SessionState.NoAddress)))
        assertEquals("http://multiroom.lan:8080", hubAddressLine(hubRow(SessionState.Connected(address))))
    }

    @Test
    fun hubRowAccessibilityLabel() {
        assertEquals(
            "Hub connection: Connected, http://multiroom.lan:8080. Change address",
            hubRowLabel(hubRow(SessionState.Connected(address, Connection.Live))),
        )
        assertEquals("Hub connection: Not set. Change address", hubRowLabel(hubRow(SessionState.NoAddress)))
    }

    // ---- Rows and dialog (US1) ---------------------------------------------------------------

    @Test
    fun roomStatusTexts() {
        assertEquals("Off", roomStatusText(RoomStatus.Off))
        assertEquals("Not connected", roomStatusText(RoomStatus.NotConnected))
        assertEquals("Speaker", roomStatusText(RoomStatus.Speaker))
        assertEquals("Playing · Radio Paradise", roomStatusText(RoomStatus.Playing(listOf("Radio Paradise"))))
        assertEquals("Playing · A + B", roomStatusText(RoomStatus.Playing(listOf("A", "B"))))
        assertEquals("In Downstairs, Everywhere", roomStatusText(RoomStatus.InGroups(listOf("Downstairs", "Everywhere"))))
    }

    @Test
    fun groupLines() {
        assertEquals("Living Room, Kitchen", groupMembersText(listOf("Living Room", "Kitchen")))
        assertEquals("No rooms", groupMembersText(emptyList()))
        assertEquals("Playing · A + B", groupPlayingText(listOf("A", "B")))
        assertEquals(null, groupPlayingText(emptyList()))
    }

    @Test
    fun hubSourceLines() {
        fun row(kind: SourceKind, detail: String?, playingIn: List<String> = emptyList()) =
            HubSourceRow("id", "n", true, kind, detail, playingIn)
        assertEquals("Stream · stream.radioparadise.com", hubSourceLine(row(SourceKind.Stream, "stream.radioparadise.com")))
        assertEquals("File · morning.flac", hubSourceLine(row(SourceKind.File, "morning.flac")))
        assertEquals("Line-in · plughw:…", hubSourceLine(row(SourceKind.LineIn, "plughw:…")))
        assertEquals("Line-in", hubSourceLine(row(SourceKind.LineIn, null)))
        assertFalse(hubSourceLinePlaying(row(SourceKind.Stream, "x")))

        val one = row(SourceKind.Stream, "x", listOf("Kitchen"))
        assertEquals("Playing in Kitchen", hubSourceLine(one))
        assertTrue(hubSourceLinePlaying(one))
        assertEquals("Playing in Kitchen and Downstairs", hubSourceLine(row(SourceKind.Stream, "x", listOf("Kitchen", "Downstairs"))))
    }

    @Test
    fun roomDialog() {
        val one = Confirmation.TurnOffRoom("Living Room", listOf("Radio Paradise"))
        assertEquals("Turn off Living Room?", confirmTitle(one))
        assertEquals(
            "Radio Paradise is playing in Living Room. Turning the room off stops playback there.",
            confirmBody(one),
        )
        val two = Confirmation.TurnOffRoom("Living Room", listOf("A", "B"))
        assertEquals("A and B is playing in Living Room. Turning the room off stops playback there.", confirmBody(two))
    }

    @Test
    fun groupDialog() {
        val c = Confirmation.TurnOffGroup("Downstairs", listOf("Radio Paradise"), listOf("Living Room", "Kitchen"))
        assertEquals("Turn off Downstairs?", confirmTitle(c))
        assertEquals(
            "Radio Paradise is playing on Living Room, Kitchen. Turning the group off stops playback in all of these rooms.",
            confirmBody(c),
        )
    }

    @Test
    fun sourceDialog() {
        val one = Confirmation.TurnOffSource("Radio Paradise", listOf("Kitchen"))
        assertEquals("Turn off Radio Paradise?", confirmTitle(one))
        assertEquals("Radio Paradise is playing in Kitchen. Turning it off stops playback there.", confirmBody(one))
        assertEquals("Turn off", confirmLabel(one))
        val two = Confirmation.TurnOffSource("Radio Paradise", listOf("Kitchen", "Downstairs"))
        assertEquals(
            "Radio Paradise is playing in Kitchen and Downstairs. Turning it off stops playback there.",
            confirmBody(two),
        )
    }

    @Test
    fun theConfiguredEmptyText() {
        assertEquals("No sources in the hub's configuration.", CONFIGURED_EMPTY)
    }

    @Test
    fun removeDialogAndRuntimeTexts() {
        val c = Confirmation.Remove("A link", listOf("Bedroom", "Downstairs"))
        assertEquals("Remove A link?", confirmTitle(c))
        assertEquals("A link is playing in Bedroom and Downstairs. Removing it stops playback there.", confirmBody(c))
        assertEquals("Remove", REMOVE_LABEL)
        assertEquals("Nothing added. Links you play, and sources apps like DLNA add, show up here.", RUNTIME_EMPTY)
        assertEquals("Removing…", REMOVING_LINE)
        assertEquals("Remove A link", removeLabel("A link"))
    }

    @Test
    fun connectionTestTexts() {
        assertEquals(null, testText(TestState.Idle))
        assertEquals("Checking…", testText(TestState.Checking))
        assertEquals("Hub found · 1 room", testText(TestState.Found(1)))
        assertEquals("Hub found · 5 rooms", testText(TestState.Found(5)))
        assertEquals("Can't reach the hub at this address", testText(TestState.Failed))
    }

    @Test
    fun extensionTexts() {
        assertEquals(
            listOf("Active", "Disabled", "Rejected", "Inactive", "Unknown"),
            ExtensionBadge.entries.map(::extensionBadgeText),
        )
        assertEquals(
            listOf(
                "Couldn't be loaded", "Turned off in configuration", "Not in use", "Connected", "Disconnected",
                "No connection needed", "Connection unknown",
            ),
            ExtensionLine.entries.map(::extensionLineText),
        )
        assertEquals("Extensions are set in the server's configuration. This list is read-only.", EXTENSIONS_NOTE)
        assertEquals("Extensions are turned off in the hub's configuration.", EXTENSIONS_OFF)
        assertEquals("No extensions installed on the hub.", EXTENSIONS_EMPTY)
    }

    // ---- 012: kept sources ----------------------------------------------------------------------

    @Test
    fun theKeptRemovalQuestions() {
        val playing = Confirmation.Remove("MANGORADIO", listOf("Kitchen"), kept = true)
        assertEquals("Remove MANGORADIO?", confirmTitle(playing))
        assertEquals(
            "MANGORADIO is playing in Kitchen. Removing it stops playback there, and removes it for everyone who uses the hub.",
            confirmBody(playing),
        )
        assertEquals("Keep playing", confirmCancelLabel(playing))
        assertEquals("Remove", confirmLabel(playing))

        val idle = Confirmation.Remove("MANGORADIO", emptyList(), kept = true)
        assertEquals("It will be removed for everyone who uses the hub.", confirmBody(idle))
        assertEquals("Cancel", confirmCancelLabel(idle))
    }

    @Test
    fun everyOtherQuestionOffersToKeepPlaying() {
        for (c in listOf(
            Confirmation.TurnOffRoom("R", listOf("A")),
            Confirmation.TurnOffGroup("G", listOf("A"), listOf("R")),
            Confirmation.TurnOffSource("A", listOf("R")),
            Confirmation.Remove("A", listOf("R")),
        )) {
            assertEquals("Keep playing", confirmCancelLabel(c), c.toString())
        }
    }

    @Test
    fun theReasonComesBeforeWherePlayingAndTheKindAndReplacesTheAddedLine() {
        val playing = HubSourceRow("id", "n", true, SourceKind.Stream, "x", listOf("Kitchen"), CannotPlay.Other)
        assertEquals("The hub can't play this right now", hubSourceLine(playing))
        assertFalse(hubSourceLinePlaying(playing))
        val idle = HubSourceRow("id", "n", true, SourceKind.Radio, null, emptyList(), CannotPlay.RadioNotRunning)
        assertEquals("Radio isn't running on the hub", hubSourceLine(idle))

        val added = AddedLine(off = true, at = AddedAt.Today("10:30"), autoRemove = true)
        val run = RuntimeSourceRow("id", "n", false, added, SourceKind.Link)
        assertEquals("Off · Added today 10:30 · removed when it stops", runtimeSourceLine(run))
        assertEquals("The hub can't play this right now", runtimeSourceLine(run.copy(cannotPlay = CannotPlay.Other)))
    }
}
