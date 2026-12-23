# Release and rollback process

One authorized maintainer may prepare, verify, sign, publish and check a release
in one task. Routine use of this path needs no extra model review or separate
administrative packages. Retain exact operation approval, native and source
checks, signing checks, device identity checks and attended acceptance below.

Release preparation and signing run on separate hosts. A build host produces a
reproducible unsigned bundle; an isolated signing host holds the private key and
signs it. The private key and its passwords never reach the build host, Git,
release metadata or command arguments. Publication and production-device
mutation need explicit owner approval.

Host names, container numbers, device inventory and rollback clients are specific
to one installation. The maintainer keeps them in the ignored
`.tvhplayer-release-operator.md` at the repository root; this document uses the
roles "build host" and "signing host".

- [ ] Reminder, not a gate: regenerate the [baseline profile](profiling.md#baseline-profile-generation) after a UI batch changes screens or navigation.

## Builds

Each release produces, from one commit, the player `at.bernhardberger.tvhplayer`
and the Appliance companion `at.bernhardberger.tvhplayer.appliance` (owner,
2026-11-04). Only the companion carries the
HOME filter, the GUIDE accessibility service and install permissions; it updates
itself from the GitHub release, so `SHA256SUMS` must list its APK. Both APKs are
attached to every GitHub release. The bundle also includes a Play AAB for Google
Play. Play App Signing must use this project's own release key ("use your own
key" at enrollment), so a GitHub APK and a Play install update each other.

On a TV with the retired appliance-flavored player, uninstall
`at.bernhardberger.tvhplayer.appliance` before sideloading the companion and install
the player separately. The retired player and companion share a package ID and
signing key. Without uninstalling first, Android upgrades the old player in place
to the companion and keeps its app-private data.

Companion updater asset contract: every published release must contain exactly one
signed companion APK whose filename ends in `-appliance.apk`, exactly one
signed player APK whose filename ends in `-play.apk`, and exactly one
`SHA256SUMS` asset. Each nonblank checksum line is `<64 hex digits>  <filename>`
(two spaces), with no duplicate filenames. Both APKs must have a checksum
entry. Missing or ambiguous assets, malformed checksums and hash mismatches prevent
installation. By default the updater uses GitHub's `/releases/latest` endpoint,
excluding drafts and pre-releases. With **Include pre-releases** on, it also reads
`/releases?per_page=10` and uses the first non-draft pre-release only if its
`published_at` is later than that of `/releases/latest`. Otherwise it still uses
`/releases/latest`. The companion takes its version from the player release:
`appliance/build.gradle.kts` reads `versionName` and `versionCode` from
`app/build.gradle.kts` and adds 1000 to the code, so 0.5.9 (191) builds companion
0.5.9 (1191). Every release therefore ships a newer companion, Obtainium matches it
to the release tag, and the self-updater reinstalls it in standby even when its
sources did not change. Before 0.5.9 the companion had its own versions, last
0.3.4 (1010).
The companion rejects a different package, a non-increasing version code or a different signer.
Debug builds may use `-Ptvhplayer.applianceUpdateFeed=<URL>` for a GitHub-shaped
fixture feed; HTTP is restricted to `127.0.0.1` or `10.0.2.2` and the same origin
for assets/redirects. Release builds accept HTTPS overrides only; an HTTP debug
override leaves the release on the public HTTPS feed. Configure a URL ending in
`/releases/latest` to serve a release object, and serve a newest-first array from
`/releases?per_page=10` on the same origin. Set `published_at` on the stable
release and the pre-release to exercise track selection. Each fixture APK must match its
installed debug package and signer set; use a higher version code for an update.

## Version policy

`versionName` follows semantic versioning and `versionCode` increases with every
build that is distributed or installed on a device; both are set in
`app/build.gradle.kts`. Never reuse a version for different source or native
binaries. [`CHANGELOG.md`](../CHANGELOG.md) records what each release contains.

Android does not normally accept a lower version as an update. A rollback
therefore uses the same stable key and a new, higher `versionCode`, built from the
last-known-good source commit.

## Release key

The canonical key alias is `tvhplayer-release`. Its public certificate SHA-256
fingerprint is:

`1E:18:48:62:F5:BB:A2:D1:C8:40:6D:6A:7A:79:65:7F:F3:A7:3D:25:8C:1E:1B:75:FA:25:02:58:75:E5:AB:C9`

Keep the keystore and its backup in separate, owner-controlled secure storage.
Losing the key prevents future in-place updates; exposing it compromises every
installation signed with it.

## SDK and library pins

A release resolves byte-pinned SDK artifacts from the public repositories. The
SDK version appears in these places, and a bump changes all of them together:

1. `gradle/libs.versions.toml` (`tvheadend-sdk`).
2. The HTSP version check in the dependency-proof task in
   `app/build.gradle.kts`.
3. `SDK_VERSION`, the AAR hash and the source-classifier hashes in
   `tools/check-native-libs`.
4. `SDK_VERSION` and `SDK_SOURCE_COMMIT` in `tools/prepare-release`.
5. The pinned values asserted in `tools/tests/test_release_metadata.py`.

Run `./tools/verify` afterwards; it fails when one of them lags.

### SDK development builds

`main` may pin an SDK development build from Maven Central's snapshot
repository: a timestamped version such as `0.36.0-20261024.143000-1` instead of
a plain `X.Y.Z`. A floating `X.Y.Z-SNAPSHOT` is rejected, because its hashes
change with every publication. Change the catalog and item 3 as for a release,
using the hashes the SDK session gives for that publication, and leave items 4
and 5 at the last released SDK. `./tools/verify` then passes,
but `tools/prepare-release` and `tools/check-native-libs --release` refuse the
pin: a Player release needs a released SDK. The release manifest records the
SDK version and source commit, and `tools/sign-release` and the signed
verification in `tools/release` refuse a bundle whose SDK differs from the
released pin in `tools/prepare-release`. Central deletes snapshots after 90
days, so an old `main` commit that pins one may stop building. That is accepted;
release commits always pin a released SDK.

All five SDK modules resolve to the one catalog version: a rule in the root
`build.gradle.kts` rewrites every `sdk-*` request, because a development
build's POM and module metadata point at the floating `-SNAPSHOT` of its
sibling modules. If the build numbers of one SDK run drifted between modules,
re-run the SDK publication rather than pinning modules separately.

Resolving a timestamped pin from the snapshot repository stays unproven until
the SDK publishes its first development build. Prove the first development pin
on a branch before it lands on `main`: one real resolution of the pin, and the
evidence files `tools/check-native-libs` expects, `sdk-media3-<version>.aar`
and the four `sdk-*-<version>-sources.jar`, present under exactly those names
in `app/build/released-sdk-evidence`.

Only the `sdk-media3` AAR and those source jars are hash-pinned. The other SDK
binaries resolve by version alone, and unlike a Central release, a snapshot is
not immutable and does not pass Central's release validation. A development
pin is therefore weaker evidence than a released SDK.

## Screenshots

When a release changes how the app looks, run the [README captures and Play Store
set](presentation-captures.md) before the release commit. Skip this for a release
with no visible change. Look at the changed images, copy selected README images
to `artwork/screenshots/` as RGB per that guide, update README alt text where the
scene changed, and include those images and text in the release commit.

After the owner has seen and approved the Play set, run:

```bash
./gradlew :app:publishPlayReleaseListing
```

This uploads graphics only and changes the listing for the whole app, separately
from the bundle. The change goes through Play's review. Keep listing text in
Console; do not add text listing files. Uploading replaces a whole image type's
set when it differs. Update the date in [graphics §3.0](play-store/graphics.md)
when uploaded. The icon and banner are brand artwork and change only when the
artwork does.

## Unsigned preparation on the build host

### Guided workflow

Create an owner-only local orchestrator configuration once, starting from the
committed example, and replace the example values with your signing host's:

```bash
cp .tvhplayer-release.example.json .tvhplayer-release.json
chmod 600 .tvhplayer-release.json
```

The configuration names the SSH alias of the signing host, the trusted signing
checkout with its Git remote and branch, the keystore path and the release
staging root. The keystore and staging paths stay outside that checkout. The file
holds paths and host routing only, never passwords or private key data.

After pushing the intended clean commit to its configured upstream, the guided
commands are:

```bash
./tools/release prepare
./tools/release sign
./tools/release verify-signed build/release/signed/<version>
```

`prepare` resolves the byte-pinned SDK artifacts and source classifiers from the
public repositories, verifies them, and creates the unsigned bundle. `sign` checks
that local `HEAD` is pushed, verifies the bundle, transfers it over SSH, fetches
the configured trusted branch on the signing host, checks out the exact source
commit, and signs non-interactively using owner-only password files configured in
the signing host's SSH environment. It retrieves the signed bundle and
independently verifies checksums, source continuity, all three artifact
identities, native alignment, and the pinned certificate. It never installs to a
TV or publishes a release. It never reads or builds a sibling SDK checkout.

The lower-level commands below remain available for diagnosis and manual use.

Commit the intended release source, confirm the worktree is clean, and ensure
the pinned public dependencies are available through Google Maven and Maven
Central. Then run:

```bash
./tools/prepare-release
```

The command runs the strict native gate and full verifier, performs a clean
unsigned release build, proves both APKs have no signature, zip-aligns them, and
creates `build/release/unsigned/<version>/` containing:

- `tvheadend-player-<version>-play-unsigned.apk`;
- `tvheadend-player-<version>-appliance-unsigned.apk`;
- `tvheadend-player-<version>-play-unsigned.aab`;
- `tvheadend-player-<version>-play-mapping.txt` and `-appliance-mapping.txt`, the R8
  mapping for the player and companion (the Play APK and AAB share one), needed
  to retrace crash reports;
- `.tar.gz` and `.zip` application corresponding-source archives;
- exact released SDK source classifiers and the app-owned Media3/FFmpeg
  corresponding-source archive (see `decoder-ffmpeg/README.md`);
- `release-manifest.json` with per-artifact application ID and role (`player` or
  `companion`), the player and companion versions, source commit, and hashes;
- `SHA256SUMS` covering the complete unsigned bundle.

Transfer that directory to the signing host over an authenticated channel. Verify the
transferred directory and expected source commit before signing.

The build host, the signing host and the install host require bundletool **1.18.3**, either
`bundletool-all-1.18.3.jar` under `ANDROID_HOME` or version `1.18.3` in the
Gradle Maven cache with all runtime dependencies. Local bundletool must confirm the AAB's
Play identity and uncompressed, 16 KB aligned native-library configuration for
generated APKs. The native bytes must match the Play APK, with both ARM ABIs and
16 KB ELF LOAD alignment on 64-bit libraries. The AAB itself is a compressed
upload container, not an APK to zip-align. Missing bundletool fails closed.

The signing host needs a full JDK, not only a Java runtime: it signs the AAB with
`jarsigner` (Debian: `openjdk-21-jdk-headless`). It has no Gradle, so populate its
signing user's `~/.gradle/caches/modules-2/files-2.1` with the bundletool jars the
build host already resolved, keeping the same relative paths: the jars that
`bundletool_command()` in `tools/release_metadata.py` lists. Each jar's parent
directory name is its SHA-1, so check that before copying. The GitHub
`bundletool-all` JAR is a different build from the one on Google Maven, so prefer
the cached Maven jars.

## Isolated signing on the signing host

Run the signing tool from a trusted, reviewed checkout on the signing host, not
from files inside the incoming bundle. Identify the incoming bundle and protected
keystore:

```bash
./tools/sign-release /path/to/incoming/<version> /secure/path/release.jks
```

The tool uses `umask 077` and verifies incoming checksums, manifest identity,
version, unsigned state, and 16 KB alignment. On the signing host,
`TVHPLAYER_SIGNING_STORE_PASS_FILE` and `TVHPLAYER_SIGNING_KEY_PASS_FILE` may
name non-empty owner-only files owned by the signing user; otherwise the tool
falls back to interactive prompts. Both APKs use `apksigner`; the AAB uses
`jarsigner` with the same keystore and alias. Passwords use only file references
(`file:` for apksigner, `-storepass:file` / `-keypass:file` for jarsigner), never
password values in arguments. All three signatures must match the pinned
certificate. AAB verification uses strict jarsigner verification and keytool's
certificate fingerprint; the pinned self-signed chain is allowed, unsigned
entries are not.

The signed output contains:

- the signed `-play.apk`, `-appliance.apk`, and `-play.aab` artifacts;
- both R8 mapping files, unchanged from the unsigned bundle;
- both application corresponding-source formats;
- exact released SDK source classifiers and the app-owned Media3/FFmpeg
  corresponding-source archive;
- the original unsigned manifest;
- a signed `release-manifest.json` with source commit and certificate identity;
- `SHA256SUMS`, `APKSIGNER-VERIFY.txt` (both APKs), and `JARSIGNER-VERIFY.txt`.

Publish that set together; the mapping files are published with it (they reveal
nothing beyond the corresponding source). Release builds are R8-minified, so before
publishing smoke both a debug-key-signed `:app:assemblePlayRelease` player and
`:appliance:assembleRelease` companion on a test TV; for the companion include HOME
launch, the accessibility service and companion settings. Review it for private
data before upload. The signing fingerprint is public verification material; the private key and passwords are
never release artifacts.

## Publish

After the signed bundle passes `verify-signed` and device acceptance, publish it
as a GitHub release. The release title is the bare version, for example `0.3.0`,
and the tag is `v<version>`. Pass the repository explicitly, because the default
repository can resolve to the upstream project on some machines.

1. Copy the section for this version out of `CHANGELOG.md` into a notes file.
2. Create the release from the exact source commit named in the signed manifest
   and upload the signed set:

   ```bash
   gh release create "v<version>" \
     -R bernhardberger/tvheadend-player \
     --target <sourceCommit> \
     --title "<version>" \
     --notes-file <notes-file> \
     <signed-bundle>/*-play.apk \
     <signed-bundle>/*-appliance.apk \
     <the remaining files of the signed bundle, except the AAB>
   ```

   Attach both APKs, the application source archives, the SDK source classifiers,
   the Media3/FFmpeg corresponding-source archive, both R8 mapping files, the
   manifest, `SHA256SUMS` and the verification logs. The AAB is the Google Play
   upload artifact and is not attached.
3. Download one APK from the release page and compare its SHA-256 with
   `SHA256SUMS`.

Once the app is on Play's production track, add `--prerelease` to
`gh release create`: a build that is only on the beta track is a GitHub
pre-release until it is [promoted](#promote-to-production). The README, the
website and the companion updater's default track follow `/releases/latest`,
which skips pre-releases, so they keep showing the public version. The companion
can opt in to pre-releases for both apps. Publish hotfixes from `release/0.4`
after 0.5.9 with `--latest=false`: they then replace neither `/releases/latest`
nor the pre-release candidate, even if they appear first in the releases list.

Do not publish before the owner approves; a published release and its assets can
be cached or mirrored even if they are later deleted.

## Google Play

Write the notes for each language in
`app/src/play/play/release-notes/<language>/default.txt` as part of the release
commit, up to 500 characters each. After the owner approves the Play release,
upload the signed AAB from the build host, in a clean checkout at the
`sourceCommit` of the signed manifest:

```bash
./gradlew :app:publishPlayReleaseBundle --artifact-dir build/release/signed/<version>
```

[Gradle Play Publisher](https://github.com/Triple-T/gradle-play-publisher) uploads
the AAB, gives the closed testing track `alpha` a full rollout with those notes,
and sends the change for review. It fails on a `versionCode` Play has already
seen, and it replaces any change still in review. The R8 mapping and native
symbols travel inside the AAB.

The AAB comes from the signed directory, the notes from the working tree, and
nothing checks that they belong together. A green build doesn't prove the review
was requested either: if Play refuses to send the change, the plugin commits it
unsent. Check **Publishing overview** in Play Console afterwards and send it from
there if it's still waiting.

The service account key is
`~/.config/tvheadend-player/play-publisher.json` on the build host, owner-only and
outside the repository. On this app the account can release to testing tracks
and, since 2026-11-30, to production, and edit the store listing through Manage
store presence. A lost key needs no recovery:
create a new one for the service account in Google Cloud Console and delete the
old one.

### Promote to production

Every build goes to the beta track (`alpha`) first. Not every build goes on to
production: the owner names the build that does.

The first production release, 0.5.8 (190), was set up in Play Console on
2026-11-30: all 178 countries and regions (**Production → Countries/regions**),
the bundle from the library, full rollout. For later ones, while the named build
is still the newest one on the beta track:

```bash
./gradlew :app:promotePlayReleaseArtifact --from-track alpha --promote-track production
```

This promotes whatever release the beta track holds now. If a newer build has
been uploaded since, promote the named one in Console instead (**Production →
Create new release → Add from library**). Promotion goes through Play's review
again. Check **Publishing overview** afterwards, as after an upload, and read
the release notes shown there.

When the build is live on production, make its GitHub release the public one:

```bash
gh release edit "v<version>" -R bernhardberger/tvheadend-player --prerelease=false --latest
```

This also deploys the website from that tag (`site.yml` runs on `released`),
so the manual and the `/get/` download addresses move to the public build.

A fix to a public build rolls forward: a new, higher version goes to the beta
track and is promoted.

Posts about a release that is only on the beta track end with this footnote
(owner, 2026-11-30):

> Not every update goes to the Play Store version right away. To get new things
> first, join the beta: tvhplayer.bernhardberger.at/help/get-started/#join-the-beta

## Test deployment

Read `docs/device-targets.md` and load the `android-tv-device-testing` workflow.
Use `./tools/device --target <test-target> package-info` and `package-certificate` before
staging to compare installed version and verified APK certificate. The latter
temporarily retrieves only the installed base APK, never app-private data.
Confirm the intended serial, role and all four live identity properties before
mutation; `doctor` is optional, not an extra mandatory preflight. Ordinary debug
install/capture uses official CLI with explicit `--device` under
`android-tooling.md`. Proceed only on an explicitly indexed test target. A
release-signed APK cannot update a debug-signed installation; uninstalling the debug package erases
its app-private settings. Stop on a signature mismatch; never automatically
uninstall or clear data. After a separately approved signer migration, reprovision
the designated test credentials only
through the approved debug staging flow or enter them normally in the release
app.

Validate initial install and then an update signed by the same key with a higher
`versionCode`. Repeat progressive and interlaced playback, representative
AC-3/E-AC-3/MP3 platform-first fallback,
D-pad and physical key behavior, HOME/GUIDE, standby/wake, reboot, and Back/Stop
checks. Record only package, version, source commit, APK checksum, and signing
fingerprint. Do not record addresses, credentials, or unrestricted logs.

## Production deployment

Production installation requires explicit owner approval. Select a profile in
the ignored `.tvhplayer-device.json` whose role is `production` and whose exact
expected manufacturer, model, device, and product identify the intended TV,
then run `doctor` with that same target. Install only the complete signed bundle
through the bounded wrapper:

```bash
./tools/device --target <production-target> --package at.bernhardberger.tvhplayer.appliance install-release \
  --bundle build/release/signed/<version> \
  --confirm-release-install
```

The wrapper verifies all three artifacts, then selects the APK using the target's
configured package (overridden by `--package` or `TVHPLAYER_ANDROID_PACKAGE`).
The companion package selects the APK ending in `-appliance.apk`; it never installs
the AAB. The player and companion update separate packages. The wrapper verifies
bundle checksums, source continuity, artifact identity, alignment, and the pinned signing certificate before rechecking all
four live identity properties and invoking the Android package installer. It
does not launch the app, inject input, provision credentials, or remove other
installed clients. Record only the bounded package metadata printed after
installation.

Do not mutate a production TV until the exact signed candidate has passed
acceptance on a test target and the owner approves production deployment. Keep
the previous clients installed until post-deployment wake, reboot and Back/Stop
checks pass.

## Rollback

For a failed test candidate, with the target identity re-confirmed and no
credential screen visible, force-stop and uninstall only the product package.
Use raw ADB commands only for an explicitly approved rollback; routine device work
follows the CLI-first `android-tooling.md` workflow. The signed-bundle
installation above remains a specialized provenance gate, not an ordinary
install/capture mandate.

For an already accepted release, prepare a forward-versioned rollback APK from
the last-known-good source commit, resolve and verify the byte-pinned public SDK
artifacts and corresponding source, sign it with the same stable key, run the
complete release and test-target matrix, then install it as a normal update.
