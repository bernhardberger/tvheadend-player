import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { readdirSync } from 'node:fs';

// Every page, as search engines and assistive technology see it: the manual's pages are its Markdown files.
const manual = readdirSync(new URL('../src/content/help/', import.meta.url))
  .filter((name) => name.endsWith('.md'))
  .map((name) => `/help/${name.replace(/\.md$/, '')}/`);
const pages = ['/', '/help/', ...manual, '/download/', '/privacy/', '/imprint/'];
// An address without a page gets the 404 page.
const missing = '/no-such-page/';
const site = 'https://tvhplayer.bernhardberger.at';

test.beforeEach(async ({ context }) => {
  // The site loads nothing from other hosts until a visitor allows analytics.
  await context.route('https://**/*', (route) => route.abort());
});

for (const theme of ['dark', 'light']) {
  for (const width of [390, 1440]) {
    test(`every page passes axe, ${theme} at ${width} px`, async ({ page }) => {
      await page.addInitScript((t) => localStorage.setItem('theme', t), theme);
      await page.setViewportSize({ width, height: 900 });
      for (const path of [...pages, missing]) {
        await page.goto(path);
        // Let entrances (the consent card, scroll reveals) finish; looping motion keeps running.
        await page.evaluate(() => Promise.all(document.getAnimations()
          .filter((a) => a.effect?.getTiming().iterations !== Infinity)
          .map((a) => a.finished.catch(() => {}))));
        const results = await new AxeBuilder({ page })
          .withTags(['wcag2a', 'wcag2aa', 'wcag21aa', 'wcag22aa'])
          // The orange "Player" is part of the logotype, which WCAG 1.4.3 exempts from contrast.
          .exclude('.wordmark .p')
          .analyze();
        expect.soft(results.violations.map((v) => ({ id: v.id, nodes: v.nodes.map((n) => `${n.target.join(' ')}: ${n.failureSummary?.split('\n')[1]?.trim()}`) })), path).toEqual([]);
      }
    });
  }
}

test('every page has its own title, one h1, a canonical address, a preview image and valid structured data', async ({ page }) => {
  const titles = new Set<string>();
  for (const path of pages) {
    await page.goto(path);
    titles.add(await page.title());
    await expect(page.locator('h1'), path).toHaveCount(1);
    await expect(page.locator('link[rel="canonical"]'), path).toHaveAttribute('href', `${site}${path}`);
    await expect(page.locator('meta[name="description"]'), path).toHaveAttribute('content', /.{50,}/);
    await expect(page.locator('meta[property="og:image"]'), path).toHaveAttribute('content', `${site}/og.png`);
    for (const json of await page.locator('script[type="application/ld+json"]').allTextContents()) {
      const data = JSON.parse(json);
      expect(data['@context'], path).toBe('https://schema.org');
    }
  }
  expect(titles.size).toBe(pages.length);
  const types = await page.request.get('/').then((r) => r.text()).then((html) => html.match(/"@type":"[A-Za-z]+"/g));
  expect(types).toEqual(expect.arrayContaining(['"@type":"SoftwareApplication"', '"@type":"WebSite"']));
});

test('an address without a page answers 404 with a page search engines leave out, and number keys tune', async ({ page }) => {
  const response = await page.goto(missing);
  expect(response?.status()).toBe(404);
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', 'noindex');
  await expect(page.locator('link[rel="canonical"]')).toHaveCount(0);
  await page.keyboard.press('7');
  await expect(page.locator('[data-tune]')).toContainText('No channel');
  // Escape drops the entry, as Back does on the remote.
  await page.keyboard.press('Escape');
  await page.keyboard.press('3');
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(/\/help\/$/);
});

test('the sitemap lists every page, robots.txt points to it, and llms.txt links only to pages that exist', async ({ request }) => {
  const sitemap = await (await request.get('/sitemap.xml')).text();
  const listed = [...sitemap.matchAll(/<loc>(.*?)<\/loc>/g)].map((m) => m[1].replace(site, ''));
  expect(listed.sort()).toEqual([...pages].sort());
  expect(await (await request.get('/robots.txt')).text()).toContain(`Sitemap: ${site}/sitemap.xml`);
  for (const file of ['/llms.txt', '/llms-full.txt']) {
    const text = await (await request.get(file)).text();
    for (const [, path] of text.matchAll(new RegExp(`${site.replace(/\./g, '\\.')}(/[^)\\s#]*)`, 'g'))) {
      expect((await request.get(path)).status(), `${file} → ${path}`).toBe(200);
    }
  }
});
