# Spec: Tvheadend Player appliance mode

## Objective

Provide optional autoplay and household integration for Tvheadend Player users
who prefer direct entry into live TV without navigating Google TV.

The app must keep the configured household Tvheadend account local to the device,
play the last selected channel after an appliance launch, support physical
channel and number buttons, reclaim TCL's globally intercepted TV/GUIDE button,
and enter live TV after boot or display wake through a narrowly scoped
accessibility service.

The upstream-shaped channel list, EPG, and settings remain available as an
operator path. The app must not immediately restart playback after the user
backs out to those screens.

## Tech stack

- Android API 28 minimum / API 36 target
- Kotlin, Jetpack Compose, and AndroidX TV Material for focusable UI
- AndroidX Media3 / ExoPlayer through the released SDK boundary
- Library versions are pinned in `gradle/libs.versions.toml`
- Tvheadend HTSP through the existing custom extractor
- Preferences DataStore for non-secret last-channel state
- Android Keystore/AES-GCM for the Tvheadend password, with backup and device
  transfer disabled and password input excluded from saved-instance state
- Android `AccessibilityService` for GUIDE filtering plus boot/wake appliance
  entry, without subscribing to accessibility events or window content
- GPL-3.0; the public product retains predecessor copyright and license material

## Commands

```bash
./tools/verify
# Mutating commands require an explicitly configured test device.
android --no-metrics install --device="$TVHPLAYER_ADB_SERIAL" --apks=app/build/outputs/apk/play/debug/app-play-debug.apk --use-delta-install=false --install-options=-r,-t
android --no-metrics install --device="$TVHPLAYER_ADB_SERIAL" --apks=appliance/build/outputs/apk/debug/appliance-debug.apk --use-delta-install=false --install-options=-r,-t
./tools/device --package at.bernhardberger.tvhplayer.debug launch
```

The companion debug APK pairs with the debug player using the default debug
signing key. The player debug ID is also the `tools/device` default.

## Two apps (owner, 2026-11-04)

Appliance behavior is split across two apps. The **player**
(`at.bernhardberger.tvhplayer`, also on Google Play) keeps launch policy,
autoplay, warm playback and every appliance-only player setting. The sideloaded
**Appliance companion** (`at.bernhardberger.tvhplayer.appliance`) owns HOME, the
GUIDE/TV accessibility service, boot and wake entry, a setup checklist and its own
silent updater.

Before installing the companion on a TV with the retired appliance-flavored
player, uninstall `at.bernhardberger.tvhplayer.appliance` first and install the
player separately. Without uninstalling first, Android upgrades the old player
in place to the companion and keeps its app-private data.

- GUIDE, boot and wake open the player through `APPLIANCE_ENTRY`, an exported
  entry guarded by a `signature` permission. HOME opens the player the way the
  launcher does, which keeps today's HOME semantics (success criterion 6 and
  the warm-return rules in 7) without a launch-kind flag.
- The HOME trampoline is the companion's own screen. A HOME press or its first
  start opens the player; returning to it after the player exits shows the
  companion screen. Its rows open the player and the relevant Android settings,
  and, while the companion is HOME, the system launcher, so root Back never
  loops back into the player. TCL firmware
  does not offer third-party HOME apps (A1), so there the accessibility service
  is the way in.
- Player-side appliance settings and behavior appear only when a companion signed
  with the same key is installed, and change only the player's own screens.
- Debug companions (`.appliance.debug`) pair with debug players (`.debug`).
- The companion screen is a setup checklist: player installed, accessibility
  service on and install unknown apps allowed are the items to fix; HOME is
  optional. A missing player opens Google Play from its row.
- Player Settings → Appliance has one row that opens the companion screen and
  shows whether the accessibility service is on. The accessibility disclosure
  lives on the companion screen, next to the service it describes.

