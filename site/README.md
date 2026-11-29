# Website and manual

The site at https://tvhplayer.bernhardberger.at: the landing page, the manual
under `/help/` and the privacy policy. It is built with Astro and deployed to
GitHub Pages by `.github/workflows/site.yml` from release tags, so the manual
never describes features that haven't shipped.

```sh
npm ci
npm run dev      # http://localhost:4321, without search
npm run build    # dist/, with the Pagefind search index
npm run preview
```

Astro needs Node.js 22.23.4 or newer.

## Where things come from

- Manual pages: `src/content/help/*.md`. `order` in the front matter sets their
  place in the manual. Page URLs end up in QR codes in the app, so don't rename
  a file once a release links to it.
- Privacy policy: `../privacy-policy.md`, the same file the app shows under
  Settings → About.
- Screenshots: `npm run images` converts `../artwork/screenshots/*.png` to WebP
  in `public/screenshots/` (ignored by Git). It also writes the On now cards'
  key art and channel logos to `public/art/` from the fictional capture fixtures
  in `../app/src/test/resources/fixture-art/`. Channels outside the fixture pack
  have their art and logos ready-sized in `assets/onnow/`, copied as they are.
- Video: the card previews in `public/video/` and the 1280×720 backgrounds in
  `public/video/bg/` (each with its first frame as a WebP still) are cut from
  fictional programmes generated for the capture fixtures. `video-sources.json`
  lists their sources and checksums.
- Font: `public/fonts/outfit-latin.woff2` is Outfit (SIL Open Font License,
  `public/fonts/OFL.txt`), subset to Latin from `../artwork/fonts/Outfit-variable.ttf`.
- Google Play badge: Google's badge can't be redistributed from this repository.
  Download it from Google's Partner Marketing Hub and save it as
  `public/badges/google-play.svg`; the store button and the trademark line in the
  footer switch to it on the next build.
