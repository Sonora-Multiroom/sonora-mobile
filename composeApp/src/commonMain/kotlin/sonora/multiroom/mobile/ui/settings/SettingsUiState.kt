package sonora.multiroom.mobile.ui.settings

import sonora.multiroom.mobile.domain.Confirmation
import sonora.multiroom.mobile.domain.ExtensionsContent
import sonora.multiroom.mobile.domain.GroupRow
import sonora.multiroom.mobile.domain.HubSourceRow
import sonora.multiroom.mobile.domain.ItemKey
import sonora.multiroom.mobile.domain.RoomRow
import sonora.multiroom.mobile.domain.RuntimeSourceRow
import sonora.multiroom.mobile.ui.session.SettingsTab

/** The connection test of the drafted address; nothing is saved by it. */
sealed interface TestState {
    data object Idle : TestState
    data object Checking : TestState
    data class Found(val rooms: Int) : TestState
    data object Failed : TestState
}

/** The address sheet's state; null [SettingsUiState.sheet] means it is closed. */
data class SheetState(
    val draft: String,
    val error: String? = null,
    val test: TestState = TestState.Idle,
)

/**
 * A list row with what only the screen knows: the switch value shown (the user's request while it
 * is pending, else the hub's) and whether a request for it is in flight.
 */
data class Item<R>(
    val row: R,
    val shownEnabled: Boolean,
    val inFlight: Boolean,
    val removing: Boolean = false,
)

data class SettingsLists(
    val rooms: List<Item<RoomRow>>,
    val groups: List<Item<GroupRow>>,
    val configuredSources: List<Item<HubSourceRow>>,
    /** Without the ids the hub already removed; a row being removed is marked. */
    val keptSources: List<Item<HubSourceRow>>,
    /** Without the ids the hub already removed; a row being removed is marked. */
    val runtimeSources: List<Item<RuntimeSourceRow>>,
)

/** The open turn-off or remove dialog: the item it is about and the text's source, rebuilt per snapshot. */
data class ConfirmState(val key: ItemKey, val name: String, val confirmation: Confirmation)

/** What the lists below the tab bar show, from the session's state. */
sealed interface SettingsBody {
    /** Before the saved address has been read. */
    data object Initial : SettingsBody
    data object NoAddress : SettingsBody

    /** Connected, no snapshot yet. */
    data object Waiting : SettingsBody

    /** Unreachable and nothing to show. */
    data class CantReach(val address: String) : SettingsBody

    /** [stale]: the hub stopped answering, the lists are the last known ones and their controls are off. */
    data class Lists(val lists: SettingsLists, val stale: Boolean, val controlsEnabled: Boolean) : SettingsBody
}

/** What the "Play from other apps" row counts (MOB-011). */
data class OfferedCount(val selected: Int, val total: Int)

data class SettingsUiState(
    val hub: HubRow = HubRow(HubStatus.Hidden, null),
    val tab: SettingsTab = SettingsTab.Rooms,
    val body: SettingsBody = SettingsBody.Initial,
    val sheet: SheetState? = null,
    val confirm: ConfirmState? = null,
    /** The Extensions tab's content; null before the first answer. */
    val extensions: ExtensionsContent? = null,
    /** One-shot snackbar text. */
    val message: String? = null,
    /** Null while no rooms or groups are known: the row then has no count line. */
    val offered: OfferedCount? = null,
)
