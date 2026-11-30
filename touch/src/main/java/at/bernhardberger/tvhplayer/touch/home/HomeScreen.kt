package at.bernhardberger.tvhplayer.touch.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import at.bernhardberger.tvhplayer.core.AppError
import at.bernhardberger.tvhplayer.core.HomeSectionKind
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.guide.segmentShape
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.touch.ui.FirstLoadLine
import at.bernhardberger.tvhplayer.touch.ui.ListFailure
import at.bernhardberger.tvhplayer.touch.ui.ListMessage
import at.bernhardberger.tvhplayer.touch.ui.LocalBrowseMargin
import at.bernhardberger.tvhplayer.touch.ui.MessageKind
import at.bernhardberger.tvhplayer.touch.ui.ScrollToStartOnReselect
import at.bernhardberger.tvhplayer.touch.ui.SettingsActionButton
import at.bernhardberger.tvhplayer.touch.ui.TouchFrame
import at.bernhardberger.tvhplayer.touch.ui.hasChannelLogo
import at.bernhardberger.tvhplayer.presentation.R as SharedR

/** What Home's cards and links do. */
internal class HomeActions(
    val onTap: (HomeTap) -> Unit,
    /** Opens the Recordings destination, for the sections' "All …" links. */
    val onShowAll: (HomeShowAll) -> Unit,
    val onOpenSettings: () -> Unit,
    /** Reconnects, from a failure's Retry. */
    val onRetry: () -> Unit = {},
    /** Opens the Connections page, from a failure's Connection settings. */
    val onOpenConnections: () -> Unit = {},
    /** Opens the sign-in editor of the connection in use, when there is one. */
    val onSignIn: (() -> Unit)? = null,
)

/** What stands in for Home's rows while it has none: the shared first-load and message forms. */
internal sealed interface HomeStandIn {
    data object Loading : HomeStandIn
    data object SignInNeeded : HomeStandIn
    data class Failed(val error: AppError) : HomeStandIn
    data object Empty : HomeStandIn
}

/** Home's page state: its rows, or while it has none what stands in for them (nothing when null). */
internal data class HomeState(val rows: List<HomeRow>, val standIn: HomeStandIn? = HomeStandIn.Empty)

/** Home's page inside the shared frame: its sections, each a row of cards. */
@Composable
internal fun HomeScreen(state: HomeState, actions: HomeActions) {
    TouchFrame(
        initialDestination = Destination.Home,
        lastActionIsIconOnly = true,
        actions = { destination ->
            if (destination == Destination.Home) SettingsActionButton(actions.onOpenSettings)
        },
        belowTopBar = { destination ->
            val loading = state.rows.isEmpty() && state.standIn == HomeStandIn.Loading
            if (destination == Destination.Home && loading) FirstLoadLine(LocalBrowseMargin.current)
        },
    ) { destination ->
        if (destination != Destination.Home) return@TouchFrame
        if (state.rows.isNotEmpty()) {
            HomeSections(state.rows, actions)
        } else {
            state.standIn?.let { StandIn(it, actions) }
        }
    }
}

/** The shared message forms in the rows' place, with the actions the Channels and Recordings lists give them. */
@Composable
private fun StandIn(standIn: HomeStandIn, actions: HomeActions) {
    when (standIn) {
        HomeStandIn.Loading -> Unit
        HomeStandIn.SignInNeeded -> ListMessage(MessageKind.SignInNeeded, actions.onSignIn ?: actions.onOpenConnections)
        is HomeStandIn.Failed -> ListFailure(standIn.error, actions.onRetry, actions.onOpenConnections)
        HomeStandIn.Empty -> ListMessage(MessageKind.HomeEmpty, onSettings = null)
    }
}

