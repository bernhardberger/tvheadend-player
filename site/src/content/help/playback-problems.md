---
title: When something doesn't play
order: 5
description: What Tvheadend Player's error messages mean, what to check on your server, and what to send me with a bug report.
---

When something goes wrong, Tvheadend Player shows a message with a title, the
reason and, for most problems, what helps. Look up the title below. Most of
these are reported by your Tvheadend server, so the fix is usually there.

## Connecting to the server

These fill the screen. Depending on the problem, they offer *Retry*,
*Connection settings* or *Close*.

- **Can't reach the server.** The server didn't respond. Check that Tvheadend
  is running and that the TV is on the same network. When the app lost a
  connection it had, it says *Reconnecting…* and tries again by itself.
- **The server isn't answering.** The server took too long to respond. Try
  again in a moment.
- **No Tvheadend server at this address.** Something answered, but not
  Tvheadend's HTSP service. Check the address and port: HTSP uses port 9982 by
  default, and 9981 is the web interface.
- **This TV isn't connected to a network.** Check the TV's network settings.
- **Sign-in failed.** The server didn't accept the username or password. Check
  them under *Connection settings*.
- **Sign-in needed.** The saved password can't be read anymore. Enter your
  username and password again.
- **No access to channels.** The account isn't allowed to read channels. See
  [Your Tvheadend account](/help/server-setup/#your-tvheadend-account).
- **Tvheadend version not supported.** The app needs Tvheadend 4.3 or newer.
  Update Tvheadend.
- **No channels.** The account has no channels. Check the channels and the
  account's permissions in Tvheadend.
- **Couldn't load TV data.** Something went wrong while loading. Try again, or
  check your connection settings.
- **Set up your connection.** No server is set up yet.

## Live TV

Most of these show in the middle of the picture. Choose another channel to move on.

- **No free tuner.** Every tuner is in use, by recordings or other viewers.
- **No signal.** The server isn't receiving a usable signal for this channel.
- **Channel not available.** The channel's mux is turned off. Turn it on under
  **Configuration → DVB Inputs → Muxes**.
- **Channel can't be decrypted.** Tvheadend can't descramble this channel.
  Check your CA module, card or descrambler setup under
  **Configuration → CAs**.
- **No access to this channel.** The account isn't allowed to watch it. Check the
  channel number range and *Channel tags* in the account's entry under
  **Configuration → Users → Access Entries**.
- **Channel taken over.** A recording or a viewer with higher priority took the
  tuner.
- **Playback stopped.** The server stopped sending the channel, or never sent
  its first picture. In that case the app tries twice more, for about a minute,
  before it stops. Retry starts the channel again.
- **Account limit reached.** The account is already using all the streams it's
  allowed. Stop watching on another device, or raise *Limit connections* in the
  account's access entry.
- **Can't play this channel.** The server sent the stream, but this TV couldn't
  play it. See [When the TV can't play it](#when-the-tv-cant-play-it).

## Recordings

These fill the screen.

- **Can't play yet.** The recording is still running in a format that can only
  be played once it's finished. See
  [Recording profile](/help/server-setup/#recording-profile).
- **Recording hasn't started.** The message says when it starts.
- **Recording interrupted.** The server stopped sending the recording. Try again
  in a moment.
- **Recording file missing.** The server has no playable file for this
  recording. Check the recording in Tvheadend.
- **Recording no longer available.** It was changed or deleted on the server.
- **Can't play this recording.** Either the TV couldn't play it or the file
  couldn't be read. See the next section.

## When the TV can't play it

*Can't play this channel* and *Can't play this recording* mean Tvheadend did
its part, and the TV's player failed. The message then usually has a small line
under it with the player's own error, such as `DECODING_FAILED (4003)`. That line is
what I need in a bug report.

Things worth trying:

- **Settings → Playback → Stream profile**: if you use a profile that converts
  the stream, try *Direct streaming*, which sends it unchanged. *Server default*
  leaves the choice to Tvheadend.
- **Settings → Playback → Tunneled playback**: it's experimental and off by
  default. If you turned it on, turn it off again.

## When sound and picture don't match

Open the player's options with the **Menu** key, or with *Settings* in the
controls, and choose *Audio sync*. If you hear voices after the lips move, press
Left; if you hear them too soon, press Right. Each press shifts the sound by
25 ms, up to a second either way, and playback keeps running while you adjust.

The app remembers the adjustment for that channel or recording. *Tunneled
playback* stays off unless the adjustment is at 0 ms. If sound is out of sync
everywhere, adjust it in your TV or receiver settings instead.

## Stats for nerds

The player's options have *Stats for nerds*. It shows a small card that
follows the stream from the tuner through Tvheadend and the app to the TV's
decoder and the screen, one line per step, and marks a step where something
went wrong in the last minute. *Stream path + debug details* adds every raw
value. While a channel or recording can't be played, these values move into
the error message.

A photo of the screen with *Stream path + debug details* on is the most useful
thing you can add to a playback bug report.

## Reporting a bug

[Open a bug report on GitHub](https://github.com/bernhardberger/tvheadend-player/issues/new?template=bug_report.yml).
The form asks for:

- **App version**: **Settings → About → Version**.
- **Tvheadend version**: **Settings → About → Server**, while the app is
  connected.
- **TV or streaming device**: brand and model.
- What happened, what you expected, and the remote presses that lead to it.

Add the exact message and the small line under it, or a photo of the screen.
Don't include passwords, server addresses or other private details.
