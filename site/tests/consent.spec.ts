import { test, expect } from '@playwright/test';
import type { Page, BrowserContext } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { policy, STORAGE_KEY, sixMonthsFrom } from '../src/lib/consent';

const ORIGIN = 'http://localhost:4341';
// Exercise page-load and unload transports without sending any data to Cloudflare.
const stub = `
  window.__analyticsLoaded = true;
  const url = 'https://cloudflareinsights.com/cdn-cgi/rum';
  const xhr = new XMLHttpRequest(); xhr.open('POST', url); xhr.send('{}');
  document.addEventListener('visibilitychange', () => navigator.sendBeacon(url, '{}'));
  window.addEventListener('pagehide', () => navigator.sendBeacon(url, '{}'));
`;
const beacon = process.env.CF_BEACON_FILE ? readFileSync(process.env.CF_BEACON_FILE, 'utf8') : stub;

async function intercept(context: BrowserContext) {
  const traffic: string[] = [];
  await context.route('https://**/*', async route => {
    const url = route.request().url();
    traffic.push(url);
    if (url.startsWith('https://static.cloudflareinsights.com/beacon.min.js')) {
      await route.fulfill({ contentType: 'application/javascript', body: beacon });
    } else if (url.startsWith('https://cloudflareinsights.com/cdn-cgi/rum')) {
      await route.fulfill({ status: 204, headers: { 'Access-Control-Allow-Origin': ORIGIN } });
    } else await route.abort();
  });
  return traffic;
}

async function choice(page: Page) {
  return page.evaluate(key => JSON.parse(localStorage.getItem(key) ?? 'null'), STORAGE_KEY);
}
async function accept(page: Page) {
  await page.getByRole('button', { name: 'Sure, go ahead', exact: true }).click();
  await expect(page.locator('.analytics-note')).toBeHidden();
  await expect.poll(async () => (await choice(page))?.choice).toBe('accepted');
}
async function withdraw(page: Page) {
  await page.getByRole('button', { name: 'Privacy choices', exact: true }).click();
  await page.getByRole('button', { name: 'Turn off statistics', exact: true }).click();
  await expect.poll(async () => (await choice(page))?.choice).toBe('declined');
  await expect.poll(async () => (await choice(page))?.pendingWithdrawal).toBeUndefined();
}

test('API validates origins and input; acceptance retry is stable and withdrawal cannot be undone by replay', async ({ request }) => {
  const headers = { Origin: ORIGIN };
  const data = { action: 'accept', noticeVersion: policy.version, requestId: crypto.randomUUID() };
  expect((await request.post('/api/consent', { data })).status()).toBe(403);
  expect((await request.post('/api/consent', { headers: { Origin: 'https://evil.example' }, data })).status()).toBe(403);
  expect((await request.get('/api/consent')).status()).toBe(405);
  expect((await request.post('/api/consent', { headers, data: { ...data, extra: 'ignored?' } })).status()).toBe(400);
  expect((await request.post('/api/consent', { headers, data: { ...data, requestId: "' OR 1=1 --" } })).status()).toBe(400);
  expect((await request.post('/api/consent', { headers, data: { ...data, noticeVersion: 'old' } })).status()).toBe(409);
  expect((await request.post('/api/consent', { headers, data: { ...data, requestId: 'a'.repeat(2048) } })).status()).toBe(400);
  const first = await request.post('/api/consent', { headers, data });
  expect(first.headers()['cache-control']).toBe('no-store');
  const original = (await first.json()).receipt;
  expect(original.expiresAt).toBe(sixMonthsFrom(original.acceptedAt));
  const retry = await request.post('/api/consent', { headers, data });
  expect((await retry.json()).receipt).toEqual(original);
  await request.post('/api/consent', { headers, data: { action: 'withdraw', receiptId: original.id } });
  const status = await request.post('/api/consent', { headers, data: { action: 'status', receiptId: original.id } });
  expect((await status.json()).receipt.withdrawnAt).toEqual(expect.any(Number));
  expect((await request.post('/api/consent', { headers, data })).status()).toBe(409);
});

test('nothing is sent before consent or after refusal; refusal survives navigation and restart', async ({ page, context, browser }) => {
  const traffic = await intercept(context);
  const calls: string[] = [];
  page.on('request', req => { if (req.url().includes('/api/consent')) calls.push(req.url()); });
  await page.goto('/');
  await expect(page.locator('.analytics-note')).toBeVisible();
  expect(traffic).toHaveLength(0);
  await page.getByRole('button', { name: 'No thanks', exact: true }).click();
  const saved = await choice(page);
  expect(saved.choice).toBe('declined');
  expect(saved.expiresAt).toBeGreaterThan(Date.now() + 180 * 86400000);
  await page.goto('/help/');
  await expect(page.locator('.analytics-note')).toBeHidden();
  expect(calls).toHaveLength(0); expect(traffic).toHaveLength(0);
  const restarted = await browser.newContext({ storageState: await context.storageState() });
  await intercept(restarted);
  const second = await restarted.newPage(); await second.goto(ORIGIN);
  await expect(second.locator('.analytics-note')).toBeHidden();
  await restarted.close();
});