The companion checks GitHub for updates to itself and a sideloaded player. It
skips a missing player and leaves a Google Play-managed player to Google Play.
Each APK must match its `SHA256SUMS` entry, target the installed package, have
a higher version code and match the installed APK's exact signer set.
Automatic updates default on: screen-off schedules one network-constrained job,
checks are at least six hours apart per app, and installation is deferred if
the TV wakes. The job normally checks the player first; after a player install
it checks the companion in the same standby. When an automatic player run ends
without the companion check, the next standby starts with the companion, and
this turn survives process death. The job only downloads and installs a player
update in standby on Android 12 or later when the companion is the player's
installer of record. Otherwise it offers the update on the player row and
continues to the companion check. If Android asks for a confirmation that
standby can't give, the row offers **Update now** and standby skips that APK.
The **Include pre-releases** switch is off by
default and changes the release track for both apps. Each app has its own update
row for versions, status and manual checks. Android's install-unknown-apps grant
is required; installer confirmation waits for **Update now** on the affected
app's row while the companion screen is in the foreground. A self-update does
not launch the player when accessibility reconnects, or while the screen is off.
Only the companion has package-install permissions; the player's existing network
permission is unchanged.

Final release builds must use a private stable product signing key and must not rely
on the Android debug keystore.

## Device roles

- The deployed household TV is a production appliance. Do not use it for routine
  debug APK installs, ADB key injection, smoke tests, or development experiments.
- The dining-room TCL Smart TV Pro is the household acceptance target. The
  owner-controlled NVIDIA Shield may be selected as a temporary deployment
  target. Addresses remain only in ignored local device configuration, and
  tooling must verify manufacturer, model, device, and product before every
  mutation.
- The role boundary applies to official CLI and ADB alike; ordinary install and
  capture follow `android-tooling.md`, not a mandatory wrapper. `tools/device`
  also enforces this boundary: production and unclassified devices
  reject debug install, launch, force-stop, smoke, screenshot, synthetic-key,
  and credential-provisioning actions. An exact-identity production or test
  deployment target may receive a fully verified product-signed bundle only
  after explicit owner approval and command-line confirmation.
- A designated test device may receive Tvheadend credentials through the
  debug-only app-private provisioning path after role and complete live identity
  validation. Secret values travel only over process stdin from an ignored,
  owner-only local file and are never entered through the TV UI.

## Project structure

- `app/src/main/java/.../player/` — Media3 playback and channel switching
- `app/src/main/java/.../stores/` — persisted last-channel selection
- `app/src/main/java/.../ui/` — launch policy and normal TV UI
- `appliance/src/main/java/.../accessibility/` — GUIDE filtering and boot/wake entry
- `appliance/src/main/java/.../appliance/` — HOME routing and companion screen
- `appliance/src/main/res/xml/` — accessibility-service declaration
- `app/src/test/` — pure launch/navigation policy tests
- `docs/` — appliance behavior, build, and rollback documentation

## Code style

Match the existing Kotlin/Compose style. Keep appliance decisions explicit and
testable rather than scattering key codes or intent checks through composables.

```kotlin
fun adjacentChannelId(
    orderedIds: List<Int>,
    currentId: Int,
    direction: Int,
): Int? = when {
    orderedIds.isEmpty() -> null
    else -> orderedIds[(orderedIds.indexOf(currentId).coerceAtLeast(0) +
        direction).floorMod(orderedIds.size)]
}
```

## Testing strategy

- Unit-test channel navigation, wrapping, Tvheadend number entry, playback
  recovery backoff, UI defaults, language parsing, and launch-policy decisions.
- Run JVM tests, lint, instrumentation-test compilation, and build the APK.
- Verify audited native AAR hashes, ABI layout, ELF/APK 16 KB alignment, and
  release-provenance status.
- Install beside both stock Headent and the temporary upstream-package
  TVHStream diagnostic build.
- Runtime-test progressive and interlaced playback, `CH+`, `CH-`, 1- to 3-digit
  channel entry, persistence across force-stop, normal Back navigation, HOME
  launch, GUIDE/TV key, standby/wake, and a cold reboot.
- Treat visible motion quality on an interlaced sports broadcast as a mandatory
  human verification gate.

## Boundaries

### Always

- Keep credentials in app-private storage; never hardcode or commit them.
- Restrict automated credential provisioning to exact-identity test devices;
  keep it unavailable in release builds and on production/unclassified devices.
- In Full mode, preserve a route to the channel list, EPG, and settings through Back navigation.
  Simple mode keeps the in-player channel list and channel schedule (also on the GUIDE key);
  the full Guide is there only when the profile switches it on.
  To reach Settings, use Leave Simple mode, last in the player's options panel, to return to Full mode.
