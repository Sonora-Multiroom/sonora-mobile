package sonora.multiroom.mobile.ui.sharetargets

import sonora.multiroom.mobile.data.ShareSelectionStore
import sonora.multiroom.mobile.domain.ShareSelectionBuilder
import sonora.multiroom.mobile.domain.ShareSelectionContent
import sonora.multiroom.mobile.ui.session.HubSession
import sonora.multiroom.mobile.ui.session.SessionState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * The hub's rooms and groups with what this phone chose for them, for the screen and the Settings
 * row that leads to it; null while none are known.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun offeredContent(session: HubSession, store: ShareSelectionStore): Flow<ShareSelectionContent?> =
    session.state
        .map { s -> (s as? SessionState.Connected)?.let { c -> c.snapshot?.let { c.address to it } } }
        .distinctUntilChanged()
        .flatMapLatest { known ->
            if (known == null) return@flatMapLatest flowOf(null)
            val (address, snapshot) = known
            store.selection(address).map { ShareSelectionBuilder.build(snapshot, it.excluded) }
        }
        .distinctUntilChanged()