test('acceptance waits for D1; withdrawal blocks unload beacons and records server time', async ({ page, context, request }) => {
  const traffic = await intercept(context);
  // HTTP LAN previews have getRandomValues but not randomUUID.
  await page.addInitScript(() => Object.defineProperty(crypto, 'randomUUID', { value: undefined }));
  await page.goto('/');
  await accept(page);
  const saved = await choice(page);
  await expect.poll(() => traffic.filter(url => url.includes('beacon.min.js')).length).toBe(1);
  await page.goto('/help/');
  await expect.poll(() => traffic.filter(url => url.includes('beacon.min.js')).length).toBe(2);
  // Let the on-load beacon complete before measuring withdrawal-only traffic.
  await page.waitForLoadState('networkidle');
  const before = traffic.length;
  await withdraw(page);
  await page.waitForLoadState('networkidle');
  expect(traffic.length).toBe(before);
  const status = await request.post('/api/consent', {
    headers: { Origin: ORIGIN }, data: { action: 'status', receiptId: saved.receiptId },
  });
  expect((await status.json()).receipt.withdrawnAt).toEqual(expect.any(Number));
  await page.getByRole('button', { name: 'Privacy choices', exact: true }).click();
  await expect(page.locator('.note-status')).toHaveText('Usage statistics: off');
  await expect(page.locator('.note-receipt')).toContainText(saved.receiptId);
});

test('database failure keeps analytics off and leaves refusal available', async ({ page, context }) => {
  const traffic = await intercept(context);
  await page.route('**/api/consent', route => route.fulfill({ status: 503, body: '{}' }));
  await page.goto('/');
  await page.getByRole('button', { name: 'Sure, go ahead', exact: true }).click();
  await expect(page.locator('.note-error')).toContainText('could not save');
  expect(traffic).toHaveLength(0);
  await page.getByRole('button', { name: 'No thanks', exact: true }).click();
  expect((await choice(page)).choice).toBe('declined');
});

for (const failure of ['unavailable', 'missing', 'invalid', 'network'] as const) {
  test(`receipt verification ${failure} shows a fresh prompt and requires a new acceptance`, async ({ page, context }) => {
    const traffic = await intercept(context);
    await page.goto('/'); await accept(page);
    const original = await choice(page);
    await page.waitForLoadState('networkidle');
    await page.route('**/api/consent', async route => {
      if (route.request().postDataJSON().action !== 'status') return route.continue();
      if (failure === 'network') return route.abort();
      await route.fulfill({ status: failure === 'unavailable' ? 503 : failure === 'missing' ? 404 : 200,
        contentType: 'application/json', body: '{}' });
    });
    await page.reload();
    await expect(page.getByRole('button', { name: 'Sure, go ahead', exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'No thanks', exact: true })).toBeVisible();
    await expect(page.locator('.note-error')).toBeEmpty();
    await expect(page.locator('.note-status')).toBeHidden();
    await expect(page.locator('.note-receipt')).toBeHidden();
    await expect(page.locator('[data-consent-beacon]')).toHaveCount(0);
    expect(await choice(page)).toBeNull();
    const before = traffic.length;
    await page.unroute('**/api/consent');
    await page.reload();
    await expect(page.getByRole('button', { name: 'Sure, go ahead', exact: true })).toBeVisible();
    expect(traffic.length).toBe(before);
    await accept(page);
    expect((await choice(page)).receiptId).not.toBe(original.receiptId);
    await expect(page.locator('[data-consent-beacon]')).toHaveCount(1);
  });
}

test('failed withdrawal is locally immediate and retries after recovery', async ({ page, context }) => {
  const traffic = await intercept(context);
  await page.goto('/'); await accept(page); await page.waitForLoadState('networkidle');
  await page.route('**/api/consent', async route => {
    if (route.request().postDataJSON().action === 'withdraw') await route.fulfill({ status: 503, body: '{}' });
    else await route.continue();
  });
  const before = traffic.length;
  await page.getByRole('button', { name: 'Privacy choices', exact: true }).click();
  await page.getByRole('button', { name: 'Turn off statistics', exact: true }).click();
  await expect.poll(async () => (await choice(page))?.choice).toBe('declined');
  expect((await choice(page)).pendingWithdrawal).toBeTruthy();
  expect(traffic.length).toBe(before);
  await page.unroute('**/api/consent');
  await page.reload();
  await expect.poll(async () => (await choice(page))?.pendingWithdrawal).toBeUndefined();
  expect(traffic.length).toBe(before);
});

