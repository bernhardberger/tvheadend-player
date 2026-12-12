---
title: The remote
order: 3
description: What each remote key does in Tvheadend Player, on every screen and in the player, including holding OK for more actions.
---

Everything in Tvheadend Player works with the D-pad, OK and Back. The other
keys are shortcuts. Not every remote has them, and manufacturers label them
differently.

## Everywhere

- **D-pad** moves, **OK** opens or selects.
- **Hold OK** for more actions on whatever is focused: a channel, a program, a
  recording or a folder. Depending on what it is, the menu offers things like
  *Record*, *Stop recording*, *Cancel recording*, *Show in Guide* or *Delete*.
- **Back** goes one step back. From Channels, Guide, Recordings or Settings it
  returns to Home, and from Home it leaves the app. When TV kept playing behind
  the menus, Back on Home first takes you back to it.
- **Left** at the edge of a page opens the side menu with Home, Channels,
  Guide, Recordings and Settings.
- **CH+ / CH−** page through long lists in Channels, Guide, Recordings and
  Settings.
- **Record** on a channel or program in Home, Channels, Guide or the program
  details records that program. When it's already recording or scheduled, the
  details open with the recording's actions instead.
- **Guide** opens the Guide, **DVR** opens Recordings, and **TV** goes back to
  live TV on the last channel.

## Channels, Guide and Home

- In **Channels**, OK starts watching the focused channel.
- In the **Guide**, Left and Right move through time and Up and Down through
  channels. OK opens the program's details by default. To watch what's on now
  with one press, set *Program selection in the Guide* to *Start watching*
  in [Settings → General](/help/settings/#general). Back jumps back to now;
  pressed again, it moves to the side menu.
- On **Home**, OK opens the focused card: a channel starts playing, a recording
  or genre opens.

## Watching live TV

With nothing on screen:

| Key | What it does |
|---|---|
| OK, Play/Pause | Pauses and resumes. This needs timeshift; without it, the app says why it can't pause. |
| Left / Right | Jumps back 10 seconds or forward 30 seconds. Press again to add another step, or hold to take bigger steps. Needs timeshift. |
| Up / Down | Shows the controls. |
| CH+ / CH−, Next / Previous | Next or previous channel. |
| Number keys | Type a channel number. OK or a short pause tunes it. |
| Rewind / Fast forward | Rewinds or winds forward continuously. Press again to go faster, up to 32×. OK or Play continues from there. |
| Record | Records the program. When it's already recording, it opens the program details with *Stop recording* focused. |
| Guide | Opens the Guide. |
| Info | Shows the program details. |
| Menu | Opens the playback options. |
| Audio, Captions | Opens the list of audio tracks or subtitles. Press again to step through it. |
| Stop | Stops playback and closes the player. |
| Back | Closes whatever is open. With nothing open, leaves the player. |

While a channel is still starting, CH+ / CH−, the number keys and Guide already
work, so you don't have to wait for it to switch to another channel.

Up and Down show the controls, like in other Android TV players, so they don't
change channels. Use CH+ / CH−, or the quick zap rail described below.

The controls have a row of buttons: *Pause*, *Stop playback*, *Record*,
*Audio* (when there's more than one track), *Program details*, *Schedule* and
*Settings*. **Down** from that row opens the quick zap rail, a row of channels
over the picture. In the rail, Left and Right move through the channels without
switching, OK switches to the focused one, holding OK shows what's on it, and Up
closes the rail.

On the seekbar, Left and Right move 30 seconds. Holding them takes steps of 2
minutes, then 5 minutes.

Pausing and rewinding live TV needs timeshift on the server and in the app.
See [Pause and rewind: timeshift](/help/server-setup/#pause-and-rewind-timeshift).

## Watching a recording

The keys work as for live TV, with these differences:

- Left and Right always jump: 10 seconds back or 30 seconds forward, and
  repeated presses add up.
- **Up** from the seekbar opens the recording's marks, such as ad breaks,
  chapters and where the program starts. Left and Right move between them, and
  OK jumps there.
- When *Skip ad break* or *Skip to program start* appears, OK takes it. The
  button goes away after 10 seconds.
- Record does nothing here.

Ad breaks only show when the server has them marked. See
[Ad breaks and cuts](/help/server-setup/#ad-breaks-and-cuts).

## Recordings

- **Hold OK** on a recording for its menu. Depending on the recording, it
  offers *Play recording*, *Resume*, *Watch from beginning*, *Details*, *Keep
  until*, *Stop recording*, *Cancel recording* and *Delete*.
- **Hold OK** on a folder to mark everything in it watched or unwatched, or to
  delete what you've watched or everything.
- **Back**, or **Left** at the edge, steps out of a folder.

## Stopping a recording

A recording that's running can be stopped from several places:

- In **Recordings**, hold OK on it and choose *Stop recording*.
- In **Channels** or the **Guide**, hold OK on the channel or program and
  choose *Stop recording*.
- While **watching that channel**, select *Record* in the controls. Or press
  the Record key: the program details open with *Stop recording* focused.

The app asks before it stops the recording. Your Tvheadend account needs the
right to record; see
[Your Tvheadend account](/help/server-setup/#your-tvheadend-account).
