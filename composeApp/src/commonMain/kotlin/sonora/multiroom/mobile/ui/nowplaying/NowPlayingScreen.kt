package sonora.multiroom.mobile.ui.nowplaying

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import sonora.multiroom.mobile.domain.CardStatus
import sonora.multiroom.mobile.domain.NowPlayingContent
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.rooms.MarqueeText
import sonora.multiroom.mobile.ui.rooms.StaleBanner
import sonora.multiroom.mobile.ui.rooms.statusWord
import sonora.multiroom.mobile.ui.session.Connection
import sonora.multiroom.mobile.ui.theme.SonoraIcons
import sonora.multiroom.mobile.ui.theme.SonoraTheme
import sonora.multiroom.mobile.ui.theme.minTouchTarget
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation

/** Everything the screen can ask for, so the stateless view stays easy to preview. */
class NowPlayingActions(
    val onBack: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onKeep: () -> Unit = {},
    val onPauseResume: () -> Unit = {},
    val onMuteToggle: () -> Unit = {},
    val onVolumeDragStart: (String) -> Unit = {},
    val onVolumeDrag: (String, Int) -> Unit = { _, _ -> },
    val onVolumeDragEnd: (String, Int) -> Unit = { _, _ -> },
    val onChangeSource: () -> Unit = {},
    val onOpenMove: () -> Unit = {},
    val onSelect: (Target) -> Unit = {},
    val onDismissMove: () -> Unit = {},
    val onConfirmMove: () -> Unit = {},
)

@Composable
fun NowPlayingScreen(
    viewModel: NowPlayingViewModel,
    onBack: () -> Unit,
    onExit: () -> Unit,
    /** Opens Start Playback for the playback's addressed [Target] (and the name shown for it). */
    onChangeSource: (target: Target, name: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    // One message at a time; consumed once shown.
    val message = state.message
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    // The screen is over (stopped here, or ended elsewhere): leave, once.
    LaunchedEffect(state.exit) {
        if (state.exit != null) {
            onExit()
            viewModel.consumeExit()
        }
    }

    // Poll only while this screen is visible and the app is in the foreground (FR-003).
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.onVisible()
            try {
                awaitCancellation()
            } finally {
                viewModel.onHidden()
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        NowPlayingContentView(
            state = state,
            actions = NowPlayingActions(
                onBack = onBack,
                onStop = viewModel::onStop,
                onKeep = viewModel::onKeep,
                onPauseResume = viewModel::onPauseResume,
                onMuteToggle = viewModel::onMuteToggle,
                onVolumeDragStart = viewModel::onVolumeDragStart,
                onVolumeDrag = viewModel::onVolumeDrag,
                onVolumeDragEnd = viewModel::onVolumeDragEnd,
                onChangeSource = {
                    (state.content as? NowPlayingContent.Playback)?.let { onChangeSource(it.target.target, it.target.name) }
                },
                onOpenMove = viewModel::onOpenMove,
                onSelect = viewModel::onSelect,
                onDismissMove = viewModel::onDismissMove,
                onConfirmMove = viewModel::onConfirmMove,
            ),
        )
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = SonoraTheme.colors.surfaceRaised,
                contentColor = SonoraTheme.colors.text,
            )
        }
    }
}

@Composable
fun NowPlayingContentView(
    state: NowPlayingUiState,
    actions: NowPlayingActions,
    modifier: Modifier = Modifier,
) {
    val colors = SonoraTheme.colors
    val type = SonoraTheme.type
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BackControl(actions.onBack)
        val content = state.content
        when {
            content == null && state.connection is Connection.Unreachable -> Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Can't reach the hub", style = type.cardTitle, color = colors.text)
                Text("Tried ${state.address?.baseUrl.orEmpty()}. Retrying…", style = type.body14, color = colors.textMuted)
            }

            content == null -> Text(
                "Connecting to ${state.address?.baseUrl.orEmpty()}…",
                style = type.body14,
                color = colors.textMuted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )

            else -> {
                if (state.stale) StaleBanner()
                PlaybackView(content, state, actions)
            }
        }
    }

    state.sheet?.let { sheet ->
        MoveSheet(
            state = sheet,
            canConfirm = state.controlsEnabled && NowPlayingAction.Move !in state.inFlight,
            onSelect = actions.onSelect,
            onConfirm = actions.onConfirmMove,
            onDismiss = actions.onDismissMove,
        )
    }
}

@Composable
private fun BackControl(onBack: () -> Unit) {
    Row(modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp)) {
        Row(
            modifier = Modifier
                .height(minTouchTarget)
                .clickable(role = Role.Button, onClick = onBack)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(SonoraIcons.Back, contentDescription = null, tint = SonoraTheme.colors.textSoft, modifier = Modifier.size(20.dp))
            Text("Rooms", style = SonoraTheme.type.body15, color = SonoraTheme.colors.textSoft)
        }
    }
}

