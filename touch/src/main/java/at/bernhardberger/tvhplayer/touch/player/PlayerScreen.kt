@file:Suppress("MagicNumber", "LongParameterList", "TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.player

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.app.MultiWindowModeChangedInfo
import androidx.core.util.Consumer
import at.bernhardberger.tvhplayer.touch.R
import kotlinx.coroutines.delay

@Composable
internal fun PlayerScreen(
    state: LivePlayerState,
    onAction: (PlayerAction) -> Unit,
    onSeek: (Int) -> Unit,
    onBrightness: (Float) -> Unit,
    onChannel: (String) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
    modifier: Modifier = Modifier,
    video: (@Composable (Modifier) -> Unit)? = null,
    onControlsShown: (Boolean) -> Unit = {},
    onInfoShown: (Boolean) -> Unit = {},
    inWindow: Boolean = false,
    hideAfterMs: Long? = null,
    progressing: Boolean = true,
    confirmationOpen: Boolean = false,
    notices: @Composable (Modifier) -> Unit = {},
) = PlayerFace(
    state, onAction, { onSeek((it / 1_000).toInt()) }, onBrightness, onChannel, onChoice, modifier, video,
    onControlsShown, onInfoShown, inWindow, hideAfterMs, progressing, confirmationOpen, notices,
)

@Composable
internal fun PlayerScreen(
    state: RecordingPlayerState,
    onAction: (PlayerAction) -> Unit,
    onSeek: (Long) -> Unit,
    onBrightness: (Float) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
    modifier: Modifier = Modifier,
    video: (@Composable (Modifier) -> Unit)? = null,
    onControlsShown: (Boolean) -> Unit = {},
    inWindow: Boolean = false,
    hideAfterMs: Long? = null,
    progressing: Boolean = true,
    notices: @Composable (Modifier) -> Unit = {},
) = PlayerFace(
    state, onAction, onSeek, onBrightness, {}, onChoice, modifier, video,
    onControlsShown, {}, inWindow, hideAfterMs, progressing, false, notices,
)

@Composable
private fun PlayerFace(
    state: PlayerFaceState, onAction: (PlayerAction) -> Unit, onSeek: (Long) -> Unit,
    onBrightness: (Float) -> Unit, onChannel: (String) -> Unit, onChoice: (PlayerChoice) -> Unit,
    modifier: Modifier, video: (@Composable (Modifier) -> Unit)?, onControlsShown: (Boolean) -> Unit,
    onInfoShown: (Boolean) -> Unit, inWindow: Boolean, hideAfterMs: Long?, progressing: Boolean,
    confirmationOpen: Boolean, notices: @Composable (Modifier) -> Unit,
) {
    var visible by rememberSaveable(state.key) { mutableStateOf(true) }
    var touches by remember { mutableIntStateOf(0) }
    var touching by remember { mutableStateOf(false) }
    val panelsState = rememberPlayerPanelState()
    var infoStack by rememberSaveable(state.key, stateSaver = InfoStackSaver) {
        mutableStateOf(InfoStack(followWatching = true))
    }
    val showPanel: (PlayerPanel?) -> Unit = {
        if (it == null && panelsState.panel == PlayerPanel.InfoDetails) {
            infoStack = InfoStack(followWatching = true)
        } else if (it == PlayerPanel.Info && panelsState.panel?.button != it) {
            infoStack = InfoStack(followWatching = true, fromSchedule = false)
        } else if (it == PlayerPanel.Schedule && panelsState.panel != it) {
            infoStack = InfoStack(followWatching = true, fromSchedule = true)
        }
        panelsState.openOrClose(it)
    }
    val openOptions = { showPanel(PlayerPanel.Options) }
    var preview by remember(state.key, state.status) { mutableStateOf<Long?>(null) }
    val skip = rememberSkipFeedback(state, inWindow, onAction)
    val (brightness, reportBrightness) = rememberPlayerBrightness(state.brightness, onBrightness)
    HideControlsAfter(
        controlsHideAfter(
            visible, state.status, state.paused, progressing, dragging = preview != null, fingerDown = touching,
            panelOpen = panelsState.panel != null || confirmationOpen, inWindow = inWindow, timeoutMs = hideAfterMs,
        ),
        touches,
    ) { visible = false }
    val face = modifier.fillMaxSize().background(Color.Black)
    BoxWithConstraints(face.followTouches { down -> touching = down; touches++ }) {
        val layout = rememberHeldLayout(maxWidth, maxHeight, inWindow)
        val activePanel = resolveActivePanel(panelsState, state, inWindow, layout, infoStack, onInfoShown)
        val panels = PanelHost(activePanel, showPanel, onChoice)
        val playing = state.status == LivePlayerStatus.Playing
        val sheet = panelsState.isOpenSheet(activePanel, layout)
        val controls = !inWindow && !sheet && (visible || !playing)
        val toggle = ({ visible = !visible }).takeIf { playing && !inWindow }
        val reveal = ({ visible = true }).takeIf { toggle != null && !sheet }
        val opacity = playerMotion(controls, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Player controls")
        val latestShown by rememberUpdatedState(onControlsShown)
        LaunchedEffect(controls) { latestShown(controls) }
        if (layout.upright) UprightPlayer(
            state, layout, controls, toggle, video, inWindow, preview, { preview = it }, skip.dispatch,
            brightness, reportBrightness, openOptions, onSeek, panels, InfoPage(infoStack) { infoStack = it },
            onChannel, notices, opacity, reveal, skip.feedback,
        ) else LandscapePlayer(
            state, layout, controls, toggle, video, inWindow, preview, { preview = it }, skip.dispatch,
            brightness, reportBrightness, openOptions, onSeek, panels, notices, opacity, reveal, sheet,
            skip.feedback,
        )
        PlayerSheetHost(
            activePanel, state, layout, panelsState, infoStack, { infoStack = it }, showPanel, skip.dispatch, onChoice,
            onChannel, maxWidth, maxHeight, onSeek,
        )
    }
}

@Composable
private fun PlayerSheetHost(
    activePanel: PlayerPanel?, state: PlayerFaceState, layout: PlayerLayout, panelsState: PlayerPanelState,
    infoStack: InfoStack, onInfoStack: (InfoStack) -> Unit, showPanel: (PlayerPanel?) -> Unit,
    onAction: (PlayerAction) -> Unit, onChoice: (PlayerChoice) -> Unit, onChannel: (String) -> Unit,
    maxWidth: Dp, maxHeight: Dp, onSeek: (Long) -> Unit,
) {
    // On the upright phone a sheet rises only to the picture's foot, so the picture stays in view.
    val belowPicture = maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() -
        maxWidth * (9f / 16)
    val activeSession = panelsState.session
    PlayerSheets(
        activePanel, state, layout, showPanel, onAction, onChoice, onChannel,
        InfoPage(infoStack, onInfoStack), belowPicture, onSeek,
        sheetSession = activeSession,
        onClosing = { panelsState.markClosing(activeSession) },
        onDismissSession = { session ->
            if (panelsState.panel == PlayerPanel.InfoDetails) onInfoStack(InfoStack(followWatching = true))
            panelsState.dismiss(session)
        },
    )
}

@Composable
private fun rememberHeldLayout(maxWidth: Dp, maxHeight: Dp, inWindow: Boolean): PlayerLayout {
    // In the window the layout stays the one the player had, so the picture keeps its place in
    // the composition and its surface is never rebuilt across the transition.
    val held = remember { HeldLayout(playerLayout(maxWidth, maxHeight)) }
    if (!inWindow) held.layout = playerLayout(maxWidth, maxHeight)
    return held.layout
}

@Composable
private fun resolveActivePanel(
    panelsState: PlayerPanelState,
    state: PlayerFaceState,
    inWindow: Boolean,
    layout: PlayerLayout,
    infoStack: InfoStack,
    onInfoShown: (Boolean) -> Unit,
): PlayerPanel? {
    val panelGone = panelGone(panelsState.panel, state, inWindow, layout)
    LaunchedEffect(panelGone) { if (panelGone) panelsState.openOrClose(null) }
    val activePanel = panelsState.panel.takeUnless { panelGone }.infoPanel(infoStack, hasInlineInfo(state, layout))
    val latestInfoShown by rememberUpdatedState(onInfoShown)
    val infoShown = (!inWindow && hasInlineInfo(state, layout)) || activePanel.isInfoOrSchedule
    LaunchedEffect(infoShown) { latestInfoShown(infoShown) }
    return activePanel
}

@Composable
private fun rememberPlayerPanelState(): PlayerPanelState {
    val saved = rememberSaveable { mutableStateOf<PlayerPanel?>(null) }
    return remember { PlayerPanelState(saved) }
}

private class PlayerPanelState(private val savedPanel: MutableState<PlayerPanel?>) {
    var panel by savedPanel
    var closing by mutableStateOf(false)
    var session by mutableIntStateOf(0)

    fun openOrClose(next: PlayerPanel?) {
        if (next != null && (panel == null || closing)) session++
        closing = false
        panel = next
    }

    fun markClosing(forSession: Int) {
        if (forSession == session) closing = true
    }

    fun dismiss(forSession: Int) {
        if (forSession == session) openOrClose(null)
    }

    fun isOpenSheet(active: PlayerPanel?, layout: PlayerLayout): Boolean =
        active?.let { !it.atButton(layout) } == true && !closing
}

@Composable
private fun BoxScope.LandscapePlayer(
    state: PlayerFaceState,
    layout: PlayerLayout,
    controls: Boolean,
    toggle: (() -> Unit)?,
    video: (@Composable (Modifier) -> Unit)?,
    inWindow: Boolean,
    preview: Long?,
    onPreview: (Long?) -> Unit,
    onAction: (PlayerAction) -> Unit,
    brightness: State<Float>,
    onBrightness: (Float) -> Unit,
    openOptions: () -> Unit,
    onSeek: (Long) -> Unit,
    panels: PanelHost,
    notices: @Composable (Modifier) -> Unit,
    opacity: State<Float>,
    reveal: (() -> Unit)?,
    sheet: Boolean,
    skipFeedback: SkipFeedback?,
) {
    Picture(state, layout, controls, toggle, video, inWindow, opacity, onAction)
    if (inWindow) return
    val notice = remember(layout) { LandscapeNoticeAnchor() }
    val footer = state.status !is LivePlayerStatus.Reconnecting && state.status != LivePlayerStatus.PauseEnded
    PlayerChrome(controls, opacity, reveal) {
        if (state.shouldShade(video != null)) PictureShade(layout)
        PictureControls(
            state, layout, preview, onAction, brightness, onBrightness, openOptions, panels.onChoice, skipFeedback,
            opacity,
        )
        if (footer) LandscapePlayerContent(
            state, layout, preview, onAction, panels, onPreview, onSeek,
            Modifier.align(Alignment.BottomCenter), notice,
        )
    }
    if (controls && preview == null) PictureStatus(state, layout, onAction)
    PictureBounds(layout) { SkipFeedbackOverlay(skipFeedback.takeIf { !controls }, layout) }
    LandscapeNotice(notice, layout, controls && footer, notices)
    if (state is RecordingPlayerState) LandscapeBareAdOffer(state, layout, !controls && !sheet, panels)
}

private fun PlayerFaceState.shouldShade(hasVideo: Boolean): Boolean =
    status == LivePlayerStatus.Playing && (hasVideo || frame != null)

private fun PlayerPanel?.infoPanel(stack: InfoStack, inlineInfo: Boolean): PlayerPanel? = when {
    this != PlayerPanel.InfoDetails || stack.shown != null -> this
    inlineInfo -> null
    stack.fromSchedule -> PlayerPanel.Schedule
    else -> PlayerPanel.Info
}

internal fun hasInlineInfo(state: PlayerFaceState, layout: PlayerLayout): Boolean =
    layout.upright && state is LivePlayerState

private val PlayerPanel?.isInfoOrSchedule: Boolean
    get() = this?.button == PlayerPanel.Info || this == PlayerPanel.Schedule

private val PlayerPanel?.isInlineReplaced: Boolean
    get() = this == PlayerPanel.Info || this == PlayerPanel.Schedule

private fun panelGone(panel: PlayerPanel?, state: PlayerFaceState, inWindow: Boolean, layout: PlayerLayout) = when {
    inWindow -> true
    panel == PlayerPanel.Channels && layout.upright -> true
    panel.isInlineReplaced && hasInlineInfo(state, layout) -> true
    panel == PlayerPanel.Schedule -> state !is LivePlayerState || PlayerControl.Info !in state.offered
    panel == PlayerPanel.Markers -> layout.upright || (state as? RecordingPlayerState)?.hasMarkers != true
    panel == PlayerPanel.AdBreaks && state is RecordingPlayerState -> !state.hasAdBreakOptions
    else -> panel?.button?.control?.let { it !in state.offered } == true
}

/** The upright layout: the picture on top with its controls, the program and the channel list below. */
@Composable
private fun UprightPlayer(
    state: PlayerFaceState,
    layout: PlayerLayout,
    controls: Boolean,
    toggle: (() -> Unit)?,
    video: (@Composable (Modifier) -> Unit)?,
    inWindow: Boolean,
    preview: Long?,
    onPreview: (Long?) -> Unit,
    onAction: (PlayerAction) -> Unit,
    brightness: State<Float>,
    onBrightness: (Float) -> Unit,
    openOptions: () -> Unit,
    onSeek: (Long) -> Unit,
    panels: PanelHost,
    info: InfoPage,
    onChannel: (String) -> Unit,
    notices: @Composable (Modifier) -> Unit,
    opacity: State<Float>,
    reveal: (() -> Unit)?,
    skipFeedback: SkipFeedback?,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    var handleHeight by remember { mutableIntStateOf(0) }
    var actionRowHeight by remember { mutableIntStateOf(0) }
    val minimumPeek = with(LocalDensity.current) {
        (handleHeight + WindowInsets.navigationBars.getBottom(this)).toDp()
    }
    val abovePeek = maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - minimumPeek
    // The row is measured inside verticalScroll, so its height does not depend on the remaining room.
    val rowHeight = with(LocalDensity.current) { actionRowHeight.toDp() }
    val hasBottomSheet = !inWindow && layout == PlayerLayout.Phone &&
        (state is LivePlayerState || (state is RecordingPlayerState && state.hasMarkers))
    val pictureFrame = uprightPictureFrame(maxWidth, abovePeek, rowHeight, hasBottomSheet)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(WindowInsets.statusBars),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Box(pictureFrame.background(Color.Black)) {
            Picture(state, layout, controls, toggle, video, inWindow, opacity, onAction)
            if (!inWindow) {
                val activity = LocalActivity.current as? ComponentActivity
                var inMultiWindow by remember(activity) { mutableStateOf(activity?.isInMultiWindowMode == true) }
                DisposableEffect(activity) {
                    val listener = Consumer<MultiWindowModeChangedInfo> { inMultiWindow = it.isInMultiWindowMode }
                    activity?.addOnMultiWindowModeChangedListener(listener)
                    onDispose { activity?.removeOnMultiWindowModeChangedListener(listener) }
                }
                UprightPictureChrome(
                    state.withFullScreenOffer(layout, inWindow = inMultiWindow), layout, controls, video != null,
                    preview, onPreview,
                    onAction, brightness, onBrightness,
                    openOptions, onSeek, panels.onChoice, opacity, reveal, skipFeedback,
                )
                if (state is RecordingPlayerState) {
                    BareAdOffer(
                        state, !controls && panels.panel == null, panels.onChoice,
                        Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 22.dp),
                    )
                }
                // The upright tablet's notice stands over the picture, above its timeline.
                if (layout == PlayerLayout.Upright) {
                    notices(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 12.dp))
                }
            }
        }
        if (!inWindow) UprightPlayerContent(
            state, layout, preview != null, onAction, panels, info, onChannel, onSeek, minimumPeek,
            onHandleHeight = { handleHeight = it },
            onActionRowHeight = { actionRowHeight = it },
        )
        }
    }
    // The upright phone's notice stands at the window's foot, as in browsing, not over the picture.
    if (!inWindow && layout == PlayerLayout.Phone) {
        notices(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars))
    }
}

