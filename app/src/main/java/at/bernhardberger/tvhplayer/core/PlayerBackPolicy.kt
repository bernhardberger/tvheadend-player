package at.bernhardberger.tvhplayer.core

enum class PlayerSeekPreviewPhase {
    NONE,
    PENDING,
    DISPATCHED,
}

enum class PlayerForegroundLayer {
    CONFIRMATION,
    INFO,
    SCHEDULE,
    RECORDINGS,
    /** The Audio or Subtitles short list opened by its remote key. */
    OPTIONS_QUICK_LIST,
    OPTIONS_DETAIL,
    OPTIONS_ROOT,
    NUMBER_ENTRY,
    CHANNEL_DRAWER,
    RECOVERY,
    TERMINAL_ERROR,
    PENDING_SEEK_PREVIEW,
    DISPATCHED_SEEK_PREVIEW,
    CONTROLS,
    /** A recording's Skip prompt, possibly above the passive Banner. */
    SKIP_PROMPT,
    NONE,
}

/** Only watching layers turn a held Back into Stop; panels keep their normal Back. */
fun playerBackHoldAllowed(
    layer: PlayerForegroundLayer,
    simpleMode: Boolean = false,
    bannerVisible: Boolean = false,
): Boolean = if (simpleMode) {
    layer == PlayerForegroundLayer.NONE && !bannerVisible
} else when (layer) {
    PlayerForegroundLayer.NONE,
    PlayerForegroundLayer.CONTROLS,
    PlayerForegroundLayer.SKIP_PROMPT,
    PlayerForegroundLayer.PENDING_SEEK_PREVIEW,
    PlayerForegroundLayer.DISPATCHED_SEEK_PREVIEW,
    PlayerForegroundLayer.RECOVERY,
    PlayerForegroundLayer.TERMINAL_ERROR -> true
    PlayerForegroundLayer.CONFIRMATION,
    PlayerForegroundLayer.INFO,
    PlayerForegroundLayer.SCHEDULE,
    PlayerForegroundLayer.RECORDINGS,
    PlayerForegroundLayer.OPTIONS_QUICK_LIST,
    PlayerForegroundLayer.OPTIONS_DETAIL,
    PlayerForegroundLayer.OPTIONS_ROOT,
    PlayerForegroundLayer.NUMBER_ENTRY,
    PlayerForegroundLayer.CHANNEL_DRAWER -> false
}

enum class PlayerBackAction {
    DISMISS_CONFIRMATION,
    CLOSE_INFO,
    CLOSE_SCHEDULE,
    CLOSE_RECORDINGS,
    RETURN_TO_OPTIONS_ROOT,
    CLOSE_OPTIONS,
    /** Put back what was selected when the quick list opened, then close it. */
    RESTORE_AND_CLOSE_QUICK_LIST,
    CLEAR_NUMBER_ENTRY,
    CLOSE_CHANNEL_DRAWER,
    CLOSE_PLAYER,
    /** The passive Banner hides before Back closes the player, also while paused. */
    HIDE_BANNER,
    CANCEL_PENDING_SEEK,
    DISMISS_SEEK_FEEDBACK,
    HIDE_CONTROLS,
    DISMISS_SKIP_PROMPT,
}

data class PlayerForegroundContext(
    val confirmationVisible: Boolean,
    val infoVisible: Boolean,
    val optionsPage: PlaybackOptionsPage?,
    val numberEntryVisible: Boolean,
    val channelDrawerVisible: Boolean,
    val recoveryVisible: Boolean,
    val terminalErrorVisible: Boolean,
    val seekPreviewPhase: PlayerSeekPreviewPhase,
    val controlsVisible: Boolean,
    /** [optionsPage] is shown as the short list of its remote key. */
    val optionsQuickList: Boolean = false,
    val scheduleVisible: Boolean = false,
    val recordingsVisible: Boolean = false,
    /** A recording offers to skip its lead-in or current ad break. */
    val skipPromptOffered: Boolean = false,
)

fun playerForegroundLayer(context: PlayerForegroundContext): PlayerForegroundLayer = when {
    context.confirmationVisible -> PlayerForegroundLayer.CONFIRMATION
    context.infoVisible -> PlayerForegroundLayer.INFO
    context.scheduleVisible -> PlayerForegroundLayer.SCHEDULE
    context.recordingsVisible -> PlayerForegroundLayer.RECORDINGS
    context.optionsPage != null && context.optionsQuickList ->
        PlayerForegroundLayer.OPTIONS_QUICK_LIST
    context.optionsPage != null && context.optionsPage != PlaybackOptionsPage.ROOT ->
        PlayerForegroundLayer.OPTIONS_DETAIL
    context.optionsPage == PlaybackOptionsPage.ROOT -> PlayerForegroundLayer.OPTIONS_ROOT
    context.numberEntryVisible -> PlayerForegroundLayer.NUMBER_ENTRY
    context.channelDrawerVisible -> PlayerForegroundLayer.CHANNEL_DRAWER
    context.recoveryVisible -> PlayerForegroundLayer.RECOVERY
    context.terminalErrorVisible -> PlayerForegroundLayer.TERMINAL_ERROR
    context.controlsVisible -> PlayerForegroundLayer.CONTROLS
    context.seekPreviewPhase == PlayerSeekPreviewPhase.PENDING ->
        PlayerForegroundLayer.PENDING_SEEK_PREVIEW
    context.seekPreviewPhase == PlayerSeekPreviewPhase.DISPATCHED ->
        PlayerForegroundLayer.DISPATCHED_SEEK_PREVIEW
    context.skipPromptOffered -> PlayerForegroundLayer.SKIP_PROMPT
    else -> PlayerForegroundLayer.NONE
}

