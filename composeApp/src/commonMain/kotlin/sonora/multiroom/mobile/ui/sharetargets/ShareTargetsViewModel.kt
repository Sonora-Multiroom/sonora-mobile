package sonora.multiroom.mobile.ui.sharetargets

import sonora.multiroom.mobile.data.ShareSelectionStore
import sonora.multiroom.mobile.domain.ShareSelectionContent
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.ui.session.HubSession
import sonora.multiroom.mobile.ui.session.SessionState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [content] is null while no rooms or groups are known: no hub address, or nothing read yet. */
data class ShareTargetsUiState(val content: ShareSelectionContent? = null)

/** "Play from other apps" (MOB-011): the choice is kept on the phone and never sent to the hub. */
class ShareTargetsViewModel(
    private val session: HubSession,
    private val store: ShareSelectionStore,
) : ViewModel() {
    val state: StateFlow<ShareTargetsUiState> = offeredContent(session, store)
        .map(::ShareTargetsUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ShareTargetsUiState())

    /** Foreground only, so that names and "Off" stay current while the screen is visible. */
    fun onVisible() = session.acquire()

    fun onHidden() = session.release()

    fun onToggle(key: ShareTargetKey, selected: Boolean) {
        val address = (session.state.value as? SessionState.Connected)?.address ?: return
        viewModelScope.launch { store.setSelected(address, key, selected) }
    }
}
