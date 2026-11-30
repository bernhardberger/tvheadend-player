import type { APIRoute } from 'astro';
import { sitePages } from '../lib/pages';
import { appName, siteUrl, summary } from '../seo';
import { amazonStore, github, onPlay, playStore, releases } from '../site';

// The llms.txt format (llmstxt.org): a short Markdown index for language models.
export const GET: APIRoute = async () => {
  const pages = await sitePages();
  const link = (p: { path: string; title: string; description: string }) => `- [${p.title}](${siteUrl}${p.path}): ${p.description}`;
  const manual = pages.filter((p) => p.path.startsWith('/help/') && p.path !== '/help/');
  const other = pages.filter((p) => p.path === '/privacy/' || p.path === '/imprint/');
  const text = `# ${appName}

> ${summary}

${appName} needs Tvheadend 4.3 or newer (HTSP 36 or newer) and a TV with Android 9 or newer. It is free software under the GPLv3 and is not part of the Tvheadend project. The whole manual as one file: ${siteUrl}/llms-full.txt

## Manual

${manual.map(link).join('\n')}

## Get the app

${onPlay ? `- [Google Play](${playStore}): ${appName} on Google Play\n` : ''}${amazonStore ? `- [Amazon Appstore](${amazonStore}): ${appName} for Fire TV\n` : ''}- [GitHub releases](${releases}): APK downloads and release notes
- [Source code](${github}): the GitHub repository, issues and bug reports

## Optional

${other.map(link).join('\n')}
`;
  return new Response(text, { headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
};
