// What search engines and AI crawlers read about the site: page dates and structured data.
// Builds run with site/ as the working directory.
import { execFileSync } from 'node:child_process';
import { amazonStore, github, onPlay, playStore, releases } from './site';

export const siteUrl = 'https://tvhplayer.bernhardberger.at';
export const appName = 'Tvheadend Player';
export const summary =
  'A Tvheadend client for Android TV and Google TV, built around the remote. Live TV, the program guide and recordings from your own Tvheadend server.';

const ids = {
  website: `${siteUrl}/#website`,
  author: `${siteUrl}/#author`,
  app: `${siteUrl}/#app`,
};

/** Date of the last commit that touched any of these files (relative to site/), if Git knows. */
export function lastModified(...files: string[]): string | undefined {
  try {
    const out = execFileSync('git', ['log', '-1', '--format=%cI', '--', ...files], { encoding: 'utf8' }).trim();
    return out || undefined;
  } catch {
    return undefined;
  }
}

const author = {
  '@type': 'Person',
  '@id': ids.author,
  name: 'Bernhard Berger',
  url: 'https://bernhardberger.at/',
};

const website = {
  '@type': 'WebSite',
  '@id': ids.website,
  url: `${siteUrl}/`,
  name: appName,
  description: summary,
  inLanguage: 'en-US',
  publisher: { '@id': ids.author },
};

/** The landing page: the site, its author and the app. */
export function landingGraph(screenshots: string[]) {
  return {
    '@context': 'https://schema.org',
    '@graph': [
      website,
      author,
      {
        '@type': 'SoftwareApplication',
        '@id': ids.app,
        name: appName,
        description: summary,
        url: `${siteUrl}/`,
        applicationCategory: 'MultimediaApplication',
        operatingSystem: 'Android TV and Google TV, Android 9 or newer',
        softwareRequirements: 'A Tvheadend server, version 4.3 or newer (HTSP 36 or newer)',
        isAccessibleForFree: true,
        offers: { '@type': 'Offer', price: '0', priceCurrency: 'EUR' },
        ...(onPlay ? { installUrl: playStore } : {}),
        downloadUrl: releases,
        license: 'https://www.gnu.org/licenses/gpl-3.0.html',
        author: { '@id': ids.author },
        screenshot: screenshots.map((s) => `${siteUrl}/screenshots/${s}.webp`),
        sameAs: [github, ...(onPlay ? [playStore] : []), ...(amazonStore ? [amazonStore] : [])],
      },
    ],
  };
}

/** A manual page: the article and where it sits in the manual. */
export function manualGraph(page: { url: string; title: string; description: string; modified?: string }) {
  return {
    '@context': 'https://schema.org',
    '@graph': [
      {
        '@type': 'TechArticle',
        headline: page.title,
        description: page.description,
        url: page.url,
        inLanguage: 'en-US',
        ...(page.modified && { dateModified: page.modified }),
        author: author,
        isPartOf: { '@id': ids.website },
        about: { '@type': 'SoftwareApplication', '@id': ids.app, name: appName },
      },
      {
        '@type': 'BreadcrumbList',
        itemListElement: [
          { '@type': 'ListItem', position: 1, name: 'Manual', item: `${siteUrl}/help/` },
          { '@type': 'ListItem', position: 2, name: page.title, item: page.url },
        ],
      },
    ],
  };
}

/** The manual's overview: the list of its pages. */
export function manualIndexGraph(pages: { url: string; title: string }[]) {
  return {
    '@context': 'https://schema.org',
    '@type': 'CollectionPage',
    name: `${appName} manual`,
    url: `${siteUrl}/help/`,
    inLanguage: 'en-US',
    isPartOf: { '@id': ids.website },
    about: { '@type': 'SoftwareApplication', '@id': ids.app, name: appName },
    hasPart: pages.map((p) => ({ '@type': 'TechArticle', headline: p.title, url: p.url })),
  };
}
