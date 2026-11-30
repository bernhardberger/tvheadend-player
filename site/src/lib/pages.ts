// Every public page with the source files that make it, for the sitemap and llms.txt.
import { getCollection } from 'astro:content';

export type SitePage = { path: string; title: string; description: string; sources: string[] };

export async function sitePages(): Promise<SitePage[]> {
  const help = (await getCollection('help')).sort((a, b) => a.data.order - b.data.order);
  return [
    {
      path: '/',
      title: 'Tvheadend Player',
      description: 'What the app does, what you need and where to get it.',
      sources: ['src/pages/index.astro', '../artwork/screenshots'],
    },
    {
      path: '/help/',
      title: 'Manual',
      description: 'How to set up and use Tvheadend Player.',
      sources: ['src/pages/help/index.astro', 'src/content/help'],
    },
    ...help.map((p) => ({
      path: `/help/${p.id}/`,
      title: p.data.title,
      description: p.data.description,
      sources: [`src/content/help/${p.id}.md`],
    })),
    {
      path: '/download/',
      title: 'Download',
      description: 'Get Tvheadend Player and its appliance companion for Android TV, Google TV and Fire TV.',
      sources: ['src/pages/download.astro'],
    },
    {
      path: '/privacy/',
      title: 'Privacy policy',
      description: 'What the app stores and sends, and what this website does with your visit.',
      sources: ['src/pages/privacy.astro', '../privacy-policy.md'],
    },
    {
      path: '/imprint/',
      title: 'Imprint',
      description: 'Disclosure under Austrian media law for this website.',
      sources: ['src/pages/imprint.astro'],
    },
  ];
}
