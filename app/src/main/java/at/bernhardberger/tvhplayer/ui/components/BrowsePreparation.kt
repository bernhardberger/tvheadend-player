package at.bernhardberger.tvhplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import androidx.tv.material3.MaterialTheme
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

internal data class PreparedBrowseData<I, T>(val input: I, val value: T, val requestKey: Any?)

// A single CPU lane leaves capacity for input, composition and ongoing playback.
private val preparationDispatcher = Dispatchers.Default.limitedParallelism(1)

/** Tests set this context to drive browse preparation with their own clock. */
internal val LocalBrowsePreparationContext = staticCompositionLocalOf<CoroutineContext> { preparationDispatcher }

/** Publish complete projections, then catch up to the newest queued input.
 * Metadata churn does not cancel every calculation and starve the first display.
 * Changing the authority cancels publication and immediately hides the old result.
 * Changing only requestKey cancels obsolete work but retains the last complete
 * display. Its requestKey lets consumers distinguish retained from current data.
 * An explicit requestKey must stay stable within a request and have fresh identity
 * for each replacement, including A→B→A, so retained data cannot appear current.
 * [lookup] may supply a complete projection synchronously for a new request.
 * Only the data is reused; publication belongs to the new request.
 */
@Composable
internal fun <I, T> rememberPreparedBrowseData(
    authority: Any?,
    input: I,
    requestKey: Any? = authority,
    lookup: ((I) -> T?)? = null,
    prepare: suspend (I) -> T,
): PreparedBrowseData<I, T>? {
    val preparationContext = LocalBrowsePreparationContext.current
    val latestInput = rememberUpdatedState(input)
    val latestPrepare = rememberUpdatedState(prepare)
    var result by remember(authority) { mutableStateOf<PreparedBrowseData<I, T>?>(null) }
    val published = result
    val hit = if (published == null || published.requestKey != requestKey) {
        lookup?.invoke(input)?.let { PreparedBrowseData<I, T>(input, it, requestKey) }
    } else null
    // Retain a hit only after this composition commits, just like a worker result.
    if (hit != null) SideEffect { result = hit }
    LaunchedEffect(authority, requestKey, preparationContext) {
        snapshotFlow { latestInput.value }.conflate().collect { captured ->
            val current = result
            if (current != null && current.requestKey == requestKey && current.input == captured) return@collect
            val calculate = latestPrepare.value
            val prepared = withContext(preparationContext) { calculate(captured) }
            result = PreparedBrowseData(captured, prepared, requestKey)
        }
    }
    return hit ?: published
}

/**
 * A temporary, static focus anchor; the real screen takes over when ready. Meanwhile it fills the
 * screen with the screen's [skeleton] of itself.
 */
@Composable
internal fun BrowsePreparationPending(
    initialFocusEnabled: Boolean,
    ready: Boolean = false,
    onPendingFocus: () -> Unit = {},
    onReadyFocus: () -> Boolean = { false },
    handoffKey: Any? = Unit,
    skeleton: @Composable () -> Unit,
) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val latestReadyFocus = rememberUpdatedState(onReadyFocus)
    LaunchedEffect(initialFocusEnabled, ready) {
        if (initialFocusEnabled && !ready) runCatching { focus.requestFocus() }
    }
    LaunchedEffect(ready, focused, initialFocusEnabled, handoffKey) {
        if (ready && focused && initialFocusEnabled) {
            repeat(4) {
                withFrameNanos { }
                if (latestReadyFocus.value()) return@LaunchedEffect
            }
        }
    }
    // Keep a focused anchor attached until the real screen has taken focus.
    // Disposing it first lets the native drawer reclaim focus during the vacancy.
    if (ready && !focused) return
    // The skeleton shows what is coming and speaks for the anchor, which draws nothing itself.
    // Ready while the anchor still has focus, it covers the screen rather than show it with no
    // visible focus while keys still come here.
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(1f)
            .then(if (ready) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)
            .testTag("browse-preparing")
            .semantics(mergeDescendants = true) {}
            .focusRequester(focus)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && !ready) onPendingFocus()
            }
            .focusable(),
    ) {
        skeleton()
    }
}