private fun uprightPictureFrame(width: Dp, abovePeek: Dp, rowHeight: Dp, hasChannelSheet: Boolean): Modifier {
    val pictureRoom = if (abovePeek >= rowHeight) abovePeek - rowHeight else abovePeek
    if (!hasChannelSheet || pictureRoom >= width * (9f / 16)) return Modifier.fillMaxWidth().aspectRatio(16f / 9)
    val height = pictureRoom.coerceAtLeast(0.dp)
    return Modifier.size(width = height * (16f / 9), height = height).clipToBounds()
}

@Composable
private fun BoxScope.UprightPictureChrome(
    state: PlayerFaceState,
    layout: PlayerLayout,
    controls: Boolean,
    hasVideo: Boolean,
    preview: Long?,
    onPreview: (Long?) -> Unit,
    onAction: (PlayerAction) -> Unit,
    brightness: State<Float>,
    onBrightness: (Float) -> Unit,
    openOptions: () -> Unit,
    onSeek: (Long) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
    opacity: State<Float>,
    reveal: (() -> Unit)?,
    skipFeedback: SkipFeedback?,
) {
    val timeline = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp)
    if (!controls && state.status.hasTimeline) {
        FaceTimeline(state, layout, false, null, onPreview, onSeek, timeline)
    }
    PlayerChrome(controls, opacity, reveal) {
        if (state.shouldShade(hasVideo)) PictureShade(layout)
        PictureControls(
            state, layout, preview, onAction, brightness, onBrightness, openOptions, onChoice, skipFeedback, opacity,
        )
        if (state.status.hasTimeline) FaceTimeline(state, layout, true, preview, onPreview, onSeek, timeline)
    }
    if (controls && preview == null) PictureStatus(state, layout, onAction)
    SkipFeedbackOverlay(skipFeedback.takeIf { !controls }, layout)
}