- Keep Google Basic TV and stock Headent installed until all runtime checks pass.
- Sign the player and the Appliance companion with the same stable product
  signing key; the companion keeps `at.bernhardberger.tvhplayer.appliance`.
- Keep the operator UI on one overscan-safe TV layout grid. Use TV Material
  navigation drawers and list items rather than hand-built focusable replicas;
  focused rows must remain unclipped, and Player details/settings panels must
  attach to the right screen edge instead of floating like a dialog. The global navigation
  rail uses a standard push drawer so expanding it translates the closed-width
  browse viewport instead of reflowing it narrower. Settings retains the
   collapsed global rail beside its recursive Settings C navigation; onboarding uses
  symmetric full-screen padding. Collapsed rail icons expose
  destination content descriptions.
- Normal non-autoplay launches open Channels. Autoplay launches
  continue to resume the last successfully played channel, falling back to the
  first available current channel if the remembered channel is absent. Enabled
  startup autoplay takes precedence over retained cached browsing: keep the
  startup presentation through current-channel readiness and initial tuning,
  including automatic reconnect. Compose only the exact entering live route under
  the opaque cover, with chrome, focus and keys inactive. Complete the current
  request only when its session/tune presents the first video frame, or positively
  audio-only playback is playing; route existence or video Playing is insufficient.
  Fade only the presentation layer over 200ms once presented, with no minimum
  dwell or video remount. Already-playing matching warm targets are adopted without
  retuning or another frame; reduced motion skips the fade. Failure/recovery,
  Back and cancellation remove the blocking cover immediately, including during
  reveal; later buffering never restores startup. Never expose cached browsing
  and then autoplay unexpectedly. Back
  and explicit navigation cancel the one-shot request; profile replacement also
  cancels it, and later readiness cannot revive it. Channels uses one channel list with a persistent
  programme-details pane. The playback channel shelf uses a compact horizontal
  presentation with separate focus and playing state. Player Info reuses
  the shared Content Details composition.
- With controls hidden, Center/Enter/Numpad Enter toggles Play/Pause and reveals
  controls for timeshift Live TV and recordings; non-timeshift Live TV reveals
  without a playback change because pause is unavailable. Up/Down is the neutral
  reveal path and never changes playback. Consume each acting/revealing key's
  complete down/repeat/up cycle so the same press cannot act twice or activate a
  newly focused control. Programme info is an explicit player action rather than
  a hidden D-pad Up shortcut. Picking the
  channel that is already playing from the playback channel shelf closes the
  shelf without rebuilding or restarting the player session.
- Standard Android TV Info opens the explicit programme-details surface. TV
  Contents Menu and TV Number Entry keys open the channel drawer when Android
  delivers them to the app. On the current TCL target, its Bluetooth remote's
  Linux `KEY_LIST` is delivered to apps as `KEYCODE_BOOKMARK`; that key also
  opens the channel drawer. Programme details include channel identity,
  full available EPG metadata, and recording status/action. Back remains the
  canonical dismiss action even when an explicit Close action is also present.
- The Player composition and remote/focus grammar are specified in
  `DESIGN.md` §10 (Player chrome): a passive Banner with the programme and
  timeline, full controls on Up/Down, the wall clock alone at top right, and
  live distance on the timeline row instead of a Go live control. EPG never sizes
  the buffer. Missing timing never becomes a measured live position, and relative
  durations never establish wall-clock truth.
- Ordinary channel tuning shows the passive Banner with a still timeline and a
  `Tuning…` line with a small ring in the info bar; nothing is centred over the video. Unavailable
  channels and failed tunes keep the centre message; connection loss and genuine
  playback recovery continue to use the full recovery presentation.
- Live and recording playback expose one **Settings** action in the main
  controls. An opaque full-height right-edge panel
  presents a structured root menu for Audio, Subtitles, Display, and Stats.
  Selecting Audio, Subtitles, or Display replaces the root with that category's
  choices; Back returns to the root before closing the overlay and restoring
  focus to the invoking action. Opening the panel hides competing chrome/focus.
  Player icon controls use recognizable symbols, accessible names and one short
  focused label in a reserved line.
