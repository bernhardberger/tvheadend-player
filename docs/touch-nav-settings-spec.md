# Tvheadend Player Touch — Navigation, Settings & Missing Surfaces Spec

Status: **Approved visual & UX specification** for `:touch` (`touch/mvp`, post `ee18ccdce`).
Visual reference prototype: `touch-nav-settings-prototype.html` (Material 3 Expressive, `TouchDarkColors`).

---

## 1. Hard Engineering & UI Constraints

- **Worktree & Branch:** `/root/projects/.worktrees/touch-mvp` on `touch/mvp`. Never modify `/root/projects/tvheadend-player` or push to any remote unless explicitly instructed.
- **UI Toolkit:** `:touch` uses **Material 3 Expressive** (`androidx.compose.material3`), NEVER `androidx.tv:tv-material`.
- **Palette:** Use `MaterialTheme.colorScheme` driven by `TouchDarkColors` (`touch/ui/TouchColors.kt`):
  - `surface` (`#0B151A`), `surfaceContainerLow` (`#131D23`), `surfaceContainer` (`#172127`), `surfaceContainerHigh` (`#222B31`), `surfaceContainerHighest` (`#2C363C`)
  - `primary` (`#79D1FF`), `secondaryContainer` (`#314962`) / `onSecondaryContainer` (`#D0E4FF`) for selected items
  - `tertiary` (`#FFB785`) for active playback (`PlayingBars` and active progress fill)
  - `TvRecordingColor` / `TvRecordingContainerColor` for active recordings and `REC` pills
- **Progress Indicators (Anti-Slop Rule):** Every linear progress bar inside a list row, card, or tile MUST set `gapSize = 0.dp` and `drawStopIndicator = {}`. Media cards and channel/recording thumbnails place a `3.dp` progress strip flush along the clipped bottom edge of the thumbnail tile (`tileEdge = true` / `pictureEdge = true`) rather than as a standalone line below the title.
- **Transient User Feedback:** Always post a typed `Notice` to `NoticeCenter` (`docs/DESIGN.md` §8). Never use screen-local snackbars/toasts.
- **Detekt (`:touch:detekt`):** Strictly enforces `MaxLineLength <= 120`, `ReturnCount <= 2`, `LongMethod <= 60`, `CyclomaticComplexMethod <= 14`, `ComplexCondition <= 3`, `TooManyFunctions <= 11`, `MagicNumber`. Extract small composables and top-level/private palette constants cleanly.
- **Gradle:** Always set `ANDROID_HOME=/opt/android-sdk`. Never run `./gradlew --stop`.

---

## 2. Navigation Architecture — Approved Option A

### 2.1 Four Primary Media Destinations + Persistent Settings Utility Slot

- `Destination` enum in `touch/ui/TouchFrame.kt`:
  1. `Destination.Home` (`nav_home`)
  2. `Destination.Channels` (`nav_channels`)
  3. `Destination.Guide` (`nav_epg`)
  4. `Destination.Recordings` (`nav_recordings`)
- **Phone / Compact (`!window.hasNavigationRail`):**
  - `ShortNavigationBar` holds only the **4 media tabs** (`Home · Channels · Guide · Recordings`).
  - **Settings entry:** An `IconButton` in `DestinationTopBar`'s `actions` slot (rightmost action or immediately leading the trailing margin, with a small green/amber/red connection status dot badge overlaid in the top-right corner of the gear icon reflecting `AppConnectionViewModel.uiState`).
- **Tablet / Landscape (`window.hasNavigationRail`):**
  - `WideNavigationRail` centers the 4 media `WideNavigationRailItem` entries and pins a dedicated **Settings** `WideNavigationRailItem` at the bottom footer of the rail (matching Material 3 navigation rail utility placement).
- **Root / Overlay Routing (`TouchApp.kt`):**
  - Replace the orphaned `Page.Connections` with `Page.Settings` (or push `Settings` cleanly in `NavDisplay` / show it in `TouchFrame` without breaking `SaveableStateHolder` state for the 4 media tabs).
  - Existing `onOpenConnections` and `onSignIn` callbacks from offline/sign-in banners route directly into `Settings` pre-opened to **Servers & Connection** (and with `signIn = true` opening the password editor immediately, preserving current `ConnectionsPage` behavior).

---

## 3. Touch Settings Experience (`touch/settings/`)