@Composable
private fun BoxScope.LandscapeBareAdOffer(
    state: RecordingPlayerState,
    layout: PlayerLayout,
    visible: Boolean,
    panels: PanelHost,
) {
    // On a tablet align the offer to the fitted picture, not the black band below it.
    val picture = if (layout == PlayerLayout.Tablet) {
        Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(16f / 9)
    } else Modifier.matchParentSize()
    Box(picture) {
        BareAdOffer(
            state, visible, panels.onChoice,
            Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 8.dp),
        )
    }
}

@Composable
private fun BoxScope.Picture(
    state: PlayerFaceState,
    layout: PlayerLayout,
    controls: Boolean,
    toggle: (() -> Unit)?,
    video: (@Composable (Modifier) -> Unit)?,
    inWindow: Boolean,
    opacity: State<Float>,
    onAction: (PlayerAction) -> Unit,
) {
    val playing = state.status == LivePlayerStatus.Playing
    val reconnecting = state.status is LivePlayerStatus.Reconnecting
    val tall = layout == PlayerLayout.Tablet
    val frameModifier = when {
        layout.upright -> Modifier.fillMaxSize()
        tall -> Modifier.fillMaxWidth().aspectRatio(16f / 9)
        else -> Modifier.matchParentSize()
    }
    // The video stays composed through every status, so its surface lives as long as the screen.
    val still = state.frame != null && (playing || reconnecting)
    if (video != null || still) {
        if (layout == PlayerLayout.PhoneLandscape) {
            BoxWithConstraints(frameModifier) {
                val fitted = Modifier.align(Alignment.Center).width(maxHeight * (16f / 9)).height(maxHeight)
                Frame(state, layout, controls, fitted, video, inWindow, opacity)
            }
        } else {
            Frame(state, layout, controls, frameModifier.align(Alignment.Center), video, inWindow, opacity)
        }
    }
    if (toggle != null) {
        val label = stringResource(if (controls) R.string.player_hide_controls else R.string.player_show_controls)
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        var lastDownOnLeft by remember { mutableStateOf<Boolean?>(null) }
        Box(
            Modifier.matchParentSize().testTag("player-picture").semantics { contentDescription = label }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        lastDownOnLeft = down.position.x < size.width / 2f
                    }
                }
                .onPreviewKeyEvent {
                    // A keyboard double activation must not seek using a stale touch position.
                    lastDownOnLeft = null
                    false
                }
                .combinedClickable(
                    interactionSource = null, indication = null, role = Role.Button, onClick = toggle,
                    onDoubleClick = {
                        val left = lastDownOnLeft
                        // Match the transport row: Back at the start, Forward at the end.
                        if (left == null) {
                            toggle()
                        } else {
                            val action = if (left != rtl) PlayerAction.BackTen.takeIf { state.canSkipBack }
                            else PlayerAction.ForwardThirty.takeIf { state.canSkipForward }
                            action?.let(onAction)
                        }
                    },
                ),
        )
    }
}

