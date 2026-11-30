# Website and manual

The site at https://tvhplayer.bernhardberger.at: the landing page, the manual
under `/help/`, the privacy policy and the imprint. It is built with Astro and
deployed to Cloudflare Pages by `.github/workflows/site.yml` when a release
becomes the public one (published as latest, or a beta pre-release promoted),
so the manual never describes features that haven't shipped publicly.

```sh
npm ci
npm run dev               # http://localhost:4321, without search
npm run build             # dist/, with the Pagefind search index
npm run build:cloudflare  # the same, with the analytics consent card
npm run check             # type-checks the consent code
npm run labels            # every *label* in the manual still exists in the app (runs before each build)
npm test                  # Playwright: consent, accessibility (axe) on every page, SEO files
```

Astro needs Node.js 22.23.4 or newer.

## Download addresses

`/get/android-tv/player` and `/get/android-tv/companion` redirect (302) to the
APKs of the newest GitHub release. Downloader short codes point at them, and
those can never be changed, so the paths are permanent. Before each build,
`npm run downloads` (`scripts/downloads.mjs`) asks GitHub for the latest
release, checks that both APKs exist and are listed in `SHA256SUMS`, and writes
`public/_redirects` and `src/generated/release.json`. If anything is missing
the build fails, so no address points at a file that isn't there. In CI it uses
the workflow's `GITHUB_TOKEN`; locally it works without one. Reserved for later
builds: `/get/android/player`, `/get/linux-x64/player`, `/get/linux-arm64/player`.

## Analytics consent

Cloudflare Web Analytics runs only after a visitor accepts it, and each
acceptance is recorded in a D1 database. The parts:

- `src/consent/notice-*.json`: the wording of the notice and its version. A new
  version asks every visitor again.
- `src/components/AnalyticsConsent.astro` and `src/scripts/consent.ts`: the card,
  the Privacy choices button in the footer, and the beacon, which loads only
  after a recorded acceptance.
- `functions/api/consent.ts`: the Pages Function that records, checks and
  withdraws receipts. `public/_routes.json` keeps every other path static.
- `migrations/`: the D1 schema. `workers/consent-cleanup.ts`
  (`wrangler.cleanup.jsonc`) deletes receipts 30 days after they expire or are
  withdrawn.

`npm run build` leaves all of this out; only `PUBLIC_HOSTING=cloudflare` (and
`npm run dev`) include it. The privacy page shows the Cloudflare and analytics
sections under the same condition.

## Cloudflare setup

Done once, before the first deploy:

1. Create the D1 database in the EU jurisdiction:
   `npx wrangler d1 create tvhplayer-consent --jurisdiction eu`, and put its ID
   into `database_id` in both `wrangler.jsonc` and `wrangler.cleanup.jsonc`.
2. Create the Pages project `tvheadend-player` for direct upload (no Git
   connection), production branch `main`, and add the custom domain
   `tvhplayer.bernhardberger.at`.
3. Add the site to Web Analytics without the automatic snippet, and store its
   site token as the repository variable `CLOUDFLARE_ANALYTICS_TOKEN`. The token
   ends up in the page source, so it isn't a secret.
4. Create an API token with Account → Cloudflare Pages: Edit, D1: Edit and
   Workers Scripts: Edit, and store it with the account ID as the secrets
   `CLOUDFLARE_API_TOKEN` and `CLOUDFLARE_ACCOUNT_ID` in the GitHub environment
   `website`.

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
- Manual screenshots: `public/help-shots/` holds captures from the app's
  offline capture lane, committed because making them needs the Android build.
  `scripts/help-shots.mjs` lists which capture each one comes from and the
  Gradle command that makes them; after a UI change, run that, then
  `npm run help-shots`, and commit the result.
- Video: the card previews in `public/video/` and the 1280×720 backgrounds in
  `public/video/bg/` (each with its first frame as a WebP still) are cut from
  fictional programmes generated for the capture fixtures. `video-sources.json`
  lists their sources and checksums.
- Font: `public/fonts/outfit-latin.woff2` is Outfit (SIL Open Font License,
  `public/fonts/OFL.txt`), subset to Latin from `../artwork/fonts/Outfit-variable.ttf`.
  `public/fonts/badge-sans*.woff2` are GitHub's Mona Sans 2.0.27 (Display SemiBold and
  Medium, SIL Open Font License, `public/fonts/OFL-badge-sans.txt`), cut down to the
  letters on the GitHub button. The licence reserves the name "Mona" for unmodified
  fonts, so the cuts are named Badge Sans.
- Google Play badge: `public/badges/google-play.svg` is Google's unmodified
  "Get it on Google Play" badge (English, digital, full color) from the Partner
  Marketing Hub. Google's badge guidelines apply: don't edit or recolor it, keep
  clear space of a quarter of its height, and show it only while the app is on
  Google Play. With the file present, the footer adds Google's trademark line;
  without it, the store button falls back to a drawn plate.
- Amazon Appstore badge: `public/badges/amazon-appstore.png` is Amazon's unmodified
  US English badge (black) from its Trademark Guidelines page
  (developer.amazon.com/support/legal/tuabg). Amazon allows it only on this site,
  only while the app is for sale in the Appstore, unaltered, with space around it,
  and linked to the app's page in the matching (US) store. It shows once
  `amazonStore` in `src/site.ts` is set.
