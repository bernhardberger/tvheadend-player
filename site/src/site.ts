import { existsSync } from 'node:fs';
import { resolve } from 'node:path';

export const github = 'https://github.com/bernhardberger/tvheadend-player';
export const releases = `${github}/releases/latest`;
export const issues = `${github}/issues`;
export const bugReport = `${github}/issues/new?template=bug_report.yml`;
export const playStore = 'https://play.google.com/store/apps/details?id=at.bernhardberger.tvhplayer';

/**
 * Google's official "Get it on Google Play" badge. Google's terms don't allow
 * redistributing it from here, so it is added by hand from the Partner Marketing
 * Hub. Until the file exists, the store button falls back to the drawn plate.
 * Builds run with site/ as the working directory.
 */
export const playBadge = existsSync(resolve('public/badges/google-play.svg'))
  ? '/badges/google-play.svg'
  : undefined;

/**
 * Whether the app is published on Google Play. Until then the store page only opens for
 * testers, and Google allows its badge only for apps available there, so the site shows a
 * "Join the beta" button instead of the badge and leaves the store link out. On the store
 * release: set this to true and rewrite "Install the app" in src/content/help/get-started.md.
 */
export const onPlay = false;
export const joinBeta = '/help/get-started/#join-the-beta';

/** Stable download addresses; scripts/downloads.mjs points them at the newest release. */
export const getPlayer = '/get/android-tv/player';
export const getCompanion = '/get/android-tv/companion';

/**
 * Codes for the Downloader app (aftv.news, created 2026-11-30) that lead to the addresses above.
 * They are permanent and can't be edited, so the two addresses must stay.
 */
export const downloaderCodes = { player: '3059215', companion: '7180979' };
