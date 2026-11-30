# Tvheadend Player

![Tvheadend Player](artwork/tvheadend-player-logo.png)

**A Tvheadend client for Android TV, built around the remote.**

Tvheadend Player is an Android TV and Google TV app for live TV, the program
guide and the recordings on your own Tvheadend server. You can do all of it with
the D-pad.

**Website and manual: [tvhplayer.bernhardberger.at](https://tvhplayer.bernhardberger.at)**

> [!IMPORTANT]
> The app is still in active development, and there's no stable release yet.
> It isn't an official Tvheadend app and isn't affiliated with or endorsed by
> the Tvheadend project.

> [!NOTE]
> I'm looking for beta testers on Google Play. If you have an Android TV or
> Google TV device and a Tvheadend server,
> [here's how to join](#beta-testing-on-google-play).

![Home with Northline Tonight playing, Harbor Kickoff recording and recent channels below](artwork/screenshots/home.png)

| | | |
|---|---|---|
| ![The program guide, with Ridge Light focused, Harbor Kickoff recording and Tide Watch scheduled](artwork/screenshots/guide.png) | ![The player controls over Ridge Light, with Pause focused](artwork/screenshots/player.png) | ![Recordings with a Recording now folder, the server's folders and channel logos on each recording](artwork/screenshots/recordings-folders.png) |
| Program guide | Player controls | Recordings |

The screenshots show fictional channels and programs. The
[website](https://tvhplayer.bernhardberger.at/#tour) has a tour of every part
of the app.

## Why I built it

I started this for my mum. When ORF retired Cryptoworks, the CI modules in her
TV stopped working. Instead of buying new modules I got her Google TVs, and
there was no Tvheadend app simple enough for her.

While looking for one I found
[tvhstream](https://github.com/Preclikos/tvhstream), and it sent me down a
rabbit hole. At first I wanted to contribute to it, and I did. But it soon
became clear that what I wanted to build went far beyond what I could
sustainably contribute to someone else's project, so I started my own. It
wouldn't exist without tvhstream as the inspiration.

After a while I wanted it for myself too. I wanted one polished live TV app for
Tvheadend that takes the bits I like from other apps, feels like it belongs on
the TV, and has the Material look Android users already know. It leans on what
Tvheadend is good at: timeshift on the server, live updates and recordings.
From Kodi I borrowed warm playback and making proper use of the TV's own player
and decoders. A mobile version might come later, but the TV comes first.

## What you need

- A Tvheadend server the TV can reach over HTSP, Tvheadend's streaming protocol.
  It has to speak HTSP 36 or newer, which means Tvheadend 4.3. 4.2 is too old,
  and the app tells you if your server is.
- An Android TV or Google TV device on Android 9 or newer.
- The TV's remote. Phones and tablets aren't supported.

## What it does well

- The screens are built from Google's Material Design for TV components, so the
  app looks like the rest of Android TV and Google TV.
- It talks to Tvheadend over HTSP, the server's own protocol. Pausing and
  rewinding live TV uses your server's timeshift buffer. When channels, the
  guide or recordings change on the server, Tvheadend sends the change and the
  screens update on their own.
- SD channels get the right shape. In Auto they show at exactly 16:9 or 4:3, the
  way a TV or set-top box shows them. You can also pick 16:9 or 4:3 for a single
  channel, and the app remembers it.
- The app can switch the TV to the frame rate Tvheadend reports for the channel,
  either always or only when the TV can switch without going dark. On Android 12
  and newer it follows the TV's own setting unless you choose otherwise.
- Audio passthrough is on by default, so surround sound reaches your soundbar or
  receiver unchanged.
- DVB and teletext subtitles work, in your preferred language or following the
  system caption settings.
- Tunneled playback is there as an experimental setting, off by default, under
  Settings → Playback. If the TV's decoder supports it, video goes straight from
  the decoder to the display instead of through the app.
- Live TV keeps playing behind the menus while you browse Channels, the guide or
  Recordings, with the picture or with just the sound. In the player, the
  quick zap rail under the controls shows what's on everywhere else.
- Channels, the guide, Recordings and the details page show program pictures
  when Tvheadend has them, and channel logos and text when it doesn't. Logos are
  saved on the TV, so they still show when the server can't be reached.

Genre colors and the guide's genre filter rely on the DVB genre codes in your
guide data. If your XMLTV guide doesn't have them,
[xmltv-dvb-genres](https://github.com/bernhardberger/xmltv-dvb-genres) can add
them before Tvheadend imports it. The manual's page
[Set up your server for the app](https://tvhplayer.bernhardberger.at/help/server-setup/)
covers this and the rest of the server side: channel logos, favorites,
timeshift and recording profiles.

## Languages

The app is available in Chinese (Simplified and Traditional), Croatian, Czech,
Danish, Dutch, English, Finnish, French, German, Greek, Hungarian, Italian,
Japanese, Korean, Norwegian Bokmål, Polish, Portuguese (Brazil and Portugal),
Romanian, Russian, Spanish, Swedish, Turkish and Ukrainian. It follows the
system language, or you can pick one under Settings → General → App language.

Most of the translations are machine-generated (see
[How this app is made](#how-this-app-is-made)). If something reads wrong in your
language, please
[open an issue](https://github.com/bernhardberger/tvheadend-player/issues).

## Download and install

The [Get started](https://tvhplayer.bernhardberger.at/help/get-started/) page of
the manual walks you through installing the app and connecting it to your
server.

The [download page](https://tvhplayer.bernhardberger.at/download/) has the
newest APKs and codes for the Downloader app, on Fire TV for example. They also
come from the
[latest release](https://github.com/bernhardberger/tvheadend-player/releases/latest):

| APK | Take it when |
|---|---|
| `…-play.apk` | You want the app. That's the one most people want. |
| `…-appliance.apk` | You watch through Tvheadend instead of the TV's built-in tuners. See [Appliance companion](#appliance-companion). |

To install an APK outside the Play Store, allow installs from unknown sources
for the app you open it with, a file manager for example.

## Appliance companion

<img src="artwork/tvheadend-player-appliance-symbol.svg" alt="The Tvheadend Player Appliance icon: the Tvheadend Player mark with an orange accessibility badge" width="96">

Tvheadend Player Appliance is a separate, optional app for people who watch TV
through Tvheadend instead of the TV's built-in tuners. It makes Tvheadend Player
behave like the TV's own tuner app: it can open Tvheadend Player when the TV
turns on, takes over remote buttons the manufacturer keeps for its own apps,
and can be the TV's home app. It needs Tvheadend Player installed and updates
itself from the GitHub releases.

Setup, what to do when it says Blocked, and notes for TCL TVs are in
[The appliance companion](https://tvhplayer.bernhardberger.at/help/appliance/)
in the manual.

## Beta testing on Google Play

Tvheadend Player is in a closed test on Google Play, and you're welcome to join.
I'd love your feedback and ideas, and data points from different hardware and
setups. The beta is also the way onto the Play Store, which will make it much
easier for everyone to install.

You need an Android TV or Google TV device and your own Tvheadend server. With the
Google account on your TV, join the
[testers group](https://groups.google.com/g/tvheadend-player-testers), then
[opt in](https://play.google.com/apps/testing/at.bernhardberger.tvhplayer) on a
phone or computer. On that page, follow the Google Play link, select Install and
pick your TV. The app isn't in Play search yet. I'd appreciate it if you stayed for
the 14 days Google requires before the app can be published and gave feedback.

Please report bugs on [GitHub](https://github.com/bernhardberger/tvheadend-player/issues) if you can. Feedback and discussion are
welcome in the group.

The Play version and the GitHub APKs are signed with the same key, so either
one updates the other. The steps are also in the manual:
[Join the beta](https://tvhplayer.bernhardberger.at/help/get-started/#join-the-beta).

## Help

The [manual](https://tvhplayer.bernhardberger.at/help/) covers the first start,
setting up your server, program pictures, what each remote button does, the
settings, and what to do when something doesn't play.

## Privacy

The app has no analytics, no ads and no account to sign up for. Your server
address and login stay on the TV, and the password is stored encrypted. The app
talks to your Tvheadend server, looks for Tvheadend servers on your local
network during setup, and loads channel logos and program pictures from the web
addresses your server gives for them. The details are in the
[privacy policy](privacy-policy.md).

## Roadmap

What I plan to work on before and after 1.0 is in [`ROADMAP.md`](ROADMAP.md).

## How this app is made

I build Tvheadend Player with AI coding agents, and that's a deliberate choice:
one person couldn't build an app of this size in this time without them. The
agents write most of the code. I've been building software for over 20 years,
and I decide what the app should do, how it looks and works, and what goes into
a release. Changes are planned before they're made, reviewed by separate agents
and covered by tests, and I test each release on several real devices, from a
budget TCL Google TV to a Sony Bravia OLED and an NVIDIA Shield. What ships is
on me. Mistakes still slip through, so if something doesn't work or looks off,
please
[open an issue](https://github.com/bernhardberger/tvheadend-player/issues).

Apart from English and German, the translations are machine-generated and
checked by a second model, not by native speakers. Corrections are very welcome.

## Related projects

These are separate, unofficial projects of mine and aren't part of the Tvheadend
project.

- [tvheadend-htsp-kotlin](https://github.com/bernhardberger/tvheadend-htsp-kotlin):
  a Kotlin/JVM client library for HTSP, Tvheadend's protocol, covering HTSP
  versions 36 to 44. It's feature complete, and its first 1.0 release candidate
  is on Maven Central.
- [tvheadend-sdk](https://github.com/bernhardberger/tvheadend-sdk): a Kotlin SDK
  with JVM and Android libraries for apps that connect to Tvheadend. This app is
  built on it. It's still in development, and its API can change between
  releases.
- [xmltv-dvb-genres](https://github.com/bernhardberger/xmltv-dvb-genres): maps
  the category text in XMLTV guide data to the DVB genre codes Tvheadend
  understands. It comes with a mapping for Schedules Direct; other guide sources
  need their own table.

## License and source

Tvheadend Player is licensed under the
[GNU General Public License v3.0](LICENSE). Every GitHub release includes the
corresponding source for its APKs.

The code is a fork of [`Preclikos/tvhstream`](https://github.com/Preclikos/tvhstream)
and keeps its history and license. It's its own project now, and generic fixes
can still go back upstream. [`NOTICE.md`](NOTICE.md) lists the attribution
for the predecessor, artwork, dependencies and native libraries.

## Contributing

To build the app yourself or contribute, see [`CONTRIBUTING.md`](CONTRIBUTING.md).
Changes are listed in [`CHANGELOG.md`](CHANGELOG.md).