@Composable
private fun Frame(
    state: PlayerFaceState,
    layout: PlayerLayout,
    controls: Boolean,
    modifier: Modifier,
    video: (@Composable (Modifier) -> Unit)?,
    inWindow: Boolean,
    opacity: State<Float>,
) {
    val shown = state.status == LivePlayerStatus.Playing || state.status is LivePlayerStatus.Reconnecting
    Box(modifier) {
        if (video != null) {
            video(Modifier.matchParentSize())
        } else {
            Image(checkNotNull(state.frame), null, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
        }
        if (!shown) {
            // Tuning, unavailable and pause ended show no picture, as drawn; a kept frame is not the channel's.
            Box(Modifier.matchParentSize().background(Color.Black))
        } else if (!inWindow) {
            val reconnecting = state.status is LivePlayerStatus.Reconnecting
            val shade = if (reconnecting && controls) chromeShade(layout) else bareShade
            // The bare picture's light gradient gives way to the shade in the controls layer.
            val blend = if (reconnecting) Modifier else Modifier.graphicsLayer {
                alpha = 1f - opacity.value.coerceIn(0f, 1f)
            }
            Box(
                Modifier.matchParentSize().then(blend).background(shade),
            )
            if (reconnecting) {
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .5f)))
            }
        }
    }
}

