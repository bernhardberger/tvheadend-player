// Writes the site's WebP images into public/screenshots/ from the repo's own
// sources, so the site never carries a second copy of a screenshot.
import { mkdir, readdir, rm } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';

const path = (url) => fileURLToPath(url);

const out = new URL('../public/screenshots/', import.meta.url);
const screenshots = new URL('../../artwork/screenshots/', import.meta.url);
// The landing page's background: a fictional programme still from the capture fixtures.
const hero = new URL('../../app/src/test/resources/fixture-art/art/still-ridge-light.jpg', import.meta.url);

await rm(out, { recursive: true, force: true });
await mkdir(out, { recursive: true });

const jobs = [];
for (const name of await readdir(screenshots)) {
  if (!name.endsWith('.png')) continue;
  jobs.push(
    sharp(path(new URL(name, screenshots)))
      .resize({ width: 1280, withoutEnlargement: true })
      .webp({ quality: 80 })
      .toFile(path(new URL(name.replace(/\.png$/, '.webp'), out))),
  );
}
for (const width of [1280, 960]) {
  const suffix = width === 1280 ? '' : `-${width}`;
  jobs.push(
    sharp(path(hero))
      .resize({ width, withoutEnlargement: true })
      .webp({ quality: 80 })
      .toFile(path(new URL(`hero-landscape${suffix}.webp`, out))),
  );
}
await Promise.all(jobs);
console.log(`images: ${jobs.length} files in public/screenshots/`);
