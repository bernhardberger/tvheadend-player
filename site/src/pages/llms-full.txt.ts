import type { APIRoute } from 'astro';
import { getCollection } from 'astro:content';
import { appName, siteUrl, summary } from '../seo';

// The whole manual as plain Markdown, with links made absolute so it reads correctly anywhere.
export const GET: APIRoute = async () => {
  const pages = (await getCollection('help')).sort((a, b) => a.data.order - b.data.order);
  const absolute = (md: string) => md.replace(/\]\(\//g, `](${siteUrl}/`);
  const body = pages
    .map((p) => `# ${p.data.title}\n\nSource: ${siteUrl}/help/${p.id}/\n\n${p.data.description}\n\n${absolute(p.body ?? '').trim()}`)
    .join('\n\n---\n\n');
  const text = `# ${appName} manual\n\n> ${summary}\n\n${body}\n`;
  return new Response(text, { headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
};