- Explicit Stop remains directly reachable in its stable action-strip slot,
  outside Settings. It is never an automatic focus target.
- Explicit live audio choices persist in app-private Preferences DataStore,
  scoped by the configured profile identity and channel ID. Keep at most 64
  choices across profile identities, evicting the least recently explicitly
  selected. Resolve semantic track metadata against the current supported tracks
  after every retune; never persist a Media3 group or track index. Missing or
  ambiguous matches use normal audio selection without deleting the remembered
  choice. Recording audio is not covered by this live-channel preference.
- The app-owned random profile identity survives process death and reboot.
  Server/account edits and profile removal replace that identity before changing
  SDK profile storage, so an interrupted edit cannot transfer old audio choices
  to a different account. Re-entering a configuration is a new profile identity;
  ordinary reconnect and restart are not. No credential-derived identity is
  read or stored for audio. An audio-identity read failure disables persisted
  audio without hiding an intact server configuration. Identity-rotation failure
  rejects the profile edit before SDK storage changes; allowing that edit would
  risk inheriting an old account's choice after restart. Future multi-profile support must retain each
  profile's identity rather than merge choices by endpoint or channel number.
  A future remember toggle, language/codec preference or schema migration must
  define precedence over these explicit per-channel choices and safe handling of
  disabled, unknown and ambiguous entries. Those settings are not implemented.
- Stats for nerds is a non-focusable, one-second diagnostic overlay. It may show
  playback state/timing, selected formats, decoder names, rendered/dropped frame
  counters, audio underruns, measured HTSP stream/file read rate, display output,
  thermal state, and app memory. Live TV conditionally adds Tvheadend tuner signal,
  SNR, reception errors, queue depth/delay, and server-side frame drops only when
  the active adapter reports them; recordings never imply a tuner. Unavailable
  scan type and deinterlacing details are omitted rather than guessed. The
  overlay uses a screen-safe multi-column layout and must not expose server
  addresses, recording paths, credentials, identifiers, raw errors, or logs.
  Back hides Stats before normal player behavior only while the Stats overlay is
  actually rendered. An enabled but obscured Stats preference must not consume
  Back ahead of the visible foreground layer.
- Simple TV is retired: no restricted profile, activation toggle, owner PIN or
  escape UI remains. Upgrade removes only the retired mode/PIN preference keys.
  Ordinary stored autoplay is preserved, including off and absence; enabled
  Simple TV is never migrated to autoplay-on. A restored old unlock navigation
  entry returns to Channels. Ordinary HOME, GUIDE and wake integration is
  independent of this retirement and retains its existing launch policy.
- Consume only Android GUIDE and the captured TCL TV key code in the
  accessibility service; boot/wake entry must not subscribe to accessibility
  events or inspect window content.

### Ask first

- Disabling any TCL or Google package.
- Removing either rollback client.
- Adding server-side transcoding or changing Tvheadend stream profiles.
- Publishing a signed release or upstream pull request.

### Never

- Embed Tvheadend credentials, signing material, or Firebase secrets in Git.
- Turn the accessibility service into general UI automation or key logging.
- Autoplay again merely because the player was closed with Back. In Simple mode,
  Back on the bare picture finishes the app. The next launch is a fresh start and
  autoplays.
- Make server, tuner, OSCam, storage, or recording changes for this client work.

## Success criteria

1. The Tvheadend Player package installs and runs on the TCL's 32-bit `armeabi-v7a`
   Android TV 12 environment.
2. Interlaced-channel playback remains at least as good as the accepted
   TVHStream diagnostic result.
3. During fullscreen playback, physical `CH+` and `CH-` switch to adjacent
    visible channels and wrap at the ends of the list, including in the Player
    channel shelf. In ordinary browse lists they page without tuning until the
    user confirms a row.
   The owner can independently limit each TV to All Channels, selected Tvheadend
   channel tags, or a mixture, with at least one browsing scope always enabled.
4. Physical `0`-`9` keys show a channel-number overlay and select the matching
   Tvheadend channel number using up to as many digits as the largest visible
   channel number (or channel count under positional fallback), with a minimum
   entry limit of 1 digit. Positional numbering is used only when no channel
   in the current ordered scope has a positive major channel number; Tvheadend
   reports unnumbered channels as `0`, which counts as unnumbered.