test('storage denial fails closed', async ({ page, context }) => {
  const traffic = await intercept(context);
  await page.addInitScript(() => {
    Storage.prototype.setItem = () => { throw new DOMException('Blocked', 'SecurityError'); };
  });
  await page.goto('/');
  await page.getByRole('button', { name: 'Sure, go ahead', exact: true }).click();
  await expect(page.locator('.note-error')).toContainText('Analytics stays off');
  expect(traffic).toHaveLength(0);
});

test('cross-tab withdrawal stops an already running beacon', async ({ page, context }) => {
  const traffic = await intercept(context);
  await page.goto('/'); await accept(page);
  const other = await context.newPage(); await other.goto(ORIGIN);
  await expect.poll(() => traffic.filter(url => url.includes('beacon.min.js')).length).toBe(2);
  await page.waitForLoadState('networkidle'); await other.waitForLoadState('networkidle');
  await withdraw(other);
  await expect(page.locator('[data-consent-beacon]')).toHaveCount(0);
  expect((await choice(page)).choice).toBe('declined');
});

test('expiry and changed notice require a fresh choice', async ({ page, context }) => {
  const traffic = await intercept(context);
  await page.goto('/'); await accept(page);
  await page.evaluate(key => {
    const saved = JSON.parse(localStorage.getItem(key)!); saved.expiresAt = Date.now() - 1000;
    localStorage.setItem(key, JSON.stringify(saved));
  }, STORAGE_KEY);
  await page.reload();
  await expect(page.locator('.analytics-note')).toBeVisible();
  await expect(page.locator('[data-consent-beacon]')).toHaveCount(0);
  await page.evaluate(key => {
    localStorage.setItem(key, JSON.stringify({ version: 'old', choice: 'declined', expiresAt: Date.now() + 86400000 }));
  }, STORAGE_KEY);
  const count = traffic.length;
  await page.reload(); await expect(page.locator('.analytics-note')).toBeVisible();
  expect(traffic.length).toBe(count);
});

test('scheduled cleanup deletes due receipts but preserves current evidence', async ({ request }) => {
  const headers = { Origin: ORIGIN };
  const create = async () => (await (await request.post('/api/consent', { headers,
    data: { action: 'accept', noticeVersion: policy.version, requestId: crypto.randomUUID() },
  })).json()).receipt;
  const due = await create(); const current = await create();
  // Local emulation only. Artificially age one receipt to exercise the cron handler.
  execFileSync('node_modules/.bin/wrangler', ['d1', 'execute', 'tvhplayer-consent', '--local',
    '--command', `UPDATE consent_receipts SET delete_after = 1 WHERE id = '${due.id}'`]);
  expect((await request.get('http://localhost:4342/cdn-cgi/local/scheduled')).ok()).toBe(true);
  const rows = JSON.parse(execFileSync('node_modules/.bin/wrangler', ['d1', 'execute', 'tvhplayer-consent',
    '--local', '--json', '--command', `SELECT id FROM consent_receipts WHERE id IN ('${due.id}', '${current.id}')`],
  { encoding: 'utf8' }));
  expect(rows[0].results).toEqual([{ id: current.id }]);
});

test('keyboard controls, privacy link, responsive layout and contrast', async ({ page, context }) => {
  await intercept(context);
  for (const width of [320, 390, 768, 1440]) {
    await page.setViewportSize({ width, height: 900 }); await page.goto('/');
    await expect(page.locator('.analytics-note')).toBeVisible();
    await page.locator('.analytics-note').evaluate(element =>
      Promise.all(element.getAnimations().map(animation => animation.finished)));
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    const results = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21aa', 'wcag22aa']).analyze();
    expect(results.violations).toEqual([]);
    await page.screenshot({ path: `test-results/consent-${width}.png`, fullPage: false });
  }
  await page.getByRole('link', { name: 'Privacy details', exact: true }).click();
  await expect(page).toHaveURL(/\/privacy\/#analytics/);
  await expect(page.locator('#analytics')).toBeVisible();
  await page.getByRole('button', { name: 'Privacy choices', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Allow statistics', exact: true })).toBeFocused();
  await page.keyboard.press('Escape');
  await expect(page.getByRole('button', { name: 'Privacy choices', exact: true })).toBeFocused();
});