private val bareShade = pictureGradient(listOf(0f, 0f, .05f))

private fun pictureGradient(stops: List<Float>) = Brush.verticalGradient(stops.map { Color.Black.copy(alpha = it) })

private fun chromeShade(layout: PlayerLayout) = pictureGradient(when (layout) {
    PlayerLayout.Tablet -> listOf(.66f, .45f, .25f, .20f, .22f, .39f, .54f, .70f, .77f, .84f, .90f)
    PlayerLayout.PhoneLandscape -> listOf(.77f, .58f, .38f, .28f, .42f, .57f, .70f, .76f, .82f, .88f, .94f)
    else -> listOf(.58f, .49f, .39f, .32f, .32f, .41f, .54f, .68f, .74f, .79f, .85f)
})

@Composable
private fun BoxScope.PictureShade(layout: PlayerLayout) {
    val shade = remember(layout) { chromeShade(layout) }
    PictureBounds(layout) { Box(Modifier.matchParentSize().background(shade)) }
}

@Composable
private fun BoxScope.PictureBounds(layout: PlayerLayout, content: @Composable BoxScope.() -> Unit) {
    when (layout) {
        PlayerLayout.Tablet ->
            Box(Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(16f / 9), content = content)
        PlayerLayout.PhoneLandscape -> BoxWithConstraints(Modifier.matchParentSize()) {
            Box(
                Modifier.align(Alignment.Center).width(maxHeight * (16f / 9)).height(maxHeight),
                content = content,
            )
        }
        else -> Box(Modifier.matchParentSize(), content = content)
    }
}

