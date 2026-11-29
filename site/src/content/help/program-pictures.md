---
title: Program pictures
order: 2
description: Where program pictures come from, how to get them into Tvheadend, and how to get artwork without title lettering.
---

Home, Channels, the Guide, Recordings and the details pages show the
program's picture where it has one, and the channel logo where it doesn't. The
pictures come from your guide data, through Tvheadend.

## Where pictures come from

Of Tvheadend's guide sources, only XMLTV carries pictures. Guide data from the
broadcast itself has none, so channels that use it show their logo instead.

An XMLTV program has two kinds of picture:

- `<icon>`, one picture per program. Tvheadend has always read it, and the app
  shows it everywhere.
- `<image>` with a type: `poster`, `backdrop` or `still`. A backdrop is
  artwork for the program or series, a still is a picture from the episode.
  The app uses backdrops and stills for its large backgrounds, with its own
  title beside them.

## Turn on the image cache

Turn on Tvheadend's image cache under
**Configuration → General → Image Cache** by ticking *Enabled*. Tvheadend then
downloads the pictures once and sends them to the app over HTSP, and the TV
never has to contact the guide's image servers. With the cache off, the app
loads each picture from the address in the guide, which works as long as the TV
can reach it.

## Artwork without title lettering

With typed pictures, the app shows the backdrop on the details pages, at the
top of the Guide, behind Home and Channels and on the cards at the top of
Home, beside its own title. Other airings, schedule rows, menus, confirmations
and the automatic recording editor show the episode's still. On-now cards, the
player's info, quick zap and the play and record choices keep the `<icon>`
picture. Programs without typed pictures show their `<icon>` picture in all
of these places.

This needs a Tvheadend build from its master branch from November 24, 2026 or
later; older builds don't have the setting. Then:

1. Go to **Configuration → Channel / EPG → EPG Grabber Modules** and select
   your XMLTV grabber.
2. Under *Programme image types*, tick *Backdrop* and *Still*. *Poster* costs
   cache space and memory and the app doesn't use it. All three are off by
   default.
3. Save. The pictures arrive with the next guide import.

Your XMLTV source has to list them, for example:

```xml
<programme start="20261129201500 +0100" stop="20261129211500 +0100"
           channel="ridge-earth">
  <title>Ridge Light</title>
  <icon src="https://img.example.com/ridge/card.jpg" />
  <image type="backdrop" orient="L">https://img.example.com/ridge/bg.jpg</image>
  <image type="still" orient="L">https://img.example.com/ridge/s2e3.jpg</image>
</programme>
```

When a program has several pictures of one type, Tvheadend takes the first
one, and for backdrops and stills the first landscape one (`orient="L"`).

## In the app

In Channels, *Program art* under **View options** switches the cards between
pictures and logos, separately for the Immersive and Grid layouts.

The app saves pictures on the TV. *Clear cache* in
[Settings → General](/help/settings/#general) deletes them, so they load again
from the server.