### 3.1 Layout & Material 3 Expressive Structure

- **Tablet Wide (`WIDTH_DP_EXPANDED_LOWER_BOUND`, `>= 840.dp`):**
  - Two-pane list-detail split (same spatial pattern as `ChannelsScreen` and `RecordingsScreen`):
    - **Left pane (~`300.dp`–`340.dp`):** Segmented category list (`SegmentedListItem` / `ListItemDefaults.segmentedShapes` + `SegmentedGap`), `surfaceContainer` default, `secondaryContainer` / `onSecondaryContainer` active category highlight, `title` + live 1-line dynamic `supportingContent` summary.
    - **Right pane (`Modifier.weight(1f)`):** Rounded `MaterialTheme.shapes.extraLarge` (`28.dp`) `Surface` on `surfaceContainerLow`, internal `24.dp` padding, scrollable detail column.
- **Phone & Upright Tablet (`< 840.dp`):**
  - **Root screen:** Grouped Material 3 Expressive `segmentedShapes` category groups separated by vertical spacing (`20.dp`):
    - Group 1: **Servers & Connection** (top priority anchor)
    - Group 2: **Playback & Streams**, **Audio & Subtitles**, **Recordings & Ad-Breaks**, **Channel Tags**
    - Group 3: **About**
  - **Sub-pages:** Pushing a category opens a dedicated full-screen detail page via `NavDisplay` (or nested `BackHandler`-aware stack) with a standard `TopAppBar` back arrow, grouped `segmentedShapes` preference cards, Material 3 `Switch` (with check icon inside thumb when checked), and M3 `FilterChip` / connected button groups for discrete choices.

### 3.2 Six Approved Categories & Shared Store Bindings

Reuse `:client` stores injected or owned in `TouchModule.kt` / `:presentation` directly—never create mirror stores:

1. **Servers & Connection (`AppProfileOwner` + existing `touch/connect/`):**
   - **Hero Active Server Card** (`surfaceContainer`, `RoundedCornerShape(16.dp)`): live connection badge (`Connected` / `Connecting` / `Offline` / `Sign-in failed`), server display name, host/port & username, Tvheadend server version from `session.observation`, and tonal actions (`Edit connection`, `Reconnect` via `AppConnectionViewModel.reconnectNow()`).
   - **Saved Servers Segmented List** (`owner.profiles`): tap a row to switch active profile (with radio indicator), plus `Add Tvheadend server` filled pill button launching existing `FirstRunFlow` / `EditConnectionFlow` server setup sheets and mDNS `TvheadendDiscoveryState`.
   - Must preserve every edge case currently tested in `ConnectionsScreen` (`EditConnectionFlow`, `remove`, `signIn` password focus, `rememberSavedConnectionRestore`).
2. **Playback & Streams (`PlayerSettingsStore` + `ServerSettings` / profile choice):**
   - **Default Stream Profile** (server-scoped, e.g., `htsp`, `pass`, `matroska` — using the SDK/session stream profile list just as `PlayerOptions.kt` does).
   - **Live TV Timeshift** (`timeshiftEnabled` switch: pause & rewind live TV).
   - **Startup Buffer** (`startupBufferMillis` M3 connected segmented selector: `Auto`, `0.5s`, `1.0s`, `1.5s`, `2.0s`, `3.0s`).
3. **Audio & Subtitles (`PlayerSettingsStore`):**
   - **Preferred Audio Languages** (`audioLanguages` ordered priority chips — tap to add/remove priority rank, plus reset/clear).
   - **Audio Format Preference** (`audioFormat`: `Automatic`, `Prefer Dolby / Surround`, `Prefer Stereo`).
   - **Audio Description** (`audioDescription` switch).
   - **Default Subtitle Language** (`subtitleLanguage`: `Off` or selected language).
4. **Recordings & Ad-Breaks (`PlayerSettingsStore` + DVR profile + storage cache):**
   - **Default Recording Profile** (if persisted settings need `recordingProfileId` shared with `:app`, check `app/settings/UiSettings.kt` + `docs/code-ownership.md` and promote the shared key cleanly into `:client` rather than duplicating).
   - **Commercial Breaks (Comskip)** (`adBreakMode` segmented selector: `Ask`, `Auto-skip`, `Off`).
   - **Skip Landing** (`skipLanding`: `Exact end`, `2s before`, `5s before`).
   - **Offer "Skip to program start"** (`offerProgramStart` switch).
   - **Metadata & Artwork Cache Card:** shows current cache footprint + tonal `Clear cache` button (posting `Notice.CacheClear(...)` to `NoticeCenter` — see `app/.../SettingsStorageViewModel.kt`).
