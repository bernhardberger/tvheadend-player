---
title: Set up your server for the app
description: What to set in Tvheadend so channel logos, program pictures, favorites, genres, timeshift and recordings work in Tvheadend Player.
---

Tvheadend Player shows what your Tvheadend server sends it. When logos,
pictures or genre colors are missing, the fix is almost always a setting on the
server, not in the app. This page goes through the settings that matter.

The menu paths below are from Tvheadend 4.3's web interface. Some fields only
appear when the *View level* button at the top of a tab is set to *Advanced* or
*Expert*.

## Your Tvheadend account

The app talks to Tvheadend over HTSP only. Under
**Configuration → Users → Access Entries**, the account the app signs in with
needs:

- *Streaming*: **HTSP**, to load channels and the guide and to watch.
- *Video recorder*: **HTSP**, to record, stop and delete recordings.

It doesn't need *Web interface* or *Admin*. Without the recorder right you can
still watch, and the app says *Your account isn't allowed to record* when you
try. An account that can't see channels or a channel gets *No access to
channels* or *No access to this channel*.

## Channel logos

Logos are the channel icons you set in Tvheadend. There are two ways to give
channels an icon:

- **Picons.** Put a folder of picon files on the server and set *Picon path*
  and *Picon name scheme* under **Configuration → General → Base**, in the
  *Channel icon/Picon Settings* group.
- **One icon per channel.** In **Configuration → Channel / EPG → Channels**,
  set *User icon* to a web address, or to a `file:///` path on the server.

Icons that are files on the server reach the app through the same connection
it already uses. Icons that are web addresses depend on Tvheadend's image cache
(see the next section): with the cache on, Tvheadend downloads them and passes
them on; with it off, the TV loads them from that address itself, so it has to
be able to reach it.

A channel without a logo shows a small TV symbol, or its name in Channels.
Logos are saved on the TV, so they still show when the server can't be reached.

## Program pictures

Program pictures come from your guide data. Of Tvheadend's guide sources, only
XMLTV carries pictures (the `<icon>` element of a program). Guide data from the
broadcast itself has none, so channels that use it show their logo instead.

Turn on Tvheadend's image cache under
**Configuration → General → Image Cache** by ticking *Enabled*. Tvheadend then
downloads the pictures once and sends them to the app over HTSP, and the TV
never has to contact the guide's image servers. With the cache off, the app
loads each picture from the address in the guide, which works as long as the TV
can reach it.

Pictures show in Channels, the guide, Recordings and on the details page. Where
a program has none, the channel logo takes its place. In Channels,
*Program art* under **View options** switches the cards between pictures and
logos, separately for the Immersive and Grid layouts.

## Favorites: channel tags

The app has no favorites list of its own. It uses Tvheadend's channel tags, so
a favorites list is a tag with the channels you want in it:

1. In **Configuration → Channel / EPG → Channel Tags**, add a tag, for example
   *Favorites*. Leave *Enabled* ticked and *Internal* unticked; internal tags
   aren't sent to apps.
2. In **Configuration → Channel / EPG → Channels**, add the tag to each
   channel in the *Tags* column.

In the app, the **Tags** button on Home, in Channels and in the guide switches
between your tags and *All channels*. The choice applies to all three. To hide
tags you don't use, go to **Settings → Channel groups**. At least one group has
to stay on.

## Genres and guide categories

Genre colors in the guide, the guide's *Filter by genre*, *Browse by genre* on
Home and the *Genres* folders in Recordings all use DVB genre codes. Tvheadend
stores one per program when the guide data gives it one. The app groups them
into ten genres: Film & drama, News, Entertainment, Sport, Children, Music,
Arts & culture, Society & politics, Education & factual, and Lifestyle &
leisure.

Category text is something else. A program can have categories like *Sports*
or *Crime drama* and still no genre code. The details page lists that text
under *Categories*, but it doesn't color the guide or match the filter.

Guide data from the broadcast carries genre codes when the broadcaster sends
them. For an XMLTV guide, Tvheadend gives a program a genre in two cases:

- A `<category>` text is exactly one of Tvheadend's genre names, such as
  *Movie / Drama* or *Football / Soccer*. Case and spaces don't matter, other
  words don't count.
- The category has a DVB code, such as `code="0x45"`, and the XMLTV module's
  *Category Code XPath* is set to read it.

Either way, *Use category instead of genre* must be off for that XMLTV module
in **Configuration → Channel / EPG → EPG Grabber Modules**. When it's on,
Tvheadend keeps only the text.

Most XMLTV sources use their own words for categories, so few programs end up
with a genre. I wrote [xmltv-dvb-genres](https://github.com/bernhardberger/xmltv-dvb-genres)
for that: it sits between the grabber and Tvheadend and rewrites each
program's categories into a genre name Tvheadend knows. It comes with a table
for Schedules Direct; other sources need their own.

Genres you change on the server reach programs Tvheadend already has only
after it imports the guide again. While the app is connected, it shows the
changes Tvheadend sends. There's no refresh button. If a change still doesn't
show, force-stop the app in the TV's app settings and open it again, and it
loads the guide from the server.

## Pause and rewind: timeshift

Pausing and rewinding live TV uses Tvheadend's timeshift buffer, so the server
has to have it on: **Configuration → Recording → Timeshift**, tick *Enabled*.

- The app asks for up to two hours. *Maximum period (mins)* on the server can
  make that shorter. With *Unlimited time* ticked, you get the full two hours.
- With *On-demand (no first rewind)* ticked, the buffer starts when you first
  pause, so you can't go back to before that.
- Where the buffer is stored and how big it can get is set on the same tab.

In the app, **Settings → Playback → Timeshift** is on by default. When the
server doesn't give the channel a buffer, Pause says *Pause isn't available on
this channel*. With the app's setting off, it says *Timeshift is off in
Settings*.

**Settings → Playback → Keep paused TV tuned** keeps a paused channel tuned
while you're in another app, so you can continue where you paused. It keeps a
tuner busy and ends early once the timeshift buffer is full. It only works
with *Timeshift* on.

## Recording profile

Tvheadend's recording profiles, under
**Configuration → Recording → Digital Video Recorder Profiles**, decide the
file format, where recordings go and how much extra time they get at the start
and end. When the server has more than one, pick the one the app records with
under **Settings → Recordings → Recording profile**. Tvheadend's unnamed
default profile shows as *Default profile*, and that's what the app uses until
you choose another.

The file format matters if you want to watch a recording while it's still
running. That works with MPEG-TS and with Tvheadend's built-in Matroska
profile. MP4 recordings and recordings from the libav Matroska profile play
once they're finished; until then the app says *This recording can be played once it's
finished*.