/** The layout last measured outside the window; not state, it only carries the value across compositions. */
private class HeldLayout(var layout: PlayerLayout)

private fun playerLayout(width: Dp, height: Dp) = when {
    width >= height && height >= 600.dp -> PlayerLayout.Tablet
    width >= height -> PlayerLayout.PhoneLandscape
    width >= 600.dp -> PlayerLayout.Upright
    else -> PlayerLayout.Phone
}

private val InfoStackSaver = listSaver<InfoStack, String?>(
    save = { listOf(it.followWatching.toString(), it.fromSchedule.toString(), it.open) + it.details },
    restore = { InfoStack(it[2], it.drop(3).filterNotNull(), it[0].toBoolean(), it[1].toBoolean()) },
)

@Composable
private fun rememberPlayerBrightness(
    external: Float,
    onBrightness: (Float) -> Unit,
): Pair<State<Float>, (Float) -> Unit> {
    val brightness = remember { mutableFloatStateOf(external) }
    var lastExternal by remember { mutableFloatStateOf(external) }
    if (external != lastExternal) {
        lastExternal = external
        brightness.floatValue = external
    }
    val latestBrightness by rememberUpdatedState(onBrightness)
    val report = remember {
        { value: Float ->
            brightness.floatValue = value
            latestBrightness(value)
        }
    }
    return brightness to report
}

/** Every touch, and the end of whatever held the controls, starts the count anew. */
@Composable
private fun HideControlsAfter(hideAfter: Long?, touches: Int, onHide: () -> Unit) {
    LaunchedEffect(hideAfter, touches) {
        if (hideAfter != null) {
            delay(hideAfter)
            onHide()
        }
    }
}

/**
 * Reports a finger going down and the last one lifting on the face, without taking the touch from
 * the controls below: a finger held on the bar or the brightness slider holds the controls.
 */
private fun Modifier.followTouches(onTouching: (Boolean) -> Unit) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            when (event.type) {
                PointerEventType.Press -> onTouching(true)
                PointerEventType.Release -> if (event.changes.none { it.pressed }) onTouching(false)
                else -> Unit
            }
        }
    }
}