/**
 * The layer the chrome follows. Number entry keeps the chrome it interrupted, controls or Banner, so
 * the top identity gives way to the entry in place; it never reveals hidden chrome.
 */
fun playerChromeLayer(context: PlayerForegroundContext): PlayerForegroundLayer =
    playerForegroundLayer(context.copy(numberEntryVisible = false))

fun playerRootFocusRequired(foregroundLayer: PlayerForegroundLayer): Boolean =
    when (foregroundLayer) {
        PlayerForegroundLayer.NUMBER_ENTRY,
        PlayerForegroundLayer.PENDING_SEEK_PREVIEW,
        PlayerForegroundLayer.DISPATCHED_SEEK_PREVIEW,
        PlayerForegroundLayer.NONE -> true
        PlayerForegroundLayer.CONFIRMATION,
        PlayerForegroundLayer.INFO,
        PlayerForegroundLayer.SCHEDULE,
        PlayerForegroundLayer.RECORDINGS,
        PlayerForegroundLayer.OPTIONS_QUICK_LIST,
        PlayerForegroundLayer.OPTIONS_DETAIL,
        PlayerForegroundLayer.OPTIONS_ROOT,
        PlayerForegroundLayer.CHANNEL_DRAWER,
        PlayerForegroundLayer.RECOVERY,
        PlayerForegroundLayer.TERMINAL_ERROR,
        PlayerForegroundLayer.CONTROLS,
        PlayerForegroundLayer.SKIP_PROMPT -> false
    }

fun playerBackAction(
    surface: PlayerSurface,
    foregroundLayer: PlayerForegroundLayer,
    seekPreviewPhase: PlayerSeekPreviewPhase = PlayerSeekPreviewPhase.NONE,
    bannerVisible: Boolean = false,
): PlayerBackAction = when (foregroundLayer) {
    PlayerForegroundLayer.CONFIRMATION -> PlayerBackAction.DISMISS_CONFIRMATION
    PlayerForegroundLayer.INFO -> PlayerBackAction.CLOSE_INFO
    PlayerForegroundLayer.SCHEDULE -> PlayerBackAction.CLOSE_SCHEDULE
    PlayerForegroundLayer.RECORDINGS -> PlayerBackAction.CLOSE_RECORDINGS
    PlayerForegroundLayer.OPTIONS_QUICK_LIST -> PlayerBackAction.RESTORE_AND_CLOSE_QUICK_LIST
    PlayerForegroundLayer.OPTIONS_DETAIL -> PlayerBackAction.RETURN_TO_OPTIONS_ROOT
    PlayerForegroundLayer.OPTIONS_ROOT -> PlayerBackAction.CLOSE_OPTIONS
    PlayerForegroundLayer.NUMBER_ENTRY -> PlayerBackAction.CLEAR_NUMBER_ENTRY
    PlayerForegroundLayer.CHANNEL_DRAWER -> PlayerBackAction.CLOSE_CHANNEL_DRAWER
    // Recovery and errors cover the Banner: Back leaves at once.
    PlayerForegroundLayer.RECOVERY,
    PlayerForegroundLayer.TERMINAL_ERROR -> PlayerBackAction.CLOSE_PLAYER
    PlayerForegroundLayer.NONE ->
        if (bannerVisible) PlayerBackAction.HIDE_BANNER else PlayerBackAction.CLOSE_PLAYER
    PlayerForegroundLayer.PENDING_SEEK_PREVIEW -> PlayerBackAction.CANCEL_PENDING_SEEK
    PlayerForegroundLayer.DISPATCHED_SEEK_PREVIEW -> PlayerBackAction.DISMISS_SEEK_FEEDBACK
    PlayerForegroundLayer.CONTROLS -> when (seekPreviewPhase) {
        PlayerSeekPreviewPhase.PENDING -> PlayerBackAction.CANCEL_PENDING_SEEK
        PlayerSeekPreviewPhase.DISPATCHED -> PlayerBackAction.DISMISS_SEEK_FEEDBACK
        PlayerSeekPreviewPhase.NONE -> PlayerBackAction.HIDE_CONTROLS
    }
    PlayerForegroundLayer.SKIP_PROMPT -> PlayerBackAction.DISMISS_SKIP_PROMPT
}

/** What Back does on the layer in front of [context]; [bannerVisible] is the Banner as drawn. */
fun playerBackAction(
    surface: PlayerSurface,
    context: PlayerForegroundContext,
    bannerVisible: Boolean,
): PlayerBackAction = playerBackAction(
    surface = surface,
    foregroundLayer = playerForegroundLayer(context),
    seekPreviewPhase = context.seekPreviewPhase,
    bannerVisible = bannerVisible,
)