@Composable
private fun HomeSections(rows: List<HomeRow>, actions: HomeActions) {
    val compact = !currentWindowAdaptiveInfoV2().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val margin = LocalBrowseMargin.current
    val list = rememberLazyListState()
    val firstSection = rows.first().kind
    var previousFirstSection by remember { mutableStateOf(firstSection) }
    SideEffect {
        // Override key anchoring for a new first section only if the list was still at the top.
        if (previousFirstSection != firstSection && list.firstVisibleItemIndex == 0 &&
            list.firstVisibleItemScrollOffset == 0
        ) {
            list.requestScrollToItem(0)
        }
        previousFirstSection = firstSection
    }
    list.ScrollToStartOnReselect(Destination.Home)
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        // The phone draws its sections closer together than the tablet; the headings sit as far from their rows.
        contentPadding = PaddingValues(top = if (compact) 0.dp else WideTopGap, bottom = EndGap),
        verticalArrangement = Arrangement.spacedBy(if (compact) CompactSectionGap else SectionGap),
    ) {
        items(rows, key = { it.kind }) { row ->
            Column {
                SectionHeader(row, actions, margin)
                // A section whose channels have no logo at all leaves the tile column out, as Channels does.
                val logos = row.cards.any { hasChannelLogo(null, it.logoModel) }
                if (compact && row.style == HomeRowStyle.Contained) {
                    StackedCards(row.cards, logos, actions, margin)
                } else {
                    CardRow(row, compact, logos, actions, margin)
                }
            }
        }
    }
}

/** The section's title, with its link to Recordings at the end when it has one. */
@Composable
private fun SectionHeader(row: HomeRow, actions: HomeActions, margin: Dp) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = HeaderHeight).padding(start = margin, end = margin - LinkEndInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(row.kind.title()),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        row.showAll?.let { link ->
            // The header is lower than the link's touch target, which reaches past it as drawn.
            TextButton(onClick = { actions.onShowAll(link) }, Modifier.heightIn(max = HeaderHeight)) {
                Text(stringResource(link.label()))
                Icon(
                    painterResource(R.drawable.connect_next_outline), null,
                    Modifier.padding(start = ButtonDefaults.IconSpacing).size(ButtonDefaults.IconSize),
                )
            }
        }
    }
}

/** A row that scrolls sideways past the window's edge. */
@Composable
private fun CardRow(row: HomeRow, compact: Boolean, logos: Boolean, actions: HomeActions, margin: Dp) {
    val picture = row.style == HomeRowStyle.Picture
    LazyRow(
        // As drawn, the phone leaves a little more room under its pictures' captions than under its cards.
        Modifier.padding(bottom = if (compact && picture) CompactPictureRowEnd else 0.dp),
        contentPadding = PaddingValues(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(if (compact) CompactCardGap else CardGap),
    ) {
        items(row.cards, key = { it.key }) { card ->
            if (picture) {
                HomePictureCard(card, actions.onTap, Modifier.width(if (compact) CompactPictureWidth else PictureWidth))
            } else {
                HomeContainedCard(card, actions.onTap, Modifier.width(ContainedWidth), showLogoSlot = logos)
            }
        }
    }
}

/** The phone's contained cards, one under the other as a segmented list. */
@Composable
private fun StackedCards(cards: List<HomeCard>, logos: Boolean, actions: HomeActions, margin: Dp) {
    Column(
        Modifier.padding(horizontal = margin),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        cards.forEachIndexed { index, card ->
            HomeContainedCard(
                card, actions.onTap, Modifier.fillMaxWidth(), segmentShape(index, cards.size), showLogoSlot = logos,
            )
        }
    }
}

private fun HomeSectionKind.title(): Int = when (this) {
    HomeSectionKind.CURRENT_ACTIVITY -> SharedR.string.home_now_playing
    HomeSectionKind.UPCOMING -> SharedR.string.home_upcoming_recordings
    HomeSectionKind.CONTINUE_WATCHING -> SharedR.string.home_continue_watching
    HomeSectionKind.RECENT_CHANNELS -> SharedR.string.home_recent_channels
    HomeSectionKind.RECENTLY_RECORDED -> SharedR.string.home_recently_recorded
    HomeSectionKind.ON_NOW, HomeSectionKind.GENRES, HomeSectionKind.EXPIRING_SOON -> SharedR.string.nav_home
}

private fun HomeShowAll.label(): Int = when (this) {
    HomeShowAll.Scheduled -> SharedR.string.home_all_scheduled
    HomeShowAll.Recordings -> SharedR.string.home_all_recordings
}

// Measured on the round 37 drawings.
private val SectionGap = 16.dp
private val CompactSectionGap = 0.dp
private val CompactPictureRowEnd = 5.dp
private val WideTopGap = 4.dp
private val EndGap = 16.dp
private val HeaderHeight = 40.dp
private val LinkEndInset = 12.dp
private val CardGap = 16.dp
private val CompactCardGap = 12.dp
private val ContainedWidth = 340.dp
private val PictureWidth = 264.dp
private val CompactPictureWidth = 208.dp
