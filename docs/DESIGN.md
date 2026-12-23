# Tvheadend Player • TV design contract

Authoritative visual and interaction contract for the Android TV app. It records
**accepted product decisions** only. Implementation mechanics, library internals,
experiment parameters and evidence records belong in code comments, tests or a
dated document, not here.

Precedence: this document → Material for TV guidance and the installed
`androidx.tv:tv-material` behaviour → repository style. Where this document is
silent, the library default is the design.

Historical material: `docs/archive/tv-design-spec-2026-09.md` (superseded, mixed
authority; do not treat as normative).

---

## 1. Authority and sources

- Product decisions come from the operator and are recorded here with a date
  when they change earlier direction.
- **Material for TV** is the component and interaction reference:
  https://developer.android.com/design/ui/tv. The Penpot design kit fork
  (`tvheadend-player-design-kit`, file `8aa8c9a5-d7b1-8076-8008-a23201c2b02c`)
  is the themed component library; the app file
  (`8aa8c9a5-d7b1-8076-8008-a1e6cc530f69`) holds screen compositions.
- The installed TV Material library provides component behaviour. **The app
  does not re-implement a component the library ships** (tabs, drawer items,
  list items, cards, buttons, indicators). Hand-rolled equivalents are defects.

## 2. Theme

Dark-only, one static brand-derived Material scheme (accepted 2026-09-14).
Every role is pinned in `brand/src/main/java/at/bernhardberger/tvhplayer/ui/Theme.kt`; no dynamic or wallpaper colour.

| Role | Value | Note |
|---|---|---|
| `primary` / `surfaceTint` | `#79D1FF` | cyan T80 from brand seed `#00BCFA` |
| `onPrimary` / `primaryContainer` / `onPrimaryContainer` | `#003549` / `#004C68` / `#C3E8FF` | |
| `secondary` / `onSecondary` | `#B5C9D7` / `#20333D` | |
| `secondaryContainer` / `onSecondaryContainer` | `#364955` / `#D1E5F4` | |
| `tertiary` / `onTertiary` | `#FF8E32` / `#502400` | orange **T70**, not T80 |
| `tertiaryContainer` / `onTertiaryContainer` | `#723600` / `#FFDCC6` | |
| `background` / `surface` | `#111416` | neutral T6 |
| `onSurface` | `#E1E2E5` | neutral T90 |
| `inverseSurface` / `inverseOnSurface` | `#E1E2E5` / `#2E3133` | focus containers |
| `surfaceVariant` / `onSurfaceVariant` | `#41484D` / `#C0C7CD` | |
| `error` / `onError` | `#FFB4AB` / `#690005` | |
| `errorContainer` / `onErrorContainer` | `#93000A` / `#FFDAD6` | |
| recording red | `#FF5449` | REC mark and label on dark surfaces (5.8:1); distinct from `error` |
| recording red, focused | `#BA1A1A` | REC mark on a focused light row or cell (5.0:1 on `inverseSurface`) |
| recording red fill / on fill | `#D93025` / white | REC badge (4.8:1) |

Surface ladder (roles TV Material lacks): lowest `#0C0F10`, low `#191C1E`,
container `#1D2022`, high `#282A2C`, highest `#323537`, bright `#37393B`.

Meaning of colour:

- **Cyan** leads: selected/active navigation, ambient progress, selective emphasis.
- **Orange** is the contrasting accent: playback position and deliberate
  secondary emphasis. Not restricted to the seekbar, but sparse enough that the
  UI stays cyan-led. Ordinary panels, cards and buttons stay neutral.
- **Progress colour follows what the bar measures** (accepted 2026-10-16):
  orange = where *the viewer* is in something they watch (player seek position,
  resume point, how far a recording has been watched, on cards, details and
  dialogs alike); cyan = time passing on air, independent of the viewer (how far
  the current programme is); recording red = the same passive time for something
  recording now (decided 2026-11-02). The viewer wins: a recording you are
  watching stays orange and its mark says it records. One bar, one meaning; if a
  surface needs both, show two bars rather than one bar in two colours.
  The playing item carries the same neutral playing mark and orange progress on
  every surface showing it: Channels List, Grid, Immersive, Quick Zap (including
  its now-playing strip), the watched programme's Guide cell, context menus,
  programme and recording details, and the recording browser (§9 says where the
  mark goes). The Guide headline keeps the orange progress without the mark. A
  playing recording's progress follows the
  viewer's current position, not its saved resume point. Live viewer progress uses
  the runtime's correlated time-shift wall-clock estimate, including when paused
  or rewound. Without time-shift, at a confirmed live edge, or before the first sample
  for a new target, viewer progress follows now in orange. Active time-shift with
  unknown viewer timing has no progress bar. Other programmes keep broadcast-time
  progress in cyan.
  Paused or rewound items retain orange and the playing identity (the pause mark
  replaces the animated bars when paused). Guide grid cells keep their fill and
  carry no progress; focus/selection styling and buttons remain neutral. Only Playing/Buffering
  (including paused intent) identifies a playing item. Starting's tuning spinner
  is loading feedback, not playing identity or orange progress; Recovering, Failed,
  Idle and Finished have neither playing identity nor viewer progress.
