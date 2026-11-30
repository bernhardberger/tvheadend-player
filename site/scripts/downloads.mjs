// Works out the newest GitHub release and writes the stable download addresses
// (/get/<platform>/<app>) as Cloudflare Pages redirects, plus the release facts the
// download page shows. Fails the build when the release, an asset or its checksum is
// missing, so no address ever points at a file that doesn't exist.
import { mkdirSync, writeFileSync } from 'node:fs';

const repo = 'bernhardberger/tvheadend-player';

// Permanent addresses: Downloader short codes point at them and can never change.
const downloads = [
  { path: '/get/android-tv/player', asset: (v) => `tvheadend-player-${v}-play.apk` },
  { path: '/get/android-tv/companion', asset: (v) => `tvheadend-player-${v}-appliance.apk` },
];

function fail(message) {
  console.error(`downloads: ${message}`);
  process.exit(1);
}

const headers = { Accept: 'application/vnd.github+json', 'User-Agent': 'tvheadend-player-site' };
if (process.env.GITHUB_TOKEN) headers.Authorization = `Bearer ${process.env.GITHUB_TOKEN}`;

const response = await fetch(`https://api.github.com/repos/${repo}/releases/latest`, { headers });
if (!response.ok) fail(`GitHub answered ${response.status} for the latest release`);
const release = await response.json();

const tag = release.tag_name;
if (!/^v\d+\.\d+\.\d+$/.test(tag ?? '')) fail(`unexpected tag ${tag}`);
const version = tag.slice(1);
const assets = new Map(release.assets.map((a) => [a.name, a]));

const sumsAsset = assets.get('SHA256SUMS');
if (!sumsAsset) fail(`${tag} has no SHA256SUMS`);
const sumsResponse = await fetch(sumsAsset.browser_download_url, { headers: { 'User-Agent': headers['User-Agent'] } });
if (!sumsResponse.ok) fail(`SHA256SUMS of ${tag} answered ${sumsResponse.status}`);
const sums = new Map(
  (await sumsResponse.text())
    .split('\n')
    .map((line) => line.trim().match(/^([0-9a-f]{64})\s+\*?(.+)$/))
    .filter(Boolean)
    .map((m) => [m[2], m[1]]),
);

const files = {};
const lines = [];
for (const download of downloads) {
  const name = download.asset(version);
  const asset = assets.get(name);
  if (!asset) fail(`${tag} has no asset ${name}`);
  const sha256 = sums.get(name);
  if (!sha256) fail(`SHA256SUMS of ${tag} doesn't list ${name}`);
  const url = `https://github.com/${repo}/releases/download/${tag}/${name}`;
  const head = await fetch(url, { method: 'HEAD', redirect: 'follow', headers: { 'User-Agent': headers['User-Agent'] } });
  if (!head.ok) fail(`${url} answered ${head.status}`);
  files[download.path] = { name, url, sha256, size: asset.size };
  lines.push(`${download.path} ${url} 302`, `${download.path}/ ${url} 302`);
}

writeFileSync(
  new URL('../public/_redirects', import.meta.url),
  `# Written by scripts/downloads.mjs for ${tag}. Do not edit.\n${lines.join('\n')}\n`,
);
mkdirSync(new URL('../src/generated/', import.meta.url), { recursive: true });
writeFileSync(
  new URL('../src/generated/release.json', import.meta.url),
  `${JSON.stringify({ tag, version, published: release.published_at, url: release.html_url, files }, null, 2)}\n`,
);
console.log(`downloads: ${tag}, ${lines.length} addresses`);
