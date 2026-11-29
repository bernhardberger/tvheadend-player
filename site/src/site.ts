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