- **Recording red** means "recording now". **`error`** means "a
  failure the user must act on". No component declares its own red: marks come
  from `RecordingStatusIndicator` (dot) and `RecordingBadge` (badge), progress
  bars and other drawn marks from `recordingMarkColor`, and a source test keeps
  the recording reds inside those owners and the theme.
  - **One mark per item, about what it is attached to** (decided 2026-11-18,
    #47). A programme's mark comes only from its own linked entry. Padding
    belongs to that entry and never marks the programme whose airtime it
    overlaps. The channel mark says the channel records something inside an
    entry's own start and stop, without padding: a timer without a programme
    link, or an entry whose link no longer matches. It shows only where the
    item carries no programme mark, and padding never raises it. A headline and
    the card it describes are separate items, so each carries the mark.
    TalkBack says "Recording" for a programme and "Recording on this channel"
    for a channel. Recording red on a strip follows the programme: only its own
    running entry turns the strip red, the channel mark never does.
  - **Each kind of item has one fixed place for the mark** (decided 2026-11-19),
    where the eye already scans, so a mark never moves with the length of a
    title and a title never loses a line to it:
    - *Pictures* carry the solid red `● REC` badge (20dp, 4dp corners,
      `labelMedium`; compact on cards) in the top-end corner, on programme art
      and on a logo alike: Channels Grid and Immersive cards, Home On-now
      cards, zap rail cards and Home recent channel tiles. The channel mark is
      the same badge in the same corner. The Right now card is the exception:
      its full-size badge sits beside its playing mark, top-end on a picture
      and top-start without one, clear of the faded logo.
    - *Headers* end their eyebrow with the badge; the eyebrow is the header's
      status slot. That covers the Channels headline (Immersive, the pane
      beside the List, Home's On-now block), the Guide headline and the
      Recordings pane, where the worded states below stand in the same place.
      The player's info bar and the Quick Zap preview have no channel line, so
      the compact badge starts their facts line.
    - *Rows* keep marks in their end column at 16dp (`StatusIconSize`).
      Channels List rows end the channel-name line with one recording dot, then
      the playing mark; the programme's own entry wins over the channel mark.
      Recordings rows centre the recording status, the playing mark and the
      watch state in the trailing slot.
    - *Short text in a cell or line* takes the dot directly after it, sized to
      that text (`recordingMarkSize`): Guide cells, channel schedule rows, the
      Next lines of the player, Quick Zap and the Channels headline, and the
      channel name in the player's top identity (the channel mark, shown only
      when the Now programme carries none). The text is shortened, the mark
      never.
  - The dot is plain while recording, with a half ring when a series or timer
    rule made the entry; a clock when scheduled, stacked clocks when a rule
    scheduled it; the muted library mark when finished. The badge shows the
    same half ring for a rule. The channel mark is always plain.
  - Watch state follows the recording status in a Recordings row's trailing
    slot, in the muted content colour: a check circle when watched, Material's
    clock loader filled about as far as the saved position when partly
    watched, nothing when unwatched. It is hidden while that recording plays or
    is paused, because the playing mark already says more. A folder row uses
    the same marks: the check when everything in it is watched, the clock
    loader filled by the share watched to the end otherwise, which its line
    counts as "N watched". Tvheadend's play count counts file opens, so the app
    never shows it as a number. A folder's trailing slot holds its chevron. A
    running recording with errors adds the `error` "!" beside the dot. Guide
    cells and the channel schedule also mark a finished recording with the
    library mark. A failed or missed recording is the `error` "!" in the same
    place as the dot: after the title in Guide cells and the channel schedule,
    in the trailing slot of a Recordings row. No dot on section headings; the
    "Recording now" folder carries its dot as a badge on the folder icon.
  - Worded status badges state a status where it is the topic: programme
    details, the Guide headline, the Recordings pane and the context menu
    header. Scheduled is a
    neutral badge with a clock and "Scheduled" (stacked clocks for a rule),
    failed an `error` badge with "Failed" (or "Missed" for a recording that
    never ran), canceled (an invalid entry) a neutral badge with the cancel
    mark and "Canceled", errors while recording a red `● REC` plus an `error`
    "Errors" badge. "On now" and "Available until" are neutral badges. A
    running entry is the `● REC` badge in the same slot. The Guide headline
    badges what its cells mark: also a neutral "Recorded" with the library
    mark. The origin stays visible because a running rule-made recording offers
    "Edit …".
  - Recordings overlines carry only muted symbols: stopped early, canceled and
    expiry. A failure, missed recordings included, is the row's `error` "!"
    (see above). Problems
    lists missed recordings under "Failed"; only invalid entries are "Canceled"
    (decided 2026-10-24). Server-deleted recordings are hidden throughout the app.
    A running row's overline shows its start and
    "until …", not the word "Recording". The word stands only where the state
    is the topic, never as a red label by itself.
- **Reds are picked by surface.** Recording red and `error` are tones of the
  same Material error palette; each role has a tone for the dark surface, the
  focused light container and a fill. Recording: `#FF5449` / `#BA1A1A` /
  `#D93025` with white. Error: `error` / `errorContainer` / `error` with
  `onError` (Material's badge colours). The pink `error` (1.3:1) and `#FF5449` (2.5:1)
  disappear on a focused row, so anything red inside a focusable item switches
  to its focused tone. Recording and error stay apart by shape (dot versus "!").
- Brand artwork keeps the exact brand cyan `#00BCFA` and orange `#FA7F00`.
- State is never colour alone: shape, label or icon reinforce it.

Typography is the TV Material scale with Roboto; no custom scale. Logos are
drawn artwork and do not follow font scale.

Every logo is inked for the colour behind it (accepted 2026-10-24): only
the parts drawn on the logo's transparent ground that would vanish there flip
their lightness, keeping hue; plates, brand colours and readable parts stay.
`PiconBox` assumes the dark screen background, which also holds under the
app's scrims; a caller on another solid colour names it (a focused row's light
fill, the Channels logo plate). On dark grounds a colour counts as vanishing
below 1.6:1, on light ones below 1.5:1, where 1.6 would turn mid oranges brown.
Logo cards and the programme pane's logo picture ink their logo for their
ambient colour where the logo sits (accepted 2026-10-25), using its settled
colour so a crossfade does not re-ink it. A logo with its own treatment
(zap card halo over a picture; the details hero logo and the player hero's
logo on their own colour) is left alone.
When the ground changes, the logo shown last stays until the new copy is ready.

A programme picture carries its channel's logo in one of its corners (accepted
2026-11-21): on Channels and On-now cards, airing cards, the programme and
recording menus and dialogs, Home's recording shelves and the player's artwork
tile. The List's picture stays without it, since its headline names the channel
right below. The logo has no plate. It is at most 56×24dp on an airing card's
220dp picture, with a 10dp inset from the picture's edges and from a progress
strip along the bottom. Its size and inset keep those proportions on other pictures.
- **Corner.** Chosen per picture, as the card shows it: the corner with the
  least detail in the space the logo needs. Lettering drawn into the picture
  (its title, a station's wordmark, a caption) weighs far more there than faces
  or scenery, and still counts close beside that space. Nearly equal corners go
  to the bottom start, then top start, bottom end, top end; no corner is
  preferred otherwise. A card's own marks keep their corners (section 9) and the
  logo takes its next best one.
- **Ground.** A busy or mid-toned corner gets a soft shade that tones only that
  corner: dark for most logos, light for a dark logo without a light part of
  its own. That is judged once per logo, so a channel's logo looks the same on
  every picture. A calm, clearly light or clearly dark corner carries the logo
  unshaded, inked for that ground; a dark logo takes its light shade there too.
- **Limits.** The rule reads shapes, not text or faces. Lettering in every
  corner still clashes, a row of windows can pass for a word, and the logo can
  land on a face.
- **No logo.** A channel without a logo, or whose logo cannot be loaded, is
  named on Channels and On-now cards instead: its name in `labelLarge` on a
  scrim along the picture's bottom, or in place of the placeholder icon on a
  card without a picture. The name shows once the failed load is known.

Passive text steps down in three tones (accepted 2026-10-21), as the kit's
immersive list and dialog do: the title and its subtitle, which names the
episode, in `onSurface`; descriptions in `onSurfaceVariant` at 80%; metadata (channel, times, facts,
age rating, what follows) in `onSurfaceVariant` at 72%, where the kit uses 60%,
which falls below 4.5:1 over our backdrops. Metadata uses the kit's 12sp
`labelMedium`, whose Medium weight keeps it legible in that grey. `TvTextColors` in `brand/src/main/java/at/bernhardberger/tvhplayer/ui/Theme.kt`
holds them for the browse headlines, details page, dialogs and Recordings pane.
Focusable rows and cards keep their focus colours, and see-through panels over
video keep `onSurface` at these alphas, because `onSurfaceVariant` at 72% falls
below 4.5:1 over a bright frame there.

### Startup

**Scope (2026-10-02):** app launch, returning to the app and the handoff to
usable content. Destination-level loading is separate, deferred design work.
Channels is the landing destination for a launch without autoplay. A Home
destination is planned (roadmap U3) but its routing is not decided here.

The startup layer (title card, branding and stage message below) is shown while
local state resolves and while an autoplay launch is pending or entering. With no
pending launch the presentation is inactive (`core/MainStartupPresentation.kt:49-62`),
so a launch without autoplay shows no startup layer after local resolution and
Channels reports the connection state itself. Roadmap U9 records the owner's
2026-10-16 direction: no in-app splash when saved data exists.

Startup branding keeps the 80dp symbol, 14dp gap and
28sp/36sp Outfit 550 wordmark (not font-scaled). On the 960×540dp reference
canvas, the passive symbol starts at y=156dp, independent of feedback.
The symbol and wordmark are static: there is no logo build, so a fast startup can
never cut it off (owner decision 2026-10-23). They stay transparent through the
400ms grace, so a start that finishes within it shows no logo, and appear fully
opaque together with the busy ring and stage text.
Under the content, one original creative cyan/orange diagonal light-sweep frame
is graded to light-only values above `#0F1014`, with feathered edges so it cannot
darken the field or reveal a rectangular rim. Once its image is decoded, the light
fades in over 300ms to 20% opacity, then breathes between 20% and 30% opacity over a
four-second cycle for the remaining startup wait. Each two-second rise and fall uses
sinusoidal easing, with softly rounded turns and no pause. The plate stays still and
follows no brand timeline. It fades out with the startup layer at first picture.
Recovery and reduced motion retain the exact flat field. The asset recipe and
provenance are recorded in
[`artwork/README.md`](../artwork/README.md#startup-artwork).
This is never an extra screen or delay. The native splash remains static, with a maximum 1000ms
local-bootstrap hold; Android owns its splash removal.
The pending opening frame uses the final branded layout, never a spinner-only
intermediate layout. Disabled motion means static branding without the glow.
Startup does not play audio or
request audio focus.
A return waiting for existing playback uses the stable ring and status over the
same gently pulsing ambient glow, with the returning channel's logo once that
channel is known and the app symbol until then. The glow appears with
visible waiting feedback; the hidden grace period remains flat. Recovery focus, Back and key
consumption keep their existing contracts.

The live player's own Starting wait takes only Back while it connects (#41). Once
connected, the owner's 2026-12-10 decision overrides that for a start the server
stalls: CH+/- and digits reach the player. A zap or a number replaces the
pending start and the wait stays up for the new channel; OK commits a number being
entered, and Back clears the number before it leaves the player. GUIDE belongs to
the app and opens the Guide, as during playback; the wait does not hold it back. A
channel schedule sheet left open from the controls, which a return from the
background can restart its channel under, keeps its keys and takes Back first.
Every other key stays consumed. If the session drops (connecting or its failure), the sheet, Info,
options and the number close with it. A start that never shows its first picture (or, for radio, never plays its
audio) stops after two retunes (about a minute) with the channel's Playback stopped
message (207); every automatic retune (recovery, stall, decoder or tunnelling
retry, a reconnect, a resume or wake of the same channel, the screen's automatic
retry) counts and cannot start it again past that limit. Only the viewer's own start of a channel, Retry or Stop refills the allowance;
a stop after a lost connection does not. Once the start has presented, its later
stalls use the ordinary recovery budget.

Startup is one compact centered title card on the native-splash field
`#0F1014`, within 48dp horizontal/32dp vertical safe bounds. No footer or
dashboard. Branded waiting preserves the accepted symbol/wordmark composition,
with a larger 44dp circular indicator, 3dp stroke and theme-primary colour 32dp
below the wordmark, then 16dp to centered native TV titleMedium status (max
560dp, two lines). On the reference canvas its centre is (480,340dp). A brand-free
playback return keeps the player's white 44dp ring at (480,270dp); aligning that
return must not move the branded startup composition. There is no linear bar,
counter line or visual promotion. Recovery may
move the lockup up to fit: typed TV titleLarge 22/28 problem, short bodyLarge
16/24 guidance, then 32dp to the existing TV Retry/Outlined Settings actions,
16dp apart. Credential/configuration guidance is not generic network advice;
action policy, focus restoration, directional boundaries and Back are unchanged.

Status follows the connection stage, not each interleaved metadata domain or
record update. Hide spinner and status for the first 400ms of any blocking wait.
Feedback is independent of the assembly clock, including static/no-intro and
reduced-motion entry. Readiness,
recovery and Back are never deferred; retain the same visible indicator through
connecting, synchronization and tuning.
One launch request owns the real uptime clock across bootstrap, phase, automatic
reconnection and metadata changes; a server reconnect does not hide already-visible
feedback. Recovery, request replacement, navigation and Back retire the clock;
an explicit retry starts a fresh grace period. This UI timer uses no SDK progress
counters or session identity; playback readiness keeps its separate session/tune fences.
Reduced motion uses settled branding and truthful status on the same
deadline, with no frozen spinner. Announce stage changes politely, not individual
metadata changes. Do not invent a percentage, record ceiling or ETA.
Relevant loading labels have no ellipsis: Preparing app, Connecting, Syncing
channels and guide, Preparing channels, Starting playback for initial autoplay,
Reconnecting, Tuning and Buffering. Resuming playback requires an existing service
captured at request entry; a fresh tune is not a resume.

Cached browse may enter without dwell under existing rules, but only current
authoritative channels authorize autoplay. For initial autoplay, mount only the
exact entering live route and persistent video surface under the opaque title
card; its chrome, focus and keys remain inactive. Route existence or video Playing
alone does not release startup. The current request/session/tune must present its
first video frame, or positively audio-only playback must be playing. Then fade
only the opaque presentation layer over 200ms, with no extra hold or surface
remount. Retain the outgoing message, feedback/branding visibility and exact
assembly frame; dismissal does not introduce text, reveal hidden feedback or
complete assembly. A visible indeterminate ring may keep rotating. Reduced motion
skips the fade. An already-playing matching warm target
is adopted without retuning, another frame or startup fade. Recovery, failure,
cancellation and Back release the blocking layer immediately. Later buffering
never reintroduces startup.

#### Deferred destination-loading direction

Revisit Channels loading with its unfinished layout, and apply the same principles
to whichever destination eventually receives the startup handoff. Evaluate
layout-matched skeletons or equivalent placeholders once that layout is settled.
One shared, non-focusable skeleton component is planned with the Channels rework
(roadmap U4); its design is decided in that brief, not here. Show usable cached content while
refreshing, keep available navigation and recovery accessible, and preserve stable
layout and D-pad focus as content arrives. Distinguish browsable cached data from
content that can currently be activated. This follow-up does not extend the
branded startup wait or change internal screen loading in the present work.

## 3. Components and indication

### Shared patterns → component

Paths below are relative to `app/src/main/java/at/bernhardberger/tvhplayer/ui/`.

| Shared pattern | Component |
|---|---|
| Row/section emphasis | `components/RowEmphasis.kt` — one 300 ms position clock, one 410 ms clock where the rows themselves travel (Home into On now, the zap rail), deferred header scale/alpha, content dimming and the muted card past a row's start |
| Wall clock | `components/WallClock.kt` — the time (`titleLarge` Medium, primary; a 12-hour day period one step smaller in the secondary tone) over the date (`bodyMedium`, secondary), end-aligned in a width reserved for the locale's widest time and date; passive and read as one statement. The last item of every top-level browse header and the player header |
| Progress bar | `components/ProgressStrip.kt` |
| Channel title | `components/ChannelTitle.kt` — `channelTitleText` |
| Picon | `components/PiconBox.kt` — dimmed TV icon while loading, normal-strength TV icon when there is no logo or it fails |
| Focused card's info above a row | `components/FocusedInfo.kt` — on Home's On now, Channels Immersive and List (with the List's picture), the Guide's headline and the zap rail: a 300 ms linear swap in which old and new text meet faintly, the List's picture crossfading over the same 300 ms; while a direction is held, Home, Channels Immersive/List and the Guide keep the last text and picture until focus rests (300 ms, with the backdrop), and the zap rail hides its info and brings it back 250 ms after release; a new programme on the same card updates in place |
| Channel logo on a programme picture | `components/ProgrammeArtwork.kt` — `ArtworkCornerLogo` and `ArtworkChannelName`; the corner and ground come from `artworkLogoPlaces` in `../images/ProgrammeArtworkPolicy.kt`, noted with the decoded picture by `ArtworkLogoCornerTransformation` |
| Now-playing plate | `player/NowPlayingStrip.kt` — `NowPlayingPlate`: 48×27 picon plate (channel number without a logo) with the 2dp viewer-position strip. The strip above the player's channel rail uses the top identity's trimmed picon in a 42×21 box; the browse side rail keeps its normal picon |
| Image load fade | `../images/TvheadendArtworkLoader.kt` — the shared loader fades every logo and programme picture in over 200 ms when actually loaded; memory-cache hits show at once |
| Reading box | `components/ProgrammeDetailsLayout.kt` — `ProgrammeDetailsFullDescription` |
| Context menu | `components/BrowseContextMenu.kt` |
| Two-column dialog | `components/TwoColumnDialog.kt` |
| Modal shell | `components/CentredDialogShell.kt` |
| Confirmation card | `components/ConfirmationDialog.kt` |
| Profile chooser | `screens/ProfileChooserScreen.kt` reuses `components/ServerAvatar.kt` with the shared colour palette. Its focus is a larger avatar and a bright circular outline inside a fixed-size slot, not a row fill or a zoom of the whole button. The use status stays with the profile it names, independent of focus. |
| Playback choice card | `components/PlaybackChoiceCard.kt` |
| Guided step (setup flows) | `brand/.../ui/components/GuidedStep.kt` (shared with the appliance companion; `GuidedStepper` stays in `app/.../ui/components/GuidedStepper.kt`) — full-screen guidance and step line left, fields or choices right, both a browse column wide with independent scrolling. The actions column runs the full screen height with no fade: only the screen's edges cut it, and focus scrolling keeps the focused action, with its scale, between the 80 dp top line and 35 dp above the bottom. Settings uses the same full-screen viewport. First run adds a non-focusable signature (mark, name, version) at the foot of the guidance column; the guidance column's content stops 64 dp above the bottom so it never meets it. `GuidedStepAction` is the Wide button's look on a clickable `Surface`, because TV Material 1.1's `WideButton` cannot grow to a wrapped or translated subtitle. An optional `trailingContent` slot holds a status word, badge or switch before the chevron; a switch row sets `Role.Switch` and `toggleableState` and clears the switch's own semantics. Busy actions retain native disabled focus, dim their content and replace the icon with a spinner; they do not use the enabled focused fill. Guided steps carry no Cancel or Back row; the remote's Back leaves the step, and a step with unsaved changes answers Back with its leave card. A step's main action is dimmed only while its request runs; pressed with something missing it sends nothing and moves focus to the row that needs it. |
| Details page | `components/ProgrammeDetailsPage.kt` |
| Channel schedule column | `components/ChannelSchedule.kt`; player sheet and navigation in `player/PlayerChannelSchedule.kt` |
| Quick-zap cards | `player/QuickZapPreview.kt` |

New screens use these shared patterns; a private copy of a size, timing or alpha
they own is a review finding.

Logos and programme pictures get their image loader (Coil's app singleton) and
artwork session (`components/ArtworkContext.kt`, `LocalArtworkContext`) from the
app root, not from parameters; a surface built from older data than the latest
observation (details, context menus, a departing tab frame, the recording
player) provides its own session with `ProvideArtworkSession`.
CompositionLocals are only for such app-wide context and the existing theme and
layout locals, never for screen data: channels, programmes, recordings and time
(`nowSec`/`nowSecProvider`) stay explicit parameters.

Focus, pressed, selected and disabled indication come from the TV Material
components and their `*Defaults` (scale, colour, border, glow, shape). The app
uses **library defaults**. Call sites do not override `scale(...)`,
`border(...)`, `glow(...)`, `shape(...)` or colours, do not force
`focusedScale = 1f`, and do not draw their own outlines. Containers reserve the
scale overflow (cross-axis padding in lazy lists, inset from safe edges) instead
of clipping or cancelling it.

Any different treatment is a **global** decision recorded here and applied once
(theme or shared defaults helper), never per screen. Until then, a per-call-site
override is a defect.

All focusable cards use the single `TvCardFocusedScale` token in `brand/src/main/java/at/bernhardberger/tvhplayer/ui/TvLayout.kt`
(1.05×), including the compact channel cards, standard programme cards, recent
channel tiles and details reading panels. `StandardCardContainer` delegates focus
to its image card. Unfocused and pressed scales stay native. Native list rows
(Channels and Recordings), unscaled Guide cells and schedule rows, and the
unscaled player identity are not cards. Buttons keep their native focus growth;
this includes the WideButton-style `GuidedStepAction` surface at 1.1×.

Embedded-progress cards use the shared focus ring (revised 2026-10-27): use a
2.5dp focused outline with the native shape,
use `onSurface` for its colour to match native focused buttons, and move its path
4.25dp **outside** the card, leaving a 3dp gap inside the centred stroke. The
outline radius includes that offset: TV Material 1.1.0's native 8dp card radius
becomes 12.25dp on the expanded path, keeping the corners concentric. The shared
card focus scale gives a subtler lift toward the Google TV Home reference.
The bottom progress strip
remains in its designed flush, full-width slot; the outline must
not paint over it. Layout reserves the additional outer extent.

The focused ring breathes like Google TV Home's (accepted 2026-10-27): its
alpha eases in and out between solid and 0.45, a full cycle every 3 seconds. It
starts solid when focus arrives; a pressed card keeps its solid ring at its
resting size, as before. With
animations turned off in the system settings the ring stays solid. A TV
Material border cannot change between frames without recomposing, so
`cardFocusRing` in `EmbeddedProgressCardBorder.kt` is the one place that draws
the ring and the card's focus scale, both read only while drawing; the cards
pass `embeddedProgressCardBorder()` and `EmbeddedProgressCardScale` to turn the
native ones off. The scale applies to the drawing, so focus and semantics
bounds stay at rest as under the native scale. Only the focused card runs the
pulse.

Picture cards add a restrained native focus glow (accepted 2026-10-27), shared
by Quick Zap, Channels cards and programme airings. Its colour comes from the
picture shown, or the channel's picon accent on a logo card; without a usable
colour it stays neutral. Use a broad, soft 24dp native glow at 0.45 alpha, with
the shared outline and scale above; native pressed treatment stays unchanged.
Rows, Guide cells and buttons keep their native defaults.

The glow is never cut by a straight line (2026-10-27). A row or grid of such
cards keeps `CardGlowReach` (40dp) of room around its cards with
`Modifier.cardGlowRoom`, which lets the list draw past its bounds without
changing its size or place, and grows the list's content padding by the same
amount. The room goes outside any offscreen layer, such as an edge-fade mask or
a dimming row, that would otherwise clip it. A deliberate edge fade may fade the
glow with the content; the screen edge may end it.

Component commit model is set by the component:

| Component | Commits on |
|---|---|
| Page-scope tabs | focus — content below slides with tab direction |
| Standard navigation drawer | focus — destination changes as focus moves |
| Drawer now-playing controls | OK — focusing a control never navigates or previews |
| Lists, grids, choice rows | OK |

Pressed feedback needs the component to receive the key: parents do not consume
OK/DPAD_CENTER/ENTER on KeyDown and activate on the component's behalf. Parents
may own direction keys, Back and key-cycle relocation.

All tabs use `AppTabRow` + `TabContent`: Page/pill for page navigation, Section/underline within a content area.
Content slides in the tab's direction, honours RTL order, and
rapid changes interrupt toward the latest target. Headers stay stationary.

## 4. Shell, safe area and background

- Logical canvas 960×540 (1920×1080 at 2×). Safe inset 48dp horizontal, 32dp
  vertical from the screen edge; the shell owns insets and passes them down.
  Screens do not add their own safe-area padding.
- One `SideRail` hosts the standard **push** drawer; content translates and
  clips at its trailing edge, it does not reflow.
- The accepted browse grid uses twelve 52dp columns, 20dp gutters and 58dp
  nominal margins on the reference canvas. Channels, Archive and Settings use
  an active column at x130, width340, and passive content at x562, width340
  (92dp separation, 432dp depth stride). Native focus growth has its own reserve;
  grid gutters do not replace it. Keep the existing rail and global safe-padding
  inputs; apply these browse coordinates inside the owning layouts.
- **Warm playback**: when live playback continues behind an ordinary
  destination, one global black scrim sits above the video and below
  navigation, content and notices at **0.84** across ordinary destinations.
  The shell animates changes to the target using
  Compose `animateFloatAsState` with a 300ms default-easing tween; both opacity
  and timing are product choices, not Material requirements. Without
  playback there is no full-screen scrim; the normal themed background shows.
  The player route is excluded; player chrome owns its own gradients. Screens
  never draw their own video scrim.
- **Shared drawer overlap (accepted on G10):** departing depth columns may draw beneath the rail;
  clipping is at the screen edge. A shell-owned black gradient protects the
  navigation, continuously from 0.95 at the leading screen edge to transparent
  128dp beyond the drawer edge, without a stop at the drawer boundary. The drawer remains
  above it and retains standard push behaviour. These are product values, not
  Material requirements. The backing applies to every browse destination;
  the active sheet's content paints **above** this gradient, while departing
  sheets remain beneath it. Do not dim the current sheet's headings, icons,
   rows or focus fill. The shell draws the backing first; the outermost departing
   contribution receives screen-aligned black source-atop attenuation. This
   preserves its alpha and transparent gaps without dimming active content or
   applying the backing twice to nested outgoing layers.
  The shared sidebar scene and scope-tab transitions do not clip at the drawer
  edge. Each scrolling list still owns its vertical viewport clipping.

## 5. Navigation drawer

Anatomy per Material for TV / design kit:

- Edges 12dp on all four sides. Closed rail **80dp**
  (12 + `CollapsedDrawerItemWidth` 56 + 12), expanded **280dp**
  (12 + `ExpandedDrawerItemWidth` 256 + 12).
- Top section 56dp: the transparent diamond brand symbol on the item icon axis,
  plus the branded wordmark when expanded. It is decorative: non-focusable,
  non-interactive, never first focus, outside Back. The wordmark announces the
  app name once and reveals/hides with the same transitions as item labels.
- **Playing slot:** while live TV or a recording plays behind browse, the
  playing channel replaces the brand in a 56dp header (64dp at font 1.3).
  Collapsed it shows the now-playing plate on the icon axis with the viewer-position
  strip. Centred on a 50% black wash are sound bars while playing, a pause glyph
  while paused, or a spinner while tuning/reconnecting. Reduced motion keeps the
  glyph static. The plate keeps full emphasis in the collapsed rail;
  only tuning dims the picon and drops the strip; reconnecting freezes it. Expanded adds the title (programme at the viewer
  position, the recording title, or the channel name without guide data) and
  `State • Channel`. The header is readable but never focusable or clickable.
  Below it, `DrawerNowPlayingControls` shows Full screen, Pause/Play and Stop as
  small 28dp TV Material icon buttons with 16dp icons, each on a ghost disc
  fainter than the header buttons' (`surfaceVariant` at 0.28), 12dp apart, the
  first starting on the title's edge. Opening the drawer, the title and status
  line fade in with a slide no longer than the 12dp gap, so they never cross the
  plate. No shared background: alignment groups them with the header
  (owner, 2026-10-28, direction B of the controls round). The row reserves
  36dp even when closed; only the open drawer composes the controls. Pause is
  omitted for live targets without timeshift, but always offered for recordings; a paused live channel shows Play only while timeshift is available, otherwise only Full screen and Stop remain.
  Full screen returns without retuning; Pause/Play uses the player's transport;
  Stop ends playback. Each button has one spoken label and is never selected.
  Drawer entry focuses the current destination. Up from Channels explicitly
  reaches Full screen; Down from any control returns to Channels. Left/Right
  traverse the row, Right from Stop exits to the page, Left from Full screen and
  Up stay put. Back retains the drawer's normal behavior.
  A reconnect holds the title and strip where they were until playback
  resumes. When
  playback stops, ends or fails the brand returns; if a control had focus, focus
  moves to Channels, also when the focused Pause control disappears. The *Stop*
  browse setting never shows it. Nothing is reserved when nothing plays.
- Destinations (Channels, Guide, Recordings) are centred between the top section
  and the bottom section; Settings is at the bottom. Nothing in the rail
  moves when it expands: rows keep their positions and icons and the brand mark
  stay on the kit's fixed icon column (12 + 16dp; the library's 4dp leading-slot
  growth is cancelled). Only the sheet widens and labels/wordmark reveal.
- A collapsed drawer dims its **unselected** destinations and the brand mark;
  the **selected** destination keeps its full content and container so the rail
  still reports where you are. Expanding restores full emphasis. This is TV
  Material's own behaviour: `NavigationDrawerScope.hasFocus` means
  "drawer is open", and a closed drawer resolves items to
  `inactiveContentColor` (`onSurface` @ 0.4) while passing the selected pair
  through untouched.
  One deviation is required to make it visible. `ListItem` publishes its leading
  slot as `LocalContentColor.current.copy(alpha = 0.8f)`, and `copy` *replaces*
  alpha instead of scaling it, so an alpha-based inactive colour reaches an
  icon-only rail as `onSurface` @ 0.8 — pixel-identical to the active state.
  The drawer therefore composites the library's own inactive colour against the
  surface, preserving the 0.4 ratio in a form the fixed slot alpha cannot erase.
  No app-owned alpha constant and no whole-rail overlay: focus, press, selected
  container and every other colour stay with the library.
- Items are library primitives: 48dp one-line, pill, 24dp icons, with that
  shared `NavigationDrawerItemDefaults.colors()` configuration.
- Drawer entry focuses the current destination. Focus preview changes the
  destination but does not form a Back stack; the previewed screen's saved
  state is restored on return.

## 6. Focus, keys, Back, accessibility

- Every focusable container declares its entry target (`focusRestorer` or an
  explicit initial focus): first entry lands on the active/selected item;
  re-entry returns to the item that last held focus; a missing item falls back
  to a deterministic neighbour. Route-keyed effects are not an entry contract.
- While the drawer owns focus, a newly composed destination defers its
  automatic initial focus until focus leaves the drawer.
- A key that reveals, replaces or relocates UI is consumed for its whole
  KeyDown/KeyUp cycle so the same press cannot activate the new target.
  Outside the player, Back acts once on KeyUp, only if that owner saw the
  initial non-repeat KeyDown. Repeats do not act; canceled or unseen releases
  do nothing. A held Back has no extra action outside the player.
  In the player, short Back also acts on KeyUp. Holding Back stops playback
  while watching. With a panel or menu open, it goes back one step on release.
- Back unwinds local layers first (dialogs, sheets, depth stacks, scope tabs),
  then focuses the global drawer on the current destination. From a non-root
  destination the next Back goes to Home; Back from Home follows the
  warm-player / activity-exit policy.
- Long localized text and 1.3× font scale must not clip or move anchors; every
  actionable element has an accessible name; status changes use polite live
  regions; loading, empty, error and recovery states are explicit.
- Static captures prove composition only. Motion, focus feel, readability over
  video, overscan and remote-repeat behaviour are physical-TV gates.

### Page motion

The player shares one linear master progress: Down 500 ms, Up/Back 400 ms,
reversing the same per-element windows continuously. Sections stay at their rest
positions; there is no full-viewport pull. Controls rise 96dp and fade (0–220 ms;
Program info fades by 140 ms). Details tabs rise
120dp over 120–420 ms; the whole details or schedule body rises 160dp over
150–480 ms, without column or row staggering. Exits use emphasized
acceleration, entrances emphasized deceleration. The clock stays pinned above
the dim; details clear it by at least 8dp. Tabs retain their horizontal 300 ms step.

The player keeps its Program info cue. The rail preview rises 120dp (0–200 ms);
tiles leave above the viewport (60–360 ms), fading by 260 ms. Its real schedule
headline alone peeks at 55% alpha on the rail keyline, then rises below the top
band (60–360 ms, emphasized (0.3,0,0,1)), no faster than the tiles departing above
it. The centered up affordance fades in over 300–500 ms (standard deceleration).
Scrims are stationary: constant gentle top gradient, details dim in 0–300 ms
(standard deceleration; linear crossfade from the rail veil), controls bottom
gradient out 200–350 ms linearly. No gradient edge travels with content.

Only the section at rest accepts focus. Departing focus and semantics drop
immediately, then details focus its first action (schedule: Now row), or the
invoking control/rail channel is restored after return. The rail stays expanded
and does not replay its sideways reveal. The departing details retain their
channel/event until return settles, then dispose; section 1 stays composed.
Opening side panels, dialogs, auto-hide and zap reveals retain their own motion.

## 7. Settings • sliding-depth navigation (Variant C)

Accepted 2026-09-15; static design in Penpot page
`411cd6b7-a446-8042-8008-a3866b9562cf` (contract board
`622ff396-eb20-80fd-8008-a3b20fa5b114`).

- One active list column; the next level is a read-only **preview** to its
  right. Entering a level slides the child into the active slot and moves the
  parent off to the left, dimmed to 0.25 (below the preview's 0.6) while it
  slides; once the slide settles it fades out, so no trailing edge rests beside
  the rail where its folder arrows would read as rail marks (owner, 2026-10-28;
  slide and positions unchanged). The container supports arbitrary depth and is
  reused by Archive folder browsing (§9).
- Shared-grid geometry on the 80dp shell: active column x130, width340; preview
  x562 (92dp gap), 432dp step. Playback and the warm scrim stay stationary; only
  columns move.
- Motion and emphasis follow AOSP TvSettings' two-panel transition: preview
  opacity 0.6; the slide is a long decelerating tween (1000ms, cubic-bezier
  0.18, 1, 0.22, 1); the column entering the active slot brightens 0.6 → 1 over
  200ms while the outgoing one dims. Headings are identical in the active and
  preview slots (no back chevron), so a column changing role never shifts text.
  Settled sibling preview switches crossfade different siblings overlapping at the
  preview slot (AnimatedContent fadeIn/fadeOut over config_longAnimTime, enter
  0.12,1,0.40,1 / exit 0.40,1,0.12,1, separate from the slide); push/pop never
  draws the same level twice.
- Level 1 uses standard TV list rows with meaningful icons; deeper levels use
  icons only when meaningful; second lines carry values/status, never
  descriptions of a submenu. Section headings group rows. Every row that opens
  a level ends in a chevron, with or without a leading icon, as Recordings
  folders do (revised 2026-10-23).
- Row titles wrap to a second line before they ellipsize. A choice is a row
  that opens its own level, with the current value as its second line; help for
  each option is that option's second line, and a switch's explanation is its
  own second line. On the root, Profiles shows the active profile name and
  Connection shows the first line of its overview status. A choice that cannot apply yet stays focusable but
  disabled, never opens, and says why as its second line (revised 2026-10-26).
- Up/Down browse; Right/OK enter a level; Left/Back return one level and restore
  the parent's item and viewport. Holding Left repeats that one level per key
  repeat, as AOSP TvSettings does (held Left at the root goes on to the drawer);
  a held Right enters one level only, because on the TV its repeats outran the
  new level and escaped to the tabs (revised 2026-10-23). Back follows the general
  release rule in §6; a held Left that leaves an editor stops there. Focus alone never commits a setting. Switches
  act in place; choice lists (e.g. App language) are a level, not a dialog, and
  OK on a choice applies it and returns.
- Entering a level again opens it on the row and viewport it was left on, as
  Kodi returns to a folder's last selected item, and its preview shows that same
  place. A row that is gone gives way to its nearest neighbour. The 64 most
  recently left levels are remembered while the app runs, across switches to
  other screens, but not over a restart. Choice levels always open on their current choice (accepted 2026-10-24).
- The profile chooser is separate from the edit list. It opens from Switch
  profile above Settings in the Full-mode drawer, or before Home/autoplay when
  the device is set to Ask at startup. The active avatar takes initial focus;
  the row scrolls when needed. Back restores the originating page or starts the
  last used profile at startup. Add profile reuses the guided name editor.
- **Connection** enters a normal overview (Status, Server, HTSP port, `Edit
  connection` with an edit icon). The edit action opens the existing secure
  editor as a dedicated flow; no inline text inputs, per-field rows or
  credentials in lists or previews. The overview and editor exist
  (`ui/screens/settings/SettingsConnectionOverview.kt`,
  `SettingsConnection.kt`); their visual presentation is still to be specified here.
- Cache clearing is one row action (title, size line, trailing delete icon);
  outcomes surface through the global snackbar, not inline paragraphs.

## 8. Global snackbar

Transient feedback has one owner: typed `Notice` and `NoticeCenter` in `:client`;
`NoticeFormatter` in `:presentation` owns copy and icons; `AppNoticeHost` in `:app` owns presentation.
Post notices, not Toasts, local snackbars or inline action-result labels. Persistent
status stays on its owning surface; a blocking failure uses `TvRecoveryOverlay`.
`TransientFeedback` static checks enforce the presentation/construction boundary
and reject raw DVR subscription-error names (use their shared localized label).

One passive host in the app shell, above ordinary destinations including playback;
independent dialog windows use the same center and deadline. **Bottom centre**, 28dp
from the bottom, content-sized up to 556dp (eight kit columns), 44dp one-line or
64dp two-line minimum. Kit appearance: `inverseSurface`/`inverseOnSurface`, 12dp
corners, no border, and the kit's dark/4 shadow (black: 15% opacity, 10dp blur,
4dp spread, 6dp down; then 30% opacity, 3dp blur, 2dp down). `labelLarge`,
16dp start/24dp end and 12dp vertical padding; optional 32dp
icon badge with a 16dp icon and 8dp gap. Details are ellipsized (two detail lines at
large font scale); the merged polite announcement retains the complete text.
No focus target, action or key interception. Notices keep the same fixed bottom
anchor when player controls appear, resize or disappear; they may temporarily
overlap the footer. Dialog-window hosts use the same fixed anchor.

FIFO with per-key pending replacement, at most eight pending entries and a 30s
pending lifetime. INFO displays for 4s, FAILURE for 6s, extended by accessibility
timeouts. Display waits for the resumed, focused window with no IME. Notices
survive navigation with one identity and deadline; context changes invalidate them.
Expiry never alters domain state or removes durable recovery content.

DVR successes come only from SDK server changes, including this client's actions;
command failures post a separate failure notice. Same-rule series scheduling groups
distinct entries within 2s. Individual DVR notices include the supplied subtitle
after the title when nonblank and distinct; grouped notices omit episode subtitles.
External removal of an archive recording is silent;
removing a scheduled entry announces cancellation. Connection loss is debounced 3s
after a Ready baseline, restoration only follows a posted loss, and login rejection
only follows Ready in the same profile generation. Startup and profile changes are
silent. Cache clearing and background-playback outcomes use the same center;
tuner loss and interruption are failures, limit expiry is informational.

## 9. Lists, cards, progress

- Rows and cards are TV Material `ListItem`/`Card` with library indication.
  The playing-item marker, shared by live channels/programmes and recordings, is
  three small animated sound bars in the existing neutral content colour and icon
  slot, with its existing accessible description.
  Animation is read in the draw phase, not row composition, and stays still when
  the system animator duration scale is zero. Pause and tuning keep their own marks.
  Recording and playing markers are separate data states shown by badge/icon,
  never by overloading focus or selection styling.
  The mark goes on the playing item, on the action that returns to it, and on
  the now-playing display (the drawer's now-playing line, the player's
  now-playing strip). Rows show it in their end column after the recording
  mark; picture cards and zap rail cards show it on a small plate in the
  picture's top-start corner, opposite the `● REC` badge (the Right now card
  keeps the two side by side, section 2); a channel's logo on the picture keeps
  out of both corners while their marks show (section 2); the Guide shows it
  after the title of the watched programme's cell, which follows the viewer's
  position under time-shift. It never goes on text that describes the focused
  item: Guide headline, Channels headline, Home On-now block, Recordings side
  pane and player info bar stay unmarked (decided 2026-11-18, issue #47
  follow-up; no TV, music or media centre app studied repeats it there).
  The mark never changes with focus, and items carry no separate "Full screen"
  hint: OK on the playing item returns to the player without retuning (#31),
  which TalkBack names as the item's click action, "Return to full screen".
  Only the Right now card words it, with the Full screen icon beside "Back to
  live TV" or "Back to recording".
  In context menus and on details pages it is the icon of Continue watching (and of
  Watch, Play or Resume when that leads to the playing item), without changing the
  action or button colour; menus draw no separate mark beside the title.
  Recording list rows show it independently of selection.
- Passive on-air progress on cards and rows is cyan and has no terminal marker
  that implies completion; watched progress (resume position) is orange, per the
  progress-colour rule in §2. The interactive playback timeline is a separate
  component with orange playback position.
- Unknown timing is shown as unknown; never interpolate across unrelated
  coordinates or imply seekability that is not verified.
- **Browse list edges** (owner decision 2026-11-21). The Channels list,
  Recordings Archive (active, preview and parent columns), Schedule and Problems
  lists and Settings depth lists run to the screen bottom. Browse lists use the
  same 80dp linear fade at both edges: the bottom fades while rows continue
  below, and the top fades only while rows have scrolled away above. The
  Material for TV kit uses bottom-only list masks; equal lengths follow the
  platform fading edge and other TV apps that fade at both edges. Once
  scrolled, the list uses the platform TV pivot: focus rests at 30% of the
  full list viewport when scroll bounds allow. Returning to the first row
  restores the resting line without oscillating across the boundary.
  `ui/components/ListEdgeFade.kt` owns the sizes, mask and scroll policy. The
  Guide keeps its own fades; modal side panels keep theirs (§10). The player's
  channel schedule keeps its 48dp top fade and the focus inset based on it.

### Channels • layouts, headline and backdrop

Visual baseline accepted for implementation 2026-10-04 after the coordinated
browse concept review, revised in the U4 polish rounds through 2026-10-21. View
options offer three layouts, in this order: **Immersive** (the default), **List**
and **Grid**. Grid is a wall of cards, without a programme headline or backdrop;
there is no programme-info switch. Immersive and Grid each keep their own
**Program art** and **Channel names** switches. Program art defaults on in
Immersive and off in Grid; Channel names defaults off in both. With Program art
off, cards (and Immersive's backdrop) use channel logos instead of programme art.
List always shows programme art (its pane picture is the point), so it has no
switch (owner, 2026-10-25). The switch sits below a divider under its own
heading, "Immersive options" or "Grid options", since it applies to that layout
only.

- The destination's name ("Channels", "Guide") is the header row's pane title
  for TalkBack. List and Grid also draw "Channels" as a static one-line
  heading in the Settings heading's `headlineMedium` and `onSurface`, at the
  header start on the content's leading edge (accepted 2026-11-22); Immersive and the Guide draw no title, as the drawer already
  says where you are (accepted 2026-10-24). Its Tags and View options buttons sit
  20dp apart on the header row at y28 of the 960×540 reference canvas, 24dp
  before the wall clock, which ends on the trailing inset. At larger text the
  header grows from its actual text measurements.
- Home, Channels, Guide and Recordings end their header row with the shared
  wall clock (owner 2026-11-21): time over date, centred on the row's centre
  line. The block may be taller than the 40dp row; it overflows the row instead
  of growing it, and never shrinks or wraps. Where the actions run out of room
  (the Guide with long labels), the Tags and Filter values share the cut by
  ellipsis; the date pill, View options and every icon keep their size, and no
  button leaves the row. The clock
  scrolls with its header and takes no focus.
  Header actions appear only when backed by working, authorized behavior.
- Every browse header icon button rests on a 40dp disc of `surfaceVariant` at
  40%; the Guide's date pill shares that fill. Focus keeps TV Material's focused
  container, content and scale. Tags always names its set: "All channels" on
  the resting disc, any other set in a `secondaryContainer` pill. Filter is an
  icon until a genre is chosen, then the same pill with the genre. Pills show
  the icon and value (cut at 160dp), and TalkBack reads the name with the value
  ("Tags, Entertainment"). The header has no scrim of its own.
  Over a programme picture, a soft fade baked into the picture's top end is
  only as strong as the date needs for 4.5:1 contrast; dark pictures stay unchanged.
- Tags opens the channel sets: the app's sets, a divider, then the server's
  tags. It shows only with a choice of sets, the same on Channels and Guide.
  Panels open on the checked entry; OK applies and closes, Back closes, and
  either returns focus to the button that opened the panel. A panel list fades
  only at its top; its bottom edge cuts the next row at full contrast.
- Live video remains behind the content under the shell-owned warm-playback
  scrim in §4. There is no duplicate screen-local video scrim or rail/list seam.
- The list's leading axis includes the shell's 24dp inset and a further 26dp,
  with its 12dp focus reserve inside that additional inset. Standard rows are
  340dp wide, with a 92dp visual gap to the passive headline pane at x562.
  At rest the first row starts at y100, 32dp below the header controls as in
  the Grid. The list's viewport begins below the header band, so scrolled rows
  fade out under its top fade before they reach the title (2026-11-21). Scrolled
  focus keeps the platform TV pivot measured from the screen top, so rows rest
  where they did and a cut row peeks into each fade.
  The list follows the browse list edges in §9, and its header and headline pane
  are outside the masks. Returning to the first-row boundary removes the top fade.
- Rows are the library's standard `ListItem`: native padding, height and growth
  at 1.3× fonts, with the logo on a 72×40 charcoal plate in the leading slot
  (4dp corners, aspect preserved, as the player's channel chip), native 16sp
  headline and the library's 12sp `bodySmall` supporting text, as on the channel
  cards, indication and focus scale. Rows are 4dp apart. The
  row is one D-pad target; the title is `[number]  [name]`.
- The supporting line is `HH:MM • programme title` for the **current** programme;
  there is no minutes-left label. Start time keeps its natural width and only
  the title ellipsizes, from real text layout. Unknown EPG shows the no-EPG label
  with no timing and no progress.
- Passive progress is a 2dp strip under the supporting line, spanning the text
  column, identical on focused, unfocused, playing and recording rows.
- The recording dot and the playing mark end the title line, in that order,
  and appear only when they apply; no slot is reserved for an absent state.
  The row has one recording mark (§2). They are decorative and non-focusable,
  and they shorten only the title.
- **List picture and headline.** The pane beside the list shows the same thing
  in every state, so nothing moves or resizes when playback starts or stops. At
  its top, level with the first row (y100), a 268×151 picture (the kit's
  four-column card; the headline below keeps to its width, so picture and text
  form one column) shows the focused programme's 16:9 artwork without the
  channel's logo. Without artwork, it is a logo card's picture: the
  logo on the logo cards' ambient colour from the logo, which here keeps its
  strength to the bottom, since no text sits on it. The headline that Immersive also
  uses hangs 20dp below it, start-aligned and at most 480dp wide. In the details
  page's order: an eyebrow with the 36×20 picon and `[number] [name]`, ended by the `● REC`
  badge when the programme or the channel records (§2), the title in the kit's
  32sp `headlineLarge` (two lines;
  `titleLarge` beside the list, so it doesn't compete with the rows),
  a supplied subtitle in `bodyLarge` (one line; absent subtitles leave no gap),
  the facts line with the age-rating box, the start–end time with a 160dp on-air
  strip, then the synopsis in the kit's 16sp `bodyLarge` (`bodyMedium` in the
  narrow column beside the list). Eyebrow, facts, time and Next are metadata in the
  kit's 12sp `labelMedium`. The list alone ends on a quiet
  `Next • HH:MM title` line, with the scheduled clock when that
  programme is to be recorded and its red dot once its own entry runs (pre-padding included). The lines form groups (accepted 2026-10-25): the
  eyebrow 2dp above the title, so it reads as the title's label, and the subtitle
  4dp under it; 12dp to the facts, with the time 4dp under them; 20dp before the
  synopsis and before Next. The Guide and Recordings share this headline.
  The synopsis takes up to three whole lines of the room left above the bottom
  safe inset (y512), and is left out rather than cut when no whole line fits.
  Without EPG the title reads the no-EPG label and the other programme lines are
  omitted.
- **List and Grid background.** Both use the plain browse background without
  a programme backdrop. Warm playback remains visible behind browse.
- The Immersive and List headline pane is passive and never an additional D-pad target. It fades
  through the shared focused-info change rather than hard-cutting as the browsed
  row changes: short enough that fast row-to-row browsing still feels immediate. Each
  state resolves its own EPG, so the outgoing copy keeps the channel it was written
  for. Missing programme metadata does not itself make a channel unwatchable. Do
  not add a persistent OK reminder. While the guide is still on its way, the title
  and time hold skeleton lines rather than claiming no EPG.
- **Immersive.** One row of 196dp compact cards, 20dp apart (the kit gutter),
  rests at the bottom of the screen with its first card on the x130 keyline. The
  row runs under the rail and the opened drawer to the screen edge. A card past
  the keyline is muted to 20%, and 12% in a row without focus, as a whole as it leaves, with the text on and below it hidden in any row, so its image doesn't compete
  with the rail's labels; Home's rows do the same. The same headline
  sits 40dp above the cards, with two synopsis lines and, last, the List pane's
  quiet Next line (trial 2026-10-22). Down stays on the row, Up reaches the header and Left at
  the row's start reaches the rail.
- **Immersive backdrop.** With programme art, the focused programme's
  picture fills the top-end corner from the screen's top edge, as the kit's
  immersive list does, under its cinematic scrim over the programme's ambient
  tint. Without art, the channel's logo colour glows from the top right over
  the logo's ambient tint, at the same strength as the picture's tint. With no
  usable logo colour the base stays neutral. The sharp 240×135 logo stands
  at the top end. The backdrop stays in place when the drawer opens; only the
  sharp logo moves with the content.
- **Grid.** Four columns of the immersive row's compact cards form a wall,
  without a programme headline or backdrop. The header scrolls away with the
  rows and returns at the first row, with no fade or scrim. At rest on the
  960×540 reference canvas, cards start at y100, 32dp below the header controls;
  scrolled focus sits at y48 while earlier rows are cut by the physical top
  edge. A partial row peeks at both ends where more rows remain. Card sizes
  and gutters are unchanged. Up from the first row reaches the header, Down
  returns to the remembered card, and Left at a row's start reaches the rail.
  An unavailable-tag notice keeps the header pinned and the notice clear of it.
- **Cards.** In Channels, programme-art cards darken towards their text with a
  linear scrim in the kit's colour (80% at the text, 95% at the bottom), and the
  channel logo stands over the art inside a soft dark halo. That scrim is baked
  into the card's bitmap, since live gradients over a dozen pictures were too slow
  on the G10. Logo cards use the logo's ambient colour. The player rail keeps the
  kit's card scrim.
- **Backdrop timing.** Every focus-following backdrop changes at once on a step
  from rest, as on the Google TV launcher; steps closer together than 300ms wait
  until focus has rested that long. It changes at most every 500ms, waits up to 2s for its
  picture and then fades in over the old one in 225ms, growing from 97% about its middle as on the Google TV launcher, so there is no dip to grey.
  While focus rests, the backdrops one step away along the row load unseen, so a
  first visit starts as quickly as a return.
  Before a session, saved logos can supply their stored colour for the backdrop.

### Guide and Recordings • browse cohesion

The shared-grid follow-up extends the 2026-10-04 visual baseline. Archive now
uses the depth model below; destination entry, scope selection, details-first
activation, DVR eligibility, confirmations and current-session guards remain.

- Headings share x130/y32 and scopes y80 on the reference canvas. Use native TV
  Material rows/cards and indication with reserved focus-growth space. Text scale
  changes the available rows/columns, never the native font sizes.
- Guide keeps its date and scope actions together with trailing focus clearance.
  Its header (pane title "Guide") holds the date pill, Tags
  and Filter 8dp apart, and View options, 20dp between the groups. Filter shows
  once the guide carries genre codes (or while a genre is chosen) and opens
  "Filter by genre": All genres and the genre families, each with its color dot
  while View options' Genre colors is on. The active genre's pill adds that dot.
  The passive headline of the settled programme (View options' Headline) sits
  below the buttons-only header row, bottom-aligned to the ruler gap and at most
  480dp wide. Its fixed height includes room for a subtitle under a one-line title
  without displacing the facts; that extra line scales with the subtitle's text
  style and top padding. The facts row reserves at least 22dp, growing with
  `labelMedium` line height plus the age rating's 4dp padding. The headline
  keeps a 12dp gap above the ruler, with no extra grid spacer; when hidden,
  clearance above the ruler reserves the now pill's upward overflow plus half
  the header button's growth at TV Material's 1.1 focused scale, rounded up to a
  whole pixel. There is no synopsis, and accessibility reads the
  headline after the buttons. With the headline shown, headline, ruler and grid
  drop below the header row by up to half a row, so the row the screen's bottom
  edge cuts shows its title and a third of the rest
  (`ui/screens/guide/GuideHeadline.kt` `guideHeadlineDrop`); hidden, they keep
  their place. A 104dp channel column and an 8dp gap lead into the
  timeline, which extends to the physical edge, with the ruler above the
  programme rows (`ui/screens/guide/GuideChannelColumn.kt` `guideChannelWidth`, `GuideChannelGap`).
  With channel numbers hidden and a logo on every channel in the list, the column
  is 72dp (the logo and its padding) and the timeline takes the rest; a channel
  shown by name keeps it at 104dp. Timeline content continues to the physical
  trailing/bottom edges and is simply cut there; only the edge beside the channel
  column (left in LTR, right in RTL) and the top edge under the ruler fade, over a
  local 48dp and only when more content exists there. Headers, controls and scopes remain clear.
  A programme that runs past the window keeps its real size, focused or not: the
  screen edge cuts its cell and title rather than the cell ending in a corner and
  an ellipsis there, and at the channel column the row's track cuts it square
  (under the fade when there is one). Only on that inner side does the title stay
  on the track and ellipsize, a focused cell's clear of the fade
  (`ui/screens/guide/EpgGridContent.kt` `contentStartInset`).
  Settled focused cells that fit remain inside the unfaded area; real data/history bounds
  must not imply unavailable overflow. Preserve physical Left earlier/Right later.
- At a terminal physical edge, reserve 8dp breathing room
  rather than letting focus touch the screen edge. This is blank spatial padding,
  not additional time availability. Ruler, cells and Now share its mapping;
  normal cells retain their full duration allocation. Apply it on physical right
  for LTR future bounds and physical left for RTL history bounds. Continuing
  edges retain overflow and the inner fade, and time capacity is not reduced a second time.
- Guide's continuous 2dp current-time marker paints above cells and their focus
  treatment using the same time mapping as event widths and the ruler. Its ruler
  marker stays visible during vertical scrolling; the line follows the local
  content fade (`ui/screens/guide/GuideViewport.kt:78-88`). In the ruler band
  the marker carries a fully rounded primary pill with the current clock time,
  and a time label the pill would touch is hidden rather than half covered. Each ruler time
  label starts at its half-hour's subtle boundary line, which runs the ruler
  band's height where that time's programmes start; the times share one
  baseline centered in the band. The band is `labelSmall` line height plus 4dp
  (20dp at default text size). The pill keeps its 4dp lift above the labels,
  drawing unclipped into the space above the band; its line starts at its bottom.
  Programme cells have no row track:
  they sit on the page like the channel tiles, one 4dp gutter apart across and
  between rows, so a schedule gap shows as nothing on air. A focused cell does
  not grow: it keeps its genre tint (or plain fill) and light text and gains a
  2dp `onSurface` ring in the small shape. A channel row with
  nothing to draw says why in one line, in a passive cell across the row: no guide
  data for the channel, no programmes in the window, partial or stale data,
  reconnecting, permission denied, server failure or an empty filter
  (`ui/screens/guide/EpgGridContent.kt:538-552`).
- Guide rows are dense list items. Dense rows (the default) are 40dp high and show
  only the title, as the ruler and headline carry the time; Regular rows (View
  options) are 56dp high and show the title and start time. Both scale with the
  font scale and grow to fit the channel header and the cell's text
  (`ui/screens/guide/EpgGridContent.kt` `guideTimelineRowHeight`). The header shows the channel
  number (`labelMedium`) beside a picon of at most 48×28dp, or beside the
  single-line `titleSmall` name when there is no picon or it failed to load
  (`:380-420`); never all three. Measure both header and programme typography
  when growing lanes; do not shrink fonts or distort logos.
  The visible time span adapts to measured labels (normally three hours, two
  with enlarged text). This does not change the three-hour acquisition window
  or the existing history/future availability policy.
- Recordings uses native growing rows, with date/duration/status below titles.
  Every tab and depth starts 32dp below the header controls, as in Channels.
  At default text size the headline starts at y100 and the list at y144 on the
  reference canvas, with room added for values or counts when shown. Passive
  recording and rule panes start at the list's top, before any date label.
  Folder previews keep their label on the headline baseline. Their entries
  share the first row's band at default Sort and Show, and stay in place when
  a values line moves the active list down.
  Archive, Schedule and Problems remain separate. Schedule and Problems are flat
  lists with full-row native focus clearance. Their group labels use the same
  list section style and spacing as the flat Archive list; Upcoming and Problems
  remain view headlines. Reserve trailing layout space so
  the complete focused shape remains at least 48dp from the physical screen edge;
  an unclipped shape alone is not sufficient. Preserve larger caller safe insets.
  There is no Continue watching tab (tried and dropped 2026-10-25: TV apps put
  continuing on a home row, and Recordings is storage, not activity); partly
  watched recordings carry their clock mark in the Archive.
- Archive shares Settings' depth owner, geometry, motion and parent restoration.
  One folder level is active; the right column is an inert preview of the focused
  folder's immediate children, or passive metadata for a recording. It is not a
  recent-descendant shortcut and never receives focus independently. Both preview
  forms are excluded from accessibility traversal as well as D-pad actions.
- OK/Right enters a folder. Left/Back returns to its parent and invoking row with
  the parent viewport retained. OK on a recording opens existing details; Right
  does not activate it. Details/confirmations return to the same recording. At
  root, Back reaches the Archive tab and Left reaches the drawer; Up from the
  first row reaches mode tabs without losing the folder location.
- Keep a 32dp level-heading slot above the rows, growing with text metrics. Root
  shows the current grouping; nested levels show their current folder. Do not
  add a focusable breadcrumb or duplicate Up action. Preview and active headings
  share geometry.
- Removed paths reconcile to a surviving ancestor; valid empty levels retain an
  explicit empty state and usable Back. Refreshes cannot steal focus from tabs,
  the drawer or a dialog. Rendered-visit ownership and permission to request focus
  are separate; departing visits cannot reconcile the shared navigation state.
  Folder identity, recording order and permission/session fences
  come from the existing domain/SDK owners.

## 10. Player

Player chrome owns its gradients. Play/Pause and seek semantics, programme
window, timeshift and recording-marker behaviour follow the playback safety skill;
only the colour and indication rules above apply here. Remote keys follow §6 and
"Key cycles, Back and auto-hide" below.

### Player chrome (revised 2026-09-30)

- The top band shares the clock's center line. The live identity stands at the
  58dp keyline; as the channel rail rises, its logo and name move separately
  into the now-playing strip. The plate follows the logo, and the strip's labels
  follow the name's first baseline until they arrive. The motion reverses from
  its current position, including when the chrome fades before the rail closes.
  The strip keeps the watched channel above the rail, with its current programme,
  playback marker, and progress.
  Without a logo the identity's name starts on the keyline and the strip keeps
  its decorative number plate. The up affordance is centered above the rail;
  the clock is at the trailing edge. Programme details do not show a now-playing strip.
- Live TV and recordings share one chrome with four modes: hidden; the passive
  **Banner** (clock, info bar, timeline; its contents do not take focus); the **Banner step**
  (a quick step's preview inside the Banner, without a thumb); and the
  **controls** (the Banner's layout plus a focusable seekbar with thumb and the
  action row). Banner to controls is layout continuity: the info bar and timeline
  stay, the group rises by one action row and the action row fades in; the bar
  keeps its right end and grows left over the Banner's state glyph with the rise.
  Reveal motion starts after the first frames. Hidden chrome is not kept composed and
  nothing animates while idle.
- Keys follow §6 and TV-PC: Center toggles pause and shows the Banner, which stays
  while paused; where live cannot pause, Center shows the Banner with the reason.
  Left/Right step inside the Banner; Up/Down open the controls; Back hides one
  layer at a time (the Banner too, also while paused) and then closes. Entering
  the player or a zap shows the Banner; it hides 5 s after the tune's first
  presented frame (a positively audio-only service lets its playing state stand in).
  A recording's Skip offer can take focus over the passive Banner without delaying it.
- The shared wall clock stands alone at the top right over its scrim, where it
  stands on the browse screens: its block is centred on the header band's centre
  line, which the identity shares. Live TV puts the trimmed picon in a 72×36dp
  box on the 58dp keyline, with the channel 20dp after it. The channel is a
  single 24sp line: the number is regular at 80% on-surface and the name is
  medium at full on-surface. Without a picon the text starts on the keyline.
  The channel-number plate uses the same logo and type and settles on the
  identity, and both the identity and strip fade under number entry. The layouts
  mirror in right-to-left locales. A recording replaces the channel lockup with a library symbol
  or, while growing, a red recording mark. Its headline is `Recorded <date>`
  or `Recording until HH:MM`; the unnumbered channel sits below it when its name
  is known, even if the channel no longer exists on the server,
  on the same baselines as the clock's time and date.
- The info bar's artwork tile is 196×110dp (three grid columns), 8dp corners, and
  takes no focus. It shows the programme's artwork with the channel's logo in
  the picture's own corner (section 2), so the channel reads beside the
  programme as well as in the top identity; without one, and while it
  loads or fails, the picon stands centred on the channel's own colour fading down
  to the darkest surface, the same ground as the rail preview's hero
  (`ui/player/ProgrammeHero.kt`). Without a picon the fade is neutral and holds the
  channel number. A missing programme reads `No program information` here and on
  the rail's cards.
- The programme block has four lines that keep their places whether they have
  content or not, so nothing moves between programmes. It is bottom-aligned with
  the fixed-size card and may be slightly taller. The lines are a metadata row
  (live: programme times and genre; recordings: `Ends at HH:MM` when known,
  or the recording's time range while growing), the title,
  the subtitle, and Next. A recording's episode stands under its title
  and its last line stays empty. The spoken description includes the subtitle
  and a finished recording's displayed playback end. Nothing in the info bar shows tuning or
  buffering.
- When a recording's Banner has a Skip offer, its metadata, title, and
  subtitle leave a 20dp gutter before the focused button. The room stays
  reserved until that Banner leaves, even if the offer goes away first. The
  controls use the full width.
- The programme block groups its title and subtitle closely: 4dp from the
  metadata row to the title, 2dp from title to subtitle, and 8dp before Next.
  The metadata row's text is followed by passive compact outlined StatusBadges for resolution and declared scan type,
  the decoded audio format and layout, and AD for the selected audio-description track, in that order.
  Resolution, scan and audio format follow the decoded stream, including mid-stream changes. Its text
  ellipsizes before the badges; the badges keep their width, with a 12dp gap after the text and 6dp
  between tags. Without EPG they start on the title's left keyline, without a leading gap.
  The tags have no fill: a 16dp box, 4dp corners, 1dp outline at on-surface 40%, 5dp horizontal
  padding, and label-small text in the eyebrow's own colour. They are centred on the eyebrow
  without changing any line's height, and leave
  the behind-live distance its reserved room when it shares this line. The info bar announces
  these facts together; the badges are not focusable.
  The live subtitle uses body-medium type; Next and recording episodes use
  label-large type, retaining their medium weight for scanning. Recordings retain the
  same overall block height with the 8dp gap before their empty final line.
- The timeline row is `[state] [start] bar [end]` and nothing else. The label boxes
  have fixed widths (measured once per player kind from tabular-digit templates),
  the end is end-aligned on the content edge, and the bar never moves within a
  layer: not while tuning, stepping, scrubbing, ticking, falling behind live or
  losing EPG.
  - State: the Banner shows a passive play or pause glyph left of the start label.
    The controls have none; the bar grows left into that space as the controls rise.
  - Live with EPG: the bar is the current programme between its start and end clock
    times. The rewindable span and live edge are drawn on the bar; within the 5 s
    live-edge tolerance, or while the server confirms playback at live despite
    decoder latency, the fill meets the edge. Paused playback and previews keep
    their sampled or target position.
  - Distance behind live: at the live edge the chrome draws no status, neither
    `Live` nor a placeholder. Behind live, also while paused, the explicit label
    (`3:23 behind live`, localized) stands in the bar's timeshift colour directly
    above the end clock, flush with its right edge and 8dp above the row, on the
    height of the info bar's last line. It is an overlay: no row of its own and no change to any
    resting bounds. Its fixed box is always reserved, so the last info line (and
    the feedback line) ends before it whether or not it shows. While the step
    readout overlaps it, it is not drawn. The reserved width includes the localized
    wording and an hours-length duration at the current font scale.
  - Live without EPG but with timeshift: the bar is the local-clock half-hour slot
    (`21:00`–`21:30`) with the buffer as its available span and the same distance. The
    slot is never programme information: no title, no Next, no record or details
    target. Without EPG and without timeshift there is no track.
  - Recordings: the start label is the playback position, never a step target; the
    end is the length. Completed recordings have no remaining-time label; their
    information row shows `Ends at HH:MM` when known. A growing recording shows its current
    length and the same `3:23 behind live` annotation above it when behind its
    recording head; the red mark in the top identity names it. At the head the annotation is hidden.
    Without a known length there is no end or behind-live annotation.
  - A zap shows the new channel's airing programme (bar, title, Next) from the
    channel change until the committed programme window resolves; only a pause or
    a timeshift command ends that. A change of axis snaps, so the fill never slides
    back or drops to zero. While timeshift is available or expected and timing is
    momentarily unknown, the row holds what this live request last presented; with
    nothing held it is an empty track without a distance, never a borrowed
    broadcast axis or a live claim.
- The step readout is an opaque chip at the target. It shows the target (live:
  distance behind live; recordings: position) led by rewind or fast-forward from
  the step's net movement, and `▶ Live` when the target is the live edge. In the
  controls it sits 8dp above the thumb and the info bar fades; in the Banner step
  there is no thumb, it rests on the bar row and the info bar stays.
- There is no Go live control: stepping or scrubbing forward reaches live.
- The action row is Play/Pause and Stop at the start, followed by Skip when
  available in a recording, the centered `⌄ Channels`
  hint, and Audio, Subtitles, Info and Settings at the end
  (`ui/player/PlayerActionRow.kt`). Audio shows only with more than one audio
  track and Subtitles only with a subtitle track to choose besides Off, as the
  playback options decide; each opens that short list (§10 Modal side panel),
  is announced with its name and current choice, and closing the list returns
  focus to it. Info opens the programme details, and closing them returns focus
  to Info, also when the INFO key opened them.
  Live TV adds Record after Stop. When red (scheduled or recording), it asks before canceling or stopping when allowed, and otherwise opens its details.
  Controls focus starts on Play/Pause. Seekbar: Left/Right scrub, Down to the
  last focused action. Actions: Left/Right along the row without wrapping, Up to
  the seekbar; in live TV Down opens the channel rail. Center toggles pause on Play/Pause
  and the seekbar. Where live cannot pause (no grant, timeshift off) Play/Pause
  is dimmed but focusable and states the reason in the timeline feedback line.
  Above a recording's markers, Up from the seekbar opens the markers and Up again
  closes them. Recording markers include scene boundaries and both endpoints of
  commercial-break and cut intervals, plus chapters stored in the recording file
  when Tvheadend supplies no commercial-break or cut intervals. Selecting a marker
  seeks to it. Automatic skipping follows the playback options, not the markers row.
- In recording controls, Skip stays after Stop throughout the lead-in or until
  an ad break's skip landing, even after the prompt is dismissed.
  `Skip to program start` lands at the start of the program; `Skip ad break`
  uses the configured ad-break landing. If Skip disappears while focused, focus
  returns to Play/Pause without toggling playback.
- The controls leave over 200 ms (standard accelerate), 100 ms when a modal
  layer replaces them.
- Numeric entry is a state of the top identity's place: the identity's chip,
  the typed digits and the destination's name on one line, with the identity's
  start edge, top edge and height at every font scale (the digits share the
  name's style). The chip holds an empty tile while pending or for `No channel`,
  and the match's picon; a logo-less match leaves it empty, its number standing
  once, in the field. The digits stand right-aligned in a field sized for the
  lineup's longest number (at least three digits), starting where the identity's
  text starts; the name follows one space later, one line, ellipsized within the
  identity's text width. A plate grows out of the content into the identity's
  top edge and height (300ms, emphasized decelerate), as wide as the entry's
  content; it never shrinks while the entry is open, and its end grows only when
  the content needs it. The plate is a style that changes only colours: dark
  (shipping; dense dark panel, tile fades from behind a picon), light (a light
  container with dark content and a soft shadow) or none. Each new digit pushes
  the earlier ones start-ward by one digit while it fades in at the end (150ms);
  each digit keeps its own push and fade, so a digit during any of this motion
  carries the others on from where they stand, never restarting the plate.
  Destination changes cross-fade in place. Commit slides the channel's own number
  (`01` settles as `1`) and the name into the identity's rest alignment while the
  plate recedes (200ms); cancel fades the content where it stands while the plate
  recedes. The entry is announced politely once per change
  (`12, Harbor Sport HD`, `999, No channel`), not per frame and not while it
  leaves. Entry keeps the
  chrome it interrupted: controls or Banner stay up, the identity fades out under
  the entry, is not read out meanwhile, and fades back in place when the entry
  leaves, without the chrome travelling. The root takes the keys during entry,
  and focus then returns to the control that had it. Entry never reveals hidden
  chrome; the entry then stands alone at the same spot. Tuning never waits for
  animation. An unknown number shows `No channel` for two seconds before
  dismissal; it has no shake, flash or success-style confirmation.
- Tuning and buffering show as one thin ring centred over the video, without a
  panel, scrim or text: 44dp, plain white 3dp stroke with no outline, 180 ms fade. It
  appears after 500 ms of an owned tune that has not presented and after 1 s of
  continuous buffering, identically in every chrome layer, and layer changes do
  not restart the delays. It is not focusable, moves nothing, is not composed while
  idle and yields to the centre message of unavailable channels and failed tunes
  and to the recovery presentation. A paused player with hidden chrome keeps a
  small chip at the bottom left (`❚❚ −3:23`, `❚❚ Live` at the live edge).
- Accessibility: the ring announces `Tuning` or `Buffering` once per start as a
  polite live region; playback state and the live state are polite live regions
  that announce each change (paused, playing, live, behind live) once, never the
  ticking number, and the live state is announced at the live edge although nothing
  is drawn there. Each clock is spoken once per layer. Progress semantics sit on
  the track and exist only in the controls.
- Scrims cover only what the chrome needs. The bottom scrim belongs to the footer:
  clear 56dp above its first line, 0.60 black at that line, 0.80 52dp further
  down, 0.92 at the bottom edge; it rises with the footer when the controls open.
  The top fade behind the clock is 112dp (0.64 at the edge, 0.40 at 56dp). The
  quick-zap tray keeps its own bottom-anchored scrim.
- Action controls are 48dp. The reveal alpha is part of the focus-emphasis layer,
  whose expanded bounds keep native focus growth uncropped mid-animation.
- Channels rows and quick-zap cards share neutral content-colour play/pause
  markers; an indeterminate spinner occupies the same slot during an owned tune.

### Key cycles, Back and auto-hide

- Outside the player, every local Back owner consumes KeyDown and its repeats,
  then acts once on the uncanceled KeyUp of a press whose initial KeyDown it
  saw. An unseen or canceled release does nothing; holding Back has no extra
  action. Each layer keeps its existing return destination and focus restoration.
- The Compose key dispatcher owns every player key. The `PlayerView` runs with its
  controller off and is neither focusable nor clickable
  (`ui/player/PlayerVideoSurface.kt:84-89`).
- A key that reveals the controls, peeks the Banner, opens the channel drawer,
  Info or the playback options begins an opening cycle for its key code. The
  first non-repeat KeyDown acts once; repeats and the matching KeyUp are
  consumed, so they can neither act again nor move focus inside the layer that
  just appeared (`core/PlaybackKeyPolicy.kt:103-125`,
  `ui/player/LivePlayerLayerState.kt:293-299`). Stop with no active target
  uses the same suppression (`ui/player/PlayerStop.kt:71-86`).
  In the player, a hold stops playback while watching, including with controls
  showing. With a panel or menu open, it acts as one short Back on release.
- Hidden-chrome keys (`core/PlaybackKeyPolicy.kt:191-277`): Center, Enter and
  Numpad Enter toggle Play/Pause and reveal the controls on recordings and on
  live with Pause available; where live cannot pause they peek the Banner with
  the reason. Up and Down reveal the controls without changing playback.
  Left/Right step on recordings and on live with timeshift, and pass through on
  live without it. Info opens Info; TV Contents Menu, TV Number Entry and
  Bookmark open the live channel shelf and pass through on recordings.
- Short Back acts on the topmost foreground layer, in this order
  (`core/PlayerBackPolicy.kt:60-79`, actions `:99-122`): confirmation, Info,
  the Audio/Subtitles quick list (restores the earlier selection and closes),
  options detail (returns to the options root), options root, numeric entry
  (clears it), channel drawer, recovery, terminal error, controls, pending seek
  preview, dispatched seek preview. With no layer, Back hides the Banner
  when it is visible and otherwise closes the player to warm browse. A pending
  step cancels; a dispatched one only dismisses its feedback and claims no
  undo. Recovery and terminal-error Back close the player at once. Short Back is
  not Stop. Holding Back stops playback while watching, including the passive
  Banner, paused label, controls, seek feedback, recovery and errors. Stats is a
  passive, non-focusable overlay below every player layer; it never changes Back
  or remote-key handling. Its Off, Stream path and Stream path + debug details
  levels are shared by live and recording players for the app process, off after
  a cold start, and are not saved in settings. The compact stream path shows
  observed problems first: a row with growth in the last minute reads only that
  count and one related value, and the header then says "last 60 s" until the
  minute ends, with or without a new observation. Debug details add raw source
  and timing evidence. While the lower chrome (controls or Banner) is drawn, in
  live and recording playback, the debug level draws only the compact stream
  path card, because the lower chrome's programme rows reach into the debug
  card's height; the full card returns when that chrome is gone and the level
  stays. The options sheet and Info without the controls under them, Skip and
  number entry over hidden controls keep the full card. While the channel
  drawer is open the card is not drawn at any level, because the drawer's
  browse surface and info strip take its place; it returns when the drawer
  closes.
  While a live channel is unavailable the card is not drawn, whatever layer is
  open; the channel message's faint detail line carries the Stats text instead.
  After a failed playback that is the raw failure rows, after the player's own
  error and without repeating its error code. For any other condition it is the
  Tuner and Tvheadend rows that still have data, without flags, and debug
  details add the tuner and server-queue rows. The full-screen live and
  recording recovery messages carry the raw failure rows the same way. With
  Stats Off all three messages are unchanged.
  With Info, schedule, options, number entry, the channel drawer, recording
  markers or any dialog open, a hold acts as one short Back on release.
- Controls auto-hide only when they are visible, playback is playing and ready,
  and the player is stable (`core/PlayerAutoHidePolicy.kt:18-25`). A pending
  seek, a modal layer, recovery and an actionable error each prevent it. The
  delay is 5 s (`ui/player/LivePlayerLayerState.kt:22`,
  `RecordingPlayerScreen.kt:101`). Auto-hide never reveals anything.

### Retained programme history (revised 2026-09-22)

- On app start or entry from another destination, Guide opens near Now on the playing channel,
  or the last channel focused in Guide when playback is absent or outside the active
  group. With neither available in the group, it falls back to last played, selected,
  then the first channel. It keeps the group and genre filter, not the remembered time.
  When the playing channel is in the group, focus lands on its programme airing
  now so Up and Down move straight to neighbouring channels. If the listings
  arrive after the viewer has moved to the header, focus stays in the header.
  Changing groups within Guide likewise prefers the last focused Guide channel over
  last played when playback is absent or outside the new group. Rail trips within
  the same destination and closing panels or details keep the exact spot. Live-player
  Back keeps its return target; recording-player Back restores the programme, time
  window and channel viewport left in Guide. Guide permits navigation into the preceding six hours of
  retained programme metadata. Left/Right navigate programmes; Up/Down preserve
  the time anchor; Now returns to the current schedule.
- Short OK in the Guide opens details by default. In Settings → General →
  Program selection in the Guide, *Start watching* makes short OK on a programme
  airing now act like Watch. Past and future programmes still open details.
  Hold OK or press Menu for the context menu, including Program details.
- Past programmes use SDK-owned display history. No historical coverage request
  or fabricated event fills missing data. History accumulates from received EPG;
  a cold start or new session may have none.
- Timeshift programme lookup includes that history, so an expired live-schedule
  event can still label buffered playback. Programme metadata alone does not
  establish that video remains rewindable.
- Historical-only events cannot authorize programme recording or live watch
  actions. An independently available DVR entry may still provide recording
  playback. Pending recording confirmation/configuration is revalidated against
  current live metadata, and old-session details close when ownership changes.

### Quick-zap cards (accepted 2026-09-21, rail revised 2026-10-10)

- Use the compact channel-card anatomy: 196×110dp at default font scale, a
  centered picon on the channel's own colour fading down (the artwork tile's
  ground; a card without a picon stays neutral, and cards show no programme art)
  without the kit's text scrim, the playing mark and the `● REC` badge in the
  picture's top corners (§2, §9), the current programme title as the main line,
  `<number> <name> • Nm left` below it, and a 2dp cyan progress strip. Use TV
  Material `CompactCard` indication; card height grows with localized text scale.
- The rail follows the kit's immersive list: focus stays on the first slot and a
  preview of the focused card stands above the rows, its text on the start
  keyline and the programme artwork trailing on the text's last line. Single
  Left/Right steps fade the preview through (out 75 ms standard accelerate, in
  150 ms emphasized decelerate after 50 ms); while Left/Right is held it is hidden
  and returns 250 ms after release. The preview always describes the focused card. Reopening previews the remembered card from the
  first frame.
- Two rows (the current implementation, `ui/player/PlayerChannelBrowser.kt:82-111`,
  and still a trial against an in-place rail; roadmap U1 decides): the first is
  titled with the active channel group (or All channels),
  the second is Recent channels and is absent while empty. The quiet row's title
  shrinks to title-small at the passive alpha and its cards dim to 40%; Down and
  Up change rows over 410 ms and each row keeps its card and viewport. Up from the
  first row returns to the controls. The top band's centred up hint names what
  Up leads to: Back to TV on the first row, the first row's title on Recent; the
  label swaps with the browse fade through (90 ms out, then 210 ms in).
- Short OK tunes; holding OK opens the programme details as a full-screen
  two-column dialog that fades in and out, without tabs or the up hint, and only
  Back closes it. It is the browse details page in every position, size and type
  over the video and its scrim. Beside the information it frames the programme's
  artwork as the grid's four-column card (268×151dp) on the end keyline, its foot
  on the information's last line, or the channel's colour with its picon; the
  title stops short of it as beside the browse logo, and the About card keeps its
  browse width. The playing channel's own details draw no art, the video being
  their backdrop. This is the rail's exemption from the context menu: the dialog already
  leads with the menu's order (Watch, Record, Show in Guide), so a held OK still
  lands on Watch.
- While the controls show, the closed rail peeks: the footer stands 14dp higher
  and the top 24dp of the cards show at the bottom edge at 60% of the action
  row's emphasis, under the `⌄ Channels` hint, which stays. The peek fades in
  with the action row and leaves with the controls; it never shows with the
  Banner. It shows the cards the rail opens on and is the rail's start position:
  Down raises those cards and uncovers the row title and preview above them, with
  no separate sheet. The peek takes no focus, has no semantics and never animates
  while idle (the playing card's sound bars start once the rail opens). First
  entry focuses the playing channel (or a deterministic available fallback).
- Re-entry restores the last browsed card and persistent viewport, keeping a
  middle/right card in its screen position rather than snapping it left. Scroll
  only enough to bring an offscreen target into the safe area. An external channel
  change while closed reanchors to the confirmed playing channel; a delayed
  confirmation of the rail's own pick does not erase subsequent browse focus.
  Temporary loss of playback confirmation preserves both browse and local-pick
  identity. Missing anchors fall back to playing, selected, then first available
  channel; focus alone never tunes.
- Opening slides the cards into the bottom third while player chrome slides up
  and fades away in the same transition. Closing reverses it. Invisible chrome
  and peeking cards cannot own focus or accessibility actions.
- The row viewport spans the screen width. Horizontal safe insets are **content
  padding**, not a clipping container: neighboring cards remain partially visible
  at either screen edge, while focused cards stay inside the safe area with room
  for native focus scale.
- Selecting another channel keeps the tray, focused card and scroll position.
  Back, Up from the first row, or selecting the confirmed playing channel returns
  to its origin: bare picture for a remote shortcut used there, otherwise player
  controls and the invoking action. The tray does not auto-hide during zapping.
- A confirmed external change while the tray is open (a completed numeric tune)
  never moves browse focus; it reanchors the tray when it closes. Digits,
  unconfirmed tunes and re-confirmation of the same channel do not reanchor.
- Back from a live player opened from Channels focuses the playing channel's row
  (after CH+/CH-, numeric or tray changes), skipping the first-entry scope tabs.
  Back to the Guide focuses the programme airing now on the playing channel, in
  a window at the current hour, not the programme used to open playback; a
  channel without current EPG uses the guide's nearest-row entry rule. Neither
  changes the selected group: outside it, Channels falls back to the row that
  opened the player, then the first row, and the Guide keeps its prior position.

### Modal side panel (accepted 2026-09-25)

- Player options and programme info float as one panel:
  320dp wide (programme info 400dp), inset 24dp from the end, top and bottom
  edges, 16dp corners, 20dp padding and a level-3 shadow, over a 60% black
  scrim.
- A scrolling list fades out over its bottom 128dp only while it can scroll
  forward; the focused row stays above the fade.
- The Audio and Subtitle short lists: focus switches the track after 300 ms,
  OK keeps it and closes, Back reverts, and the list closes 5 s after the last
  key and keeps the track. Menu opens the full panel.
- A choice the player remembers for one channel or one recording lists
  `Default (<the setting's current value>)` first; choosing it forgets the
  choice, and the item follows the setting again. The recording player's
  options carry Ad breaks this way (Ask, Skip automatically, Off), remembered
  per recording and per connection. The row stays in the list for a recording
  without marked ad breaks, dimmed and out of the focus order, reading
  `None marked`; it opens once marks arrive.
- For a finished recording with lead-in padding, `Skip to program start` is
  offered when playback naturally enters the lead-in, including when opening
  or resuming there. A deliberate seek into the lead-in does not offer it.
  The lead-in is never skipped automatically, regardless of the Ad breaks
  setting. Playback → Recording marks can turn off the program-start offer
  without removing Skip from the controls. The prompt takes focus after the
  first frame: OK accepts it, and Back dismisses it before the Banner.
  At the trailing side of the Banner, the focused button ends at the info
  bar's bottom edge for a finished recording. For a growing recording it
  clears the behind-live box by 8dp, even when that label is not drawn. It
  moves to the trailing bottom corner as the Banner leaves.
  Opening the controls with Up or Down passes on the current offer, even
  if playback is paused. Skip remains in the control row while the position
  is in the marked span. An offer that arrives with the controls already
  open waits until they close.
  Each skip prompt has 10 seconds of shown time. The countdown pauses
  behind Info or options (including quick lists) and while playback is
  paused, buffering, or unseekable, then resumes with the time left.
  The program-start offer holds
  back an overlapping Ask ad-break prompt. Dismissing it lets the ad-break
  prompt appear; accepting it can land inside the break, which then gets its
  own offer in Ask mode.
- The Subtitles list of an item with subtitle tracks reads `Default (<the
  Subtitles setting>)`, Off, then the tracks, and checks exactly one row:
  Default until the viewer picks Off or a track, even when the setting itself
  shows a track; the header names what is shown. A pick on a live channel is
  remembered for that channel and connection, like its audio track, and comes
  back when exactly one track matches it. A recording remembers its own audio
  and subtitle choices for that connection, including Automatic and Default.
  Without its own choice, it follows the live choice for its channel, if known
  and applicable, without changing what either item remembers.
- The live player's options carry Stream profile after Display mode:
  `Default (<the connection's profile>)`, then the server's profiles in the
  server's order, labelled as in Settings. A pick is remembered for that
  channel and connection and tunes the channel again at once when the profile
  it would send changes, which drops that channel's timeshift buffer. A
  remembered profile the server no longer lists is not sent; the channel
  follows the connection's. While the server's profiles aren't available the
  row is dimmed and out of the focus order and reads why, as in Settings. The
  options, and with them this row, stay reachable on a channel that failed to
  play, and a pick there always tunes it again, so a profile that broke a
  channel can be taken back. The recording player has no such row.

### Context menus and dialogs (accepted 2026-10-15)

The live player's Schedule action opens a 480dp right sheet using the playback
options frame, without dimming the remaining picture. Once the app has left
setup and startup, GUIDE opens the Guide and DVR opens Recordings, including
from either player with playback options or a quick list open. While the drawer
has focus, either shortcut enters its page, even if the drawer already previews
it. OK on Guide or Recordings also enters that page. Once inside the page,
pressing its shortcut returns to full screen on the current channel or recording
without restarting playback. If nothing is playing, focus stays put. Browse
confirmation dialogs keep focus. Back still unwinds the usual layers.
TV starts live TV on the last channel from every screen and does nothing in the
live player. Each shortcut consumes the whole press, including repeats and release.

The recordings player has no Schedule action. The reusable column owns no tuning or
playback: its caller supplies events, viewer position, recording marks and actions.
The sheet header carries the picon, the `channelTitleText` title in the options
sheet's `titleLarge` and the clock in `titleMedium` at the tertiary alpha, on the
rows' text keyline. Rows are standard `ListItem`s with library focus defaults. A
programme's 80×45dp `ProgrammeArtwork` sits at the row's trailing end; most
programmes have none and show nothing there (the header already names the
channel), so times and titles start at one x in every row without an empty slot,
and the trailing slot keeps the picture's height so rows stand equally tall. A
16sp `titleMedium` headline with the start time in its own measured column and
the one-line title, and a 14sp `bodyMedium` supporting line under the title, in
the list item's muted supporting tone (behind live included), with
the time facts first and the category last, so an ellipsis cuts only the
category: until • time left, behind live in the player bar's wording and
live-edge tolerance (the viewer's row only), Ended, or the duration, then a
failed recording, then the category. The channel rows' 2dp progress strip follows. Recording marks are the rows' shared dots; failed
recordings use the error mark. There is no playing mark: orange viewer progress
and initial focus name the viewer's programme, cyan progress the one on air.
A programme counts as ended once it ended before the viewer's position (the
wall clock when the channel is not being watched): it says Ended and steps its
headline back to the secondary alpha. Programmes between a behind-live viewer and
live keep their duration, undimmed and without a strip. Day tabs follow
focus above one continuous list, and the selected day's tab is brought whole
into view wherever the list or the tabs moved it; later days start under a sentence-case
`titleSmall` date over a divider, and gaps (time column plus "No program
information until …") are passive rows in the secondary tone, as is the end line.
The list runs to the sheet's bottom edge with the shared bottom fade and its
own 48dp top fade and focus inset. The focus inset includes the one-row top
overflow, keeping the row above focus clear of the fade. While nothing has
loaded, skeleton tabs and rows hold focus and announce loading; offline uses
the shared programme status line with Retry.
OK opens the shared details page; Menu/hold OK opens the shared context menu.
Back from details restores the source row and keeps the row the sheet opened on. From a
browsed list row other than the opening row, Back focuses the selected day's tab without moving the list. From the
opening row, the opening state or the tabs, Back closes the sheet and returns
focus to the Schedule action. A held Back acts once. Focusing another day
tab still jumps the list to that day. Remote
INFO and channel-rail shortcuts return to the layer from which they opened:
bare picture stays bare; visible controls return with a fresh auto-hide timeout.
A fresh visit starts at
the viewer's programme. The panel pauses controls auto-hide; channel keys and
number entry dismiss it. Opening it asks for the channel's guide as far as the
Guide reaches (seven days); while that request runs and coverage stops short, the
list ends on a loading line instead of its end line, and the days the server holds
appear as tabs. Loading holds focus until rows arrive; empty data offers
Close; stale data remains visible with Retry. Only history overlapping the known
timeshift window is listed; this display estimate is not a seek grant.

- **Context menu** (hold OK or Menu on any card; the player's channel rail opens
  the programme details on a held OK instead, see Quick-zap cards): full-screen, opaque app
  background, rail hidden. Kit Two Column / JetFit more-options layout: item
  card 268dp left, 268dp WideButton column right, columns top-aligned, the
  container centred. Channel and programme menus share one order on every
  surface (Channels, Guide, airings): Watch, Details, the recording action,
  Show in Guide, so a held OK always lands on the same action. An ended
  programme whose recording the SDK admits for playback adds Play recording
  right after Watch, as on its details page. On the watched channel, the
  programme at the viewer's position, and while behind live also the one on
  air, offer Continue watching in Watch's place, with Watch live right after
  it while behind live; a playing recording's menu offers Continue watching in
  place of Watch, Resume or Play, and never Watch live. An action that
  needs a confirmation closes the menu for good; Keep, Cancel and Back return focus to the originating card. Details
  opened from a menu return to the card on Back, never to the menu.
- **Prompts and confirmations:** both cards sit centered over a 60% black scrim,
  drawn in the window so the screen beneath stays visible. The choice determines
  the layout: two buttons in a row for a yes/no confirmation, stacked buttons for
  choosing how to do something. Full-screen pages are reserved for heavy
  operations with progress, such as the server switch itself.
- **Confirmations** (stop, cancel, delete or remove a recording; delete a folder's
  recordings; switch or remove a server connection): a generic question as the
  headline; a panel naming what is affected (programme with its picture or channel
  logo, channel number and name, air time; folder with recording count and size;
  server with account and address); one sentence stating the consequence; then
  the button row. The safe choice comes first and is focused; Back equals it;
  Left/Right move between buttons; Up/Down do nothing. The panel is not focusable
  and is read as one description. Only the panel is tinted, from the picture,
  else the channel logo, else not at all. The card is 400 dp wide and widens in
  4 dp steps up to 568 dp only to avoid a single word on the last line, a name
  over two lines, or a wrapped channel line. The panel adds a recording-profile
  or owner row only when the same broadcast has other active recordings; the
  owner row is left out when the recording belongs to the signed-in account.
- **Playback choice** (resume, watch from beginning, watch live): a 400 dp card
  with the picture on top, the channel line, the title, and for a running
  recording its status line and bar; full-width stacked buttons, the first
  focused; Up/Down move and stop at both ends; Left/Right do nothing; Back closes.
  Each button shows when the programme would end if started that way, appended
  quietly to its centered label; the time is dropped when it does not fit and
  is always spoken. Focus never resizes the card. When height is short the
  picture shrinks first, then the episode line, then the title. A portrait poster
  is shown whole beside the heading; without a picture the channel logo stands
  in on a fade in the channel's color; without a logo the card is plain.
- Destructive buttons are plain outlined buttons.
- **Record** acts immediately, without a confirmation; the recording profile
  comes from Settings → Recordings.
- Programme and recording details use the same actions whether opened from
  Channels, Guide, Recordings or the player. Availability depends on the item,
  server permissions and current playback, not the entry screen. The playing
  item offers Continue watching in place of Watch or Resume; this returns to
  the existing player without a restart, seek or resume prompt. Other actions,
  including Play recording and Show in Guide, remain available when applicable.
- A recording has one details page for its synopsis, watched progress and
  actions, including during playback. Recorded date metadata uses the current
  locale in both player bars; the top bar's channel logo has no synthetic chip
  background or frame.
- Details artwork keeps the sharp radial scrim initially and the even dim over
  blurred art after scrolling. Measure the decoded picture and raise only the
  dim needed to keep readable text at **4.5:1** or better, including metadata
  and active airing captions; do not change the type, layout or text colours.
  Sharp-state measurements follow the laid-out text regions. Scrolled art keeps
  at least its 40% dim and the reader at least 60%; dark art that already passes
  retains those floors. Measurements retain small highlights rather than
  averaging the picture, run off the UI thread, and relax a protective veil
  through the existing page motion after a decode. Intentionally quiet rows
  retain their existing emphasis; they become readable when focused.
- Details without artwork uses the same logo-sourced ambient tint and
  top-right glow as Channels Immersive. The logo scrolls away and the glow
  gives way to an even wash of the logo colour over that tint.
- Option lists inside the player stay in the modal side panel above.

## 11. Icons

Material Symbols, Outlined family, imported as vector drawables. Icons carry
meaning or are omitted; decorative icons have `contentDescription = null`.
Directional icons mirror in RTL.

## 12. Open items

Not decided; do not treat existing code as the decision:

- Panel opacity tiers (`TvPanel*Alpha`) versus Material roles.
- Player action-row idle colours.
- Card grid widths and aspect ratios.
- Universal single-line headline rule.
- Connection editor presentation.
