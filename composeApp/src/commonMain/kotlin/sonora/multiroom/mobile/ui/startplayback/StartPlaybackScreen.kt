package sonora.multiroom.mobile.ui.startplayback

import sonora.multiroom.mobile.domain.ConsequenceLine
import sonora.multiroom.mobile.domain.StartPlaybackContent
import sonora.multiroom.mobile.domain.Station
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.rooms.IconCircleButton
import sonora.multiroom.mobile.ui.rooms.Message
import sonora.multiroom.mobile.ui.rooms.StaleBanner
import sonora.multiroom.mobile.ui.session.Connection
import sonora.multiroom.mobile.ui.cannotPlayText
import sonora.multiroom.mobile.ui.theme.SonoraIcons
import sonora.multiroom.mobile.ui.theme.SonoraTheme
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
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
import sonora.multiroom.mobile.ui.rooms.PulseDot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation

@Composable
fun StartPlaybackScreen(
    viewModel: StartPlaybackViewModel,
    onClose: () -> Unit,
    onStarted: (StartExit.Started) -> Unit,
    onOpenRadio: () -> Unit,
    onOpenSettings: () -> Unit,
    onExitApp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    // One message at a time; consumed once shown (FR-016).
    val message = state.message
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    // The screen is over: close it, or hand over to Now Playing (FR-015). Once.
    LaunchedEffect(state.exit) {
        when (val exit = state.exit) {
            null -> Unit
            StartExit.Closed -> {
                onClose()
                viewModel.consumeExit()
            }
            StartExit.ExitApp -> {
                onExitApp()
                viewModel.consumeExit()
            }
            is StartExit.Started -> {
                onStarted(exit)
                viewModel.consumeExit()
            }
        }
    }

    // "Find a radio station" or "Change": push the radio screen. Once.
    LaunchedEffect(state.openRadio) {
        if (state.openRadio) {
            onOpenRadio()
            viewModel.consumeOpenRadio()
        }
    }

    // Poll only while this screen is visible and the app is in the foreground (FR-002).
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
        StartPlaybackContentView(
            state = state,
            onClose = viewModel::onClose,
            onOpenSettings = onOpenSettings,
            onLinkChange = viewModel::onLinkChange,
            onLinkFocusLost = viewModel::onLinkFocusLost,
            onLinkDone = viewModel::onLinkDone,
            onSelectSource = viewModel::onSelectSource,
            onSelectTarget = viewModel::onSelectTarget,
            onOpenRadio = viewModel::onOpenRadio,
            onSelectStation = viewModel::onSelectStation,
            onPlay = viewModel::onPlay,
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
internal fun StartPlaybackContentView(
    state: StartPlaybackUiState,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onLinkChange: (String) -> Unit,
    onLinkFocusLost: () -> Unit,
    onLinkDone: () -> Unit,
    onSelectSource: (String) -> Unit,
    onSelectTarget: (Target) -> Unit,
    onOpenRadio: () -> Unit,
    onSelectStation: (Station) -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SonoraTheme.colors
    val type = SonoraTheme.type
    Column(modifier = modifier.fillMaxSize()) {
        Header(state.changeSource, onClose)
        val address = state.address
        val content = state.content
        val connection = state.connection
        val link = @Composable {
            LinkField(
                text = state.shownLinkText,
                messageShown = state.linkMessageShown && state.otherStart == null,
                enabled = !state.locked,
                onChange = onLinkChange,
                onFocusLost = onLinkFocusLost,
                onDone = onLinkDone,
            )
        }
        when {
            address == null -> Message(
                title = "Set your hub address",
                body = "Rooms will appear here once the app knows where your hub is.",
                actionLabel = "Open Settings",
                onAction = onOpenSettings,
            )

            content == null && connection is Connection.Unreachable -> {
                Column(modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)) { link() }
                Message(
                    title = "Can't reach the hub",
                    body = "Tried ${address.baseUrl}. Retrying…",
                    actionLabel = "Open Settings",
                    onAction = onOpenSettings,
                )
            }

            content == null -> {
                Body(modifier = Modifier.weight(1f)) {
                    link()
                    Text("Connecting to ${address.baseUrl}…", style = type.body14, color = colors.textMuted)
                }
                Footer(state, onPlay)
            }

            else -> {
                if (connection is Connection.Unreachable) StaleBanner()
                Body(modifier = Modifier.weight(1f)) {
                    link()
                    Lists(content, state, onSelectSource, onSelectTarget, onOpenRadio, onSelectStation)
                }
                Footer(state, onPlay)
            }
        }
    }
}

@Composable
private fun Header(changeSource: Boolean, onClose: () -> Unit) {
    val colors = SonoraTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconCircleButton(
            icon = SonoraIcons.Close,
            label = "Close",
            background = Color.Transparent,
            tint = colors.textSoft,
            size = 44.dp,
            onClick = onClose,
        )
        Text(if (changeSource) "Change source" else "Play something", style = SonoraTheme.type.cardTitle.copy(fontSize = 20.sp), color = colors.text)
    }
}