@Composable
private fun PlaybackView(content: NowPlayingContent.Playback, state: NowPlayingUiState, actions: NowPlayingActions) {
    val colors = SonoraTheme.colors
    val type = SonoraTheme.type
    val primary = if (state.stale) colors.textMuted else colors.text

    Column(modifier = Modifier.fillMaxWidth()) {
        // The chip lies over the panel, not inside it: the panel silences everything it holds.
        Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp)) {
            val chip = keepChipState(content.keep, state.keeping)
            // With a chip, the badge shares its row, so that large text wraps them instead of overlapping.
            KindPanel(content.kind, content.live && chip == null)
            if (chip != null) {
                FlowRow(
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (content.live) LiveBadge(Modifier.clearAndSetSemantics { }) else Spacer(Modifier)
                    KeepChip(chip, enabled = state.controlsEnabled, onKeep = actions.onKeep)
                }
            }
        }

        Column(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MarqueeText(
                content.sourceName,
                style = type.cardTitle.copy(fontSize = 26.sp, letterSpacing = (-0.52).sp),
                color = primary,
                maxLines = 2,
                stale = state.stale,
            )
            Text(subtitle(content), style = type.body14, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusChip(content.status)
                Text(
                    targetText(content.target),
                    style = type.body13,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ActionsRow(content, state, actions)
            if (content.live) {
                Text("Live streams can't be paused", style = type.label12.copy(fontWeight = FontWeight.Normal), color = colors.textMuted)
            }
        }

        content.volume?.let { section ->
            VolumeSection(
                section = section,
                pending = state.pending,
                enabled = state.controlsEnabled,
                muteInFlight = NowPlayingAction.Mute in state.inFlight,
                actions = actions,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun ActionsRow(content: NowPlayingContent.Playback, state: NowPlayingUiState, actions: NowPlayingActions) {
    val colors = SonoraTheme.colors
    val enabled = state.controlsEnabled
    // Four buttons share the full width; fewer keep the 76 dp row (MOB-008).
    val compact = actionRowLayout(content).compact
    val size = if (compact) 64.dp else 76.dp
    val iconSize = if (compact) 24.dp else 28.dp
    Row(
        modifier = if (compact) Modifier.fillMaxWidth() else Modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 24.dp),
        verticalAlignment = Alignment.Top,
    ) {
        val cell = if (compact) Modifier.weight(1f) else Modifier.widthIn(min = 76.dp)
        RoundAction(
            icon = SonoraIcons.Stop,
            caption = "Stop",
            label = "Stop",
            background = colors.accent,
            tint = colors.onAccent,
            enabled = enabled && NowPlayingAction.Stop !in state.inFlight,
            onClick = actions.onStop,
            size = size, iconSize = iconSize, wrapCaption = compact, modifier = cell,
        )
        if (content.pauseVisible) {
            RoundAction(
                icon = if (content.paused) SonoraIcons.Play else SonoraIcons.Pause,
                caption = if (content.paused) "Resume" else "Pause",
                label = (if (content.paused) "Resume " else "Pause ") + content.target.name,
                background = colors.surface,
                tint = colors.text,
                enabled = enabled && content.pauseEnabled && NowPlayingAction.PauseResume !in state.inFlight,
                onClick = actions.onPauseResume,
                size = size, iconSize = iconSize, wrapCaption = compact, modifier = cell,
            )
        }
        if (content.changeSourceVisible) {
            RoundAction(
                icon = SonoraIcons.Swap,
                caption = "Change source…",
                label = "Change source",
                background = colors.surface,
                tint = colors.text,
                enabled = enabled && NowPlayingAction.Stop !in state.inFlight && NowPlayingAction.Move !in state.inFlight,
                onClick = actions.onChangeSource,
                size = size, iconSize = iconSize, wrapCaption = compact, modifier = cell,
            )
        }
        if (content.moveVisible) {
            RoundAction(
                icon = SonoraIcons.Arrow,
                caption = "Move to room…",
                label = "Move to room",
                background = colors.surface,
                tint = colors.text,
                enabled = enabled && NowPlayingAction.Move !in state.inFlight,
                onClick = actions.onOpenMove,
                size = size, iconSize = iconSize, wrapCaption = compact, modifier = cell,
            )
        }
    }
}

/**
 * A round button with a caption below (76 dp, or 64 dp when four share the row). The caption is
 * decoration: [label] is what is announced.
 */
@Composable
private fun RoundAction(
    icon: ImageVector,
    caption: String,
    label: String,
    background: Color,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    size: Dp,
    iconSize: Dp,
    wrapCaption: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.alpha(if (enabled) 1f else 0.5f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(background)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
        }
        Text(
            caption,
            style = SonoraTheme.type.label12.copy(fontWeight = FontWeight.Normal),
            color = SonoraTheme.colors.textMuted,
            softWrap = wrapCaption,
            maxLines = if (wrapCaption) 2 else Int.MAX_VALUE,
            textAlign = if (wrapCaption) TextAlign.Center else null,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/** The status chip: only Playing is drawn in the design, the others reuse the muted tokens. */
@Composable
private fun StatusChip(status: CardStatus) {
    val colors = SonoraTheme.colors
    val (background, foreground) = when (status) {
        CardStatus.Playing, CardStatus.LiveStream -> colors.streamPanel to colors.accent
        CardStatus.Failed -> colors.accentContainer to colors.warningText
        CardStatus.Paused -> colors.surfaceRaised to colors.textSoft
        else -> colors.surfaceRaised to colors.textMuted
    }
    Row(
        modifier = Modifier
            .clip(SonoraTheme.shapes.pill)
            .background(background)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(6.dp).background(foreground, CircleShape))
        Text(statusWord(status), style = SonoraTheme.type.body13Semi, color = foreground)
    }
}
