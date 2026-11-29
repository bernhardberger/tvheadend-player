import type { APIRoute } from 'astro';
import { sitePages } from '../lib/pages';
import { lastModified, siteUrl } from '../seo';

export const GET: APIRoute = async () => {
  const urls = (await sitePages()).map((page) => {
    const modified = lastModified(...page.sources);
    return `  <url><loc>${siteUrl}${page.path}</loc>${modified ? `<lastmod>${modified}</lastmod>` : ''}</url>`;
  });
  const xml = `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
${urls.join('\n')}
</urlset>
`;
  return new Response(xml, { headers: { 'Content-Type': 'application/xml; charset=utf-8' } });
};