@Composable
private fun Body(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

@Composable
internal fun SectionLegend(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = SonoraTheme.type.sectionLabel, color = SonoraTheme.colors.textMuted, modifier = modifier)
}

@Composable
private fun Lists(
    content: StartPlaybackContent,
    state: StartPlaybackUiState,
    onSelectSource: (String) -> Unit,
    onSelectTarget: (Target) -> Unit,
    onOpenRadio: () -> Unit,
    onSelectStation: (Station) -> Unit,
) {
    val colors = SonoraTheme.colors
    val locked = state.locked

    state.radio?.let { rows ->
        RadioSection(
            rows = rows,
            stale = state.connection is Connection.Unreachable,
            enabled = !locked,
            onOpenRadio = onOpenRadio,
            onSelectStation = onSelectStation,
        )
    }

    SectionLegend("Or pick a source", Modifier.padding(top = 6.dp))
    if (content.sources.isEmpty()) {
        Text("No sources on the hub. Paste a link above.", style = SonoraTheme.type.body14, color = colors.textMuted)
    } else {
        Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (option in content.sources) {
                SourceRow(option, selected = option.id == state.shownSourceId, enabled = !locked, onClick = { onSelectSource(option.id) })
            }
        }
    }

    SectionLegend("Play in", Modifier.padding(top = 6.dp))
    if (state.changeSource) {
        // The playback's own room or group, not a choice (MOB-008).
        state.fixed?.let { FixedTargetCard(it) }
        return
    }
    Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (pair in content.targets.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                for (option in pair) {
                    TargetTile(
                        option,
                        selected = option.target == state.shownTarget,
                        enabled = !locked,
                        onClick = { onSelectTarget(option.target) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Footer(state: StartPlaybackUiState, onPlay: () -> Unit) {
    val colors = SonoraTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // In place of any "will stop" line: the selected source cannot be played.
        state.cannotPlay?.let { why ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(SonoraIcons.Info, contentDescription = null, tint = colors.warningText, modifier = Modifier.size(16.dp))
                Text(cannotPlayText(why), style = SonoraTheme.type.body13, color = colors.warningText)
            }
        }
        state.consequence?.let { c ->
            c.line?.let { line ->
                if (line is ConsequenceLine.WillStop) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(SonoraIcons.Info, contentDescription = null, tint = colors.warningText, modifier = Modifier.size(16.dp))
                        Text(consequenceLineText(line), style = SonoraTheme.type.body13, color = colors.warningText)
                    }
                } else {
                    Text(consequenceLineText(line), style = SonoraTheme.type.body13, color = colors.textMuted)
                }
            }
            c.wontPlay?.let { Text(wontPlayText(it), style = SonoraTheme.type.body13, color = colors.textMuted) }
            c.mute?.let { Text(muteNoteText(it), style = SonoraTheme.type.body13, color = colors.textMuted) }
        }
        state.fixed?.unusable?.let { why ->
            Text(
                fixedTargetNoteText(why, state.fixed.name, isGroup = state.fixed.target is Target.Group),
                style = SonoraTheme.type.body13,
                color = colors.textMuted,
            )
        }
        state.otherStart?.let { PendingStartLine(it.line) }
        // Waiting for another start the button is drawn off (design StartPlaybackPending).
        val waiting = state.otherStart != null
        val look = when {
            waiting -> colors.accentContainer
            state.playEnabled || state.starting -> colors.accent
            else -> colors.accent.copy(alpha = 0.38f)
        }
        val labelColor = if (waiting) colors.warningText else colors.onAccent
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(look, SonoraTheme.shapes.pill)
                .clickable(enabled = state.playEnabled, role = Role.Button, onClick = onPlay),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!state.starting && !waiting) {
                Icon(SonoraIcons.Play, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(20.dp))
            }
            // Three parts: only the name shrinks and ends in "…", so the target is never cut off.
            val parts = playLabelParts(state.playLabel)
            val style = SonoraTheme.type.button16
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics(mergeDescendants = true) { contentDescription = playLabelText(state.playLabel) },
            ) {
                Text(
                    parts.before,
                    style = style,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    // Without a name the whole label is here and may need to shrink.
                    modifier = if (parts.name.isEmpty()) Modifier.weight(1f, fill = false) else Modifier,
                )
                if (parts.name.isNotEmpty()) {
                    Text(
                        parts.name,
                        style = style,
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (parts.after.isNotEmpty()) Text(parts.after, style = style, color = labelColor, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** "Starting <what> in <target>…": a status, announced once. */
@Composable
private fun PendingStartLine(line: String) {
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PulseDot()
        Text(line, style = SonoraTheme.type.body13, color = SonoraTheme.colors.textSoft)
    }
}