5. The last successfully selected channel survives process death and reboot.
6. When startup autoplay is enabled, a fresh app, HOME, boot, or wake launch
   waits for connection and channel data, then plays the
   persisted channel or the first channel. When it is disabled, a fresh app
   opens the normal UI. If playback is already visible, these launches must
   not restart it. A GUIDE entry opens the Guide instead, including from
   live playback. Once browsing, forwarded GUIDE and DVR presses follow the
   same focus rules as the remote keys: enter the page from the drawer or
   return from that page to active playback.
7. Back reveals the normal Tvheadend Player UI without an autoplay loop and keeps the
   foreground live or recording session and video surface warm behind a readable
   navigation scrim. Root Back may return to that warm fullscreen session once
   (one-shot). The return opportunity is consumed before navigating to the player
   so a subsequent root Back finishes the activity instead of looping. Returning
   from the player to browse does not re-arm the opportunity; deliberate browse
   navigation or newly started playback may re-arm one warm return. Selecting the
   same channel does so without retuning. Root Back exits to Google TV when no
   warm-return opportunity remains. Explicit root exit stops the session before
   finishing the activity. Ordinary HOME/background pauses and keeps live playback
   with available timeshift at yield priority while the device is interactive,
   for the selected Off/10/20/30-minute limit (20 minutes by default). Foreground
   return within the limit restores normal priority and resumes only if previously
   playing, without retuning. Expiry or tuner loss releases the tuner and retunes
   once on foreground with a short notice; standby releases immediately without
   a notice. Off, unavailable timeshift, or unsupported pause/priority uses the
   immediate-stop/foreground-retune behavior. A playing recording pauses and resumes only
   while the same target remains current. Explicit Stop or a target replacement
    cancels that pending foreground action.

   A recovery already admitted for the current live target is treated as tuner
   loss when backgrounding: release it and retune once on foreground with the
   tuner-loss notice. This also applies with keep Off, unavailable timeshift, or
   a non-interactive device, rather than silently resuming a target known to have failed.
   If a paused kept channel cannot return to normal priority, its retuned
   replacement starts paused and stays paused once its first picture is ready, it
   has a timeshift grant, and the server accepts the pause; without a grant, or if
   the server rejects the pause, playback stops with the tuner-loss notice instead
   of playing.

   **Known limitation:** On Android 14+/Google TV, cached-app freezing can defer
   the keep timer and screen-off broadcast until the process thaws, delaying tuner
   release. YIELD normally lets other viewers and DVR take the tuner; a server
   stream profile with a forced priority overrides YIELD and does not provide
   that guarantee. Timer, standby, and tuner-contention behavior remain physical-TV
   gates; no foreground service is used to keep the process awake.
8. The player Stop control completes serialized playback teardown before it
   returns to the operator UI. It clears the warm-return opportunity so root Back
   cannot redirect to a torn-down session.
9. The accessibility service ignores every key except Android GUIDE and the
   captured TCL TV key code, does not subscribe to accessibility events or
   window content, and does not interfere with keys while disabled.
10. Google Basic TV, Headent, and the diagnostic TVHStream package remain
   available as rollback paths during validation.
11. Unit tests pass, the release APK is signed with the stable private key, and
    installed package/signature/version details are recorded without secrets.
    The strict native release-provenance gate must also pass.
12. The operator UI can follow the system language or explicitly select German
    or English.
13. The EPG uses one shared horizontal time axis with fixed channel rows. Cards
    never overlap, the focused programme remains fully visible, Up/Down changes
    channel, Left/Right changes time, and CH+/CH- pages channel rows without
    tuning. OK opens programme details before any playback or recording action.
