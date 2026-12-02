# Roadmap

Where this is going, as of 0.5.8. No dates. What's already shipped is in the
[changelog](CHANGELOG.md).

## Next

- **Google Play.** The closed test is done and Google is reviewing the app for
  the public store. Until it's there, the APKs are on GitHub and the beta is
  open to anyone.
- **Setup from your phone.** The setup screen shows a QR code. Scan it and type
  the server address and login on your phone instead of with the remote.
- **Accessibility and a simpler mode.** A TalkBack pass across all screens, and
  a mode for people who just want to watch TV. The companion app gets a lock
  that keeps the TV in the player
  ([issue #12](https://github.com/bernhardberger/tvheadend-player/issues/12)).

## Before 1.0

- **More devices.** I can test on TCL and Sony TVs and an Nvidia Shield, and
  testers run it on Chromecast and Fire TV sticks. Reports from anything else
  are welcome, especially on how interlaced channels look.
- **Fire TV.** A build and an Amazon Appstore listing.
- **Wake-on-LAN** for a sleeping server
  ([issue #34](https://github.com/bernhardberger/tvheadend-player/issues/34)).
- **Polish.** Focus and Back get a pass across all screens.
- **Speed.** Making it feel fast on budget Google TVs.
- **RTL language support,** if it works out. A few bugs to fix first.

## After 1.0

- **Phone and tablet app** ([issue #1](https://github.com/bernhardberger/tvheadend-player/issues/1))
  with picture-in-picture.
- **Search** for programs in the guide and recordings
  ([issue #35](https://github.com/bernhardberger/tvheadend-player/issues/35)).

## Ideas

Some things I've been thinking about:

- Live preview of the focused channel, as a setting (it costs a tuner on every
  focus change)
- Tuning ahead when you hover over a channel, so OK plays sooner
- Reminders for programs that haven't started
- Catch-up markers
- A Linux build for x86 and arm64, then game controller support for the Steam Deck,
  Steam Machine and other distros and hardware

## Not now

- **Watching several servers at once.** You can keep several connections and
  switch between them.
- **A separate favorites list.** Tvheadend channel tags do that job.
- **Rows on the Google TV home screen.** Google only shows them for apps it has
  certified.

Missing something? [Open an issue](https://github.com/bernhardberger/tvheadend-player/issues).
