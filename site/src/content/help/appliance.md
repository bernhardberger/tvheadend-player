---
title: The appliance companion
order: 6
description: Set up Tvheadend Player Appliance, the optional app that opens Tvheadend Player when the TV turns on and takes over the TV, Guide and Recordings buttons.
---

Tvheadend Player Appliance is a separate, optional app for people who watch TV
through Tvheadend instead of the TV's built-in tuners. It makes Tvheadend Player
behave like the TV's own tuner app:

- It can open Tvheadend Player when the TV turns on or wakes from standby.
  That stays off until you turn on *Open when the TV turns on*.
- It takes over remote buttons the manufacturer keeps for its own apps. Out of
  the box the TV button opens live TV, the Guide button opens the Guide and the
  Recordings button opens Recordings. You can pick other buttons, or none.
- It can be the TV's home app, so HOME goes to Tvheadend Player. Not every TV
  allows that.

It works with Tvheadend Player from Google Play or from the GitHub releases.
Its screens are in English only. I built it for my mum's TVs and run it on all
of ours: TCL Google TVs, Sony Bravia 8 and A80J TVs, and an Nvidia Shield. The
companion is still a work in progress, so expect rough edges and changes
between releases.

![The companion saying All set, with Tvheadend Player, the accessibility service and the home app ready, and the start of Functions below](/screenshots/companion-all-set.webp)

## Setup

1. If you installed the Appliance build of Tvheadend Player from 0.4.5 or
   older, uninstall it first. The companion took over its app ID, and
   installing over it would keep the old app's data.
2. Install Tvheadend Player and connect it to your server.
3. Install `tvheadend-player-<version>-appliance.apk` from the
   [latest release](https://github.com/bernhardberger/tvheadend-player/releases/latest)
   with [Obtainium](https://github.com/ImranR98/Obtainium) or `adb install`
   from a computer. Obtainium isn't on Google Play: install it with
   Downloader from
   `https://github.com/ImranR98/Obtainium/releases/latest/download/app-release.apk`.
   In Obtainium, choose *Add app*, enter
   `https://github.com/bernhardberger/tvheadend-player` and pick the
   `-appliance.apk` when it asks. Let Obtainium install apps when the TV asks;
   on some TVs this opens a list of all apps, where you turn on Obtainium.

   Downloader (code 7180979) or a file manager can install the companion too.
   On Android 13 and later, Android then blocks its accessibility service, so
   it can't open Tvheadend Player when the TV wakes or take over buttons until
   you lift the block (see [Restricted by Android](#if-the-companion-says-restricted-by-android)).
   The home app and updates work either way.
4. Open Tvheadend Player Appliance from the app list. It shows what's still
   missing, and each row opens the Android settings page you need.
5. Turn on the accessibility service *Tvheadend Player appliance entry*.
6. Allow the companion to install unknown apps, so it can install its own
   updates.
7. Optionally, make it the home app.
8. Under *Functions*, choose whether Tvheadend Player opens when the TV turns
   on, and check that the buttons do what you want.

When the companion says *All set*, you're done.

The accessibility service only opens Tvheadend Player when the TV turns on or
wakes, if you turned that on, and reacts to the buttons set under *Functions*.
It doesn't read what's on the screen, and every other button works as before.

## Choosing other buttons

Under *Functions*, choose *Open live TV*, *Open the Guide* or *Open
recordings*, then *Set a button* or *Change button*, and press the button on
the remote. Arrows, OK, Back and HOME can't be used, and Back cancels. Some
buttons, like power and a few app buttons, never reach apps; when nothing
arrives, the companion says *No button arrived*.

![The companion waiting for a button to open live TV, with a countdown bar and a note that arrows, OK, Back and HOME can't be used](/screenshots/companion-capture-waiting.webp)

The button you pick no longer does what it did before on this TV. To get that
back, choose *Remove button*, or *Restore default* to go back to the TV, Guide
or Recordings button. Each button belongs to one function: pick one that
another function uses, and it moves over.

## Updates

The companion checks GitHub for updates to itself and a sideloaded player.
If you installed the player from Google Play, Google Play keeps it up to date.
Automatic checks and installs run only while the TV is in standby.
Press either app's update row to check and install a newer version
right away. The companion installs it silently when Android allows it;
otherwise, choose *Update now* and confirm when prompted.
Turn on *Include pre-releases* to check for pre-releases for both apps.

## If the companion says Restricted by Android

From Android 13, Android doesn't let an app installed from a downloaded APK
file turn on an accessibility service, and TVs usually have no setting to
allow it. We have seen this with Downloader on a Sony Bravia 8 (Android 14);
browsers and most file managers install the same way. Updating the
companion that way sets the restriction again and switches the service off.
Obtainium, `adb install` and the companion's own updates don't.

It takes two ADB commands from a computer. Turn on debugging in the TV's
developer options, then run:

```sh
adb connect <tv-address>
adb shell cmd appops set at.bernhardberger.tvhplayer.appliance ACCESS_RESTRICTED_SETTINGS allow
```

Then turn the service on. Without a computer, uninstall the companion and
install it again with Obtainium. Installing over the restricted app doesn't
help; uninstall it first.

## If the companion says Blocked

The service is on in Android settings but isn't running. Switch it off and on
once. If it still says *Blocked*, the TV is stopping it from starting. On TCL
TVs that's Safety Guard, and it has no switch for it, so it takes one ADB
command from a computer. Turn on debugging in the TV's developer options, then
run:

```sh
adb connect <tv-address>
adb shell cmd appops set at.bernhardberger.tvhplayer.appliance APP_AUTO_START allow
```

Some TCL models, like the G08, call it `AUTO_START`. If the command says
Unknown operation string, use this instead:

```sh
adb shell cmd appops set at.bernhardberger.tvhplayer.appliance AUTO_START allow
```

Switch the service off and on again. The setting stays when the companion
updates itself.

## TV notes

### TCL (G08, G10)

- The TV ignores other home apps, so HOME keeps going to Google TV. Startup
  and the remote buttons still work through the accessibility service.
- The TV button (the one with the TV symbol) sends its own code, 4001. The
  companion knows it, so it opens live TV out of the box.
- The remote has no Guide button. To open the Guide with a button, set one
  under *Functions*, LIST for example. LIST then no longer opens the channel
  list in Tvheadend Player.
- Safety Guard blocks the service until you run the ADB command above.
