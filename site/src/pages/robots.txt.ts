import type { APIRoute } from 'astro';
import { siteUrl } from '../seo';

// Everyone may read the site, search engines and AI crawlers alike; only the consent endpoint is off limits.
export const GET: APIRoute = () =>
  new Response(`User-agent: *
Allow: /
Disallow: /api/

Sitemap: ${siteUrl}/sitemap.xml
`, { headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