5. **Channel Tags (`ChannelTagSettingsStore` + `ChannelsViewModel`):**
   - Server-scoped tag list from `channels.scope` / `ChannelTagPreferences`: per-tag visibility switch + `Set default` startup tag indicator.
6. **About:**
   - App name (`Tvheadend Player Touch`), `BuildConfig.VERSION_NAME`, connected server & SDK info, GPLv3 license notice, and explicit `Preclikos/tvhstream` predecessor attribution.

### 3.3 Explicit Exclusions (TV-Only Settings NOT in `:touch`)

Do **not** include these TV-hardware or launcher preferences in `:touch` Settings:
- HDMI `frameRateSwitching`
- `tunnelingEnabled`
- HDMI `audioPassthroughEnabled`
- `SettingsAppliance` (TV launcher HOME/GUIDE key interception & companion app)
- `warmPlaybackMode` / `keepChannelMinutes` background TV tuning holds (unless later explicitly requested for touch)

---

## 4. Missing Media Surfaces

### 4.1 `Recordings` Sub-Views (`Library | Scheduled | Rules`)

- Add an M3 Expressive **Connected Button Group** (`Library | Scheduled (n) | Rules (m)`) directly beneath the `Recordings` `TopAppBar` / `LevelHead` (visible on both Phone and Tablet).
- **Library:** Existing folder/list/details flow (`RecordingsScreen.kt`).
- **Scheduled:** Upcoming manual timers and auto-rule timers from `observation.dvrSnapshotForDisplay` (`SegmentedListItem` rows showing title, channel, time window, rule vs manual badge, and cancel/edit affordance via `DvrControls`).
- **Rules:** Automatic recording rules (title, channel/time filter summary, active match count, Material 3 `Switch` to toggle enabled state, and delete confirmation via `ConfirmDvrChange`).

### 4.2 Touch `Home` Destination (`docs/home-screen-spec.md` Adapted for Touch)

- Designed around fast touch resume rather than TV focus rows:
  1. **Continue Watching:** Horizontal card strip (grid on tablet, 1–2 visible peek cards on phone) combining last watched Live TV channel (if resumable / quick resume) and partially watched recordings, each with `16:9` artwork tile + flush `3.dp` `tileEdge` progress bar (`tertiary` orange for live playing/watched progress).
  2. **Favorites On Now:** Compact 2-line quick-zap `SegmentedListItem` group showing the user's top favorite/recent channels with `72×40.dp` logo tile + flush `3.dp` progress bar (same visual grammar as `PlayerChannelRows`).
  3. **Scheduled Upcoming / Recording Now:** Compact segmented summary linking directly to `Recordings` (`Library` / `Scheduled`).

---

## 5. Recommended Execution Slices for OpenChamber

Execute sequentially as independently verifiable slices on `touch/mvp`, running:
```bash
ANDROID_HOME=/opt/android-sdk ./gradlew :touch:detekt :touch:lintDebug :touch:testDebugUnitTest --console=plain
```
after each slice (plus `git diff --check` and clean local commits):

1. **Slice 1 — Nav Option A Shell + `Settings` Scaffold & `Servers & Connection`:**
   - Move `Connections` under `Settings → Servers & Connection`.
   - Add Settings gear in phone `TopAppBar` + rail footer entry on tablet.
   - Build responsive two-pane tablet + segmented phone `Settings` screen with unit/Compose tests.
2. **Slice 2 — Remaining 5 `Settings` Categories:**
   - Wire `Playback & Streams`, `Audio & Subtitles`, `Recordings & Ad-Breaks` (+ cache clear `Notice`), `Channel Tags`, and `About` to existing `:client` stores.
3. **Slice 3 — `Recordings` `Library | Scheduled | Rules` Connected Tabs:**
   - Add segmented/connected switcher under `Recordings` and wire `Scheduled` + `Rules` views & DVR actions with Robolectric Compose tests.
4. **Slice 4 — Touch `Home` Destination:**
   - Add `Destination.Home` cleanly using `home-screen-spec.md` policies adapted to touch M3 cards/segmented lists, plus Robolectric Compose tests.