14. Recordings are separated into Archive, Schedule, and Problems. Archive shows
    only playable completed recordings in the sanitized Tvheadend folder
    hierarchy; Schedule isolates active and future entries; Problems isolates
    failed and cancelled entries. Stop and delete operations require
    confirmation with the safe action focused by default; Record acts immediately
    (`DESIGN.md` §10, Context menus and dialogs). Archive uses a
    newest-first folder list with an opaque persistent context pane; focused rows
    do not scale or clip, and folder changes transfer focus directly into the
    destination rather than falling back to the main navigation. Folder rows
    summarize descendant recording count and storage. The right column is an
    inert preview of the focused folder's immediate children, or passive metadata
    for a recording; it never takes focus and is not a recent-descendant shortcut
    (`DESIGN.md` §9, Archive depth model). Schedule is a full-width agenda
    grouped by Recording now, Today, Tomorrow, and explicit later dates. Problems
    is a full-width triage list grouped into Failed and Cancelled. Recording rows
    reserve a trailing date/time column so subtitles cannot displace time, and
    Schedule and Problems reveal metadata and labeled actions in a right-side
    overlay that restores row focus when closed.
    Returning from playback restores the previous mode, folder, scroll position,
    and focused item rather than resetting the recordings browser.
    Recording playback uses an auto-hiding TV overlay with metadata, the shared
    action row (Play/Pause, Stop, Settings), and stable focus. A known real seekable duration
    shows elapsed/total time and a focusable seekbar. A growing recording with no
    known duration shows elapsed time plus **Still recording**; another unknown
    duration shows elapsed time plus **Duration unavailable**. Neither unknown
    state fabricates a total, normalized progress range, or focusable seekbar.
    With controls hidden, Left/Right seek using repeat-accelerated steps,
    while Up/Down reveal controls without seeking. Rapid steps accumulate on
    screen and dispatch as one seek after a short input pause; the seek timeline
    and cumulative step remain visible through buffering and briefly after
    playback resumes. With controls visible,
    D-pad navigation moves focus normally. Back dismisses visible controls before
    a subsequent Back returns to the recordings library without stopping
    playback. Explicit Stop and natural end tear down the recording session and
    return to the recordings library.

## Open questions

- How to make Tvheadend Player the TCL's HOME app without disabling Google Basic TV.
  The firmware gives its system launcher priority `2`, caps third-party HOME
  candidates to priority `0`, and ignores both shell and user role selection.
  Google must remain enabled until a safe reversible path is proven. The owner
  decision is roadmap item A1.
- Whether the intermittent bad interlaced render mode seen on the G08 and, earlier,
  the G10 needs investigation or only observation is roadmap item P6.

## TCL firmware behavior

- TCL Safety Guard must allow the appliance package's hidden `APP_AUTO_START`
  (G10) or `AUTO_START` (G08) app-op before the user-approved accessibility
  service will bind.
- The physical TV button emits Linux `KEY_EPG`, but this firmware delivers TCL
  private Android key code `4001` to accessibility services. By default, this and
  standard Android `KEYCODE_TV` (`170`) open live TV; `KEYCODE_GUIDE` (`172`)
  opens the Guide for non-TCL input paths.
- The G10 remote has no Guide button. Its LIST button arrives as `174`
  (`KEYCODE_BOOKMARK`), which is not a companion default: it remains available
  to the player's channel drawer.
- Dated deployment observations are in
  [appliance-tcl-findings-2026-07-27.md](appliance-tcl-findings-2026-07-27.md).

## Connection and metadata behavior

- Initial channel metadata is delivered without lossy buffering and staged until
  `initialSyncCompleted`, so the UI receives one complete channel snapshot rather
  than unstable partial lists.
- Activity recreation reuses a healthy process-scoped HTSP connection to the same
  endpoint. A full metadata snapshot is reserved for startup, changed settings,
  and real reconnects; live channel and EPG changes continue through HTSP deltas.
- Channel and EPG metadata remain a bounded in-memory cache. Guide top-ups are
  rate-limited, successful empty ranges are remembered, optional guide timeouts do
  not tear down the HTSP session, and routine completion does not show a banner.
- Connection progress and errors are persistent state within the channel screen,
  with TV-focusable Retry and connection-settings actions where applicable. A
  same-server reconnect keeps the last complete snapshot visible until its atomic
  replacement is ready.
- Normal channel changes do not show a full-screen loading scrim or block D-pad
  input. Delayed compact tuning feedback is sufficient; full-screen recovery is
  reserved for a lost HTSP connection or an active playback retry cycle.
