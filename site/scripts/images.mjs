// Writes the site's WebP images into public/screenshots/ and public/art/ from the repo's own
// sources, so the site never carries a second copy of a screenshot.
import { copyFile, mkdir, readdir, rm } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';

const path = (url) => fileURLToPath(url);

const out = new URL('../public/screenshots/', import.meta.url);
const screenshots = new URL('../../artwork/screenshots/', import.meta.url);
// The landing page's On now cards: fictional key art and channel marks from the capture fixtures.
const fixtures = new URL('../../app/src/test/resources/fixture-art/', import.meta.url);
const artOut = new URL('../public/art/', import.meta.url);
const art = ['ridge-light', 'harbor-kickoff', 'paper-kite-tales', 'ion-wake', 'harbor-lights-live'];
const picons = ['ridge-earth', 'harbor-sport', 'kite-kids', 'ion-frame', 'harbor-lights', 'foundry-docs'];
// The rest of the row comes from the same creative-assets batch but isn't in the fixture pack;
// assets/onnow/ holds those, already sized (see video-sources.json).
const onnow = new URL('../assets/onnow/', import.meta.url);

await rm(out, { recursive: true, force: true });
await mkdir(out, { recursive: true });
await rm(artOut, { recursive: true, force: true });
await mkdir(artOut, { recursive: true });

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
for (const name of art) {
  jobs.push(
    sharp(path(new URL(`art/${name}.jpg`, fixtures)))
      .resize({ width: 640 })
      .webp({ quality: 78 })
      .toFile(path(new URL(`${name}.webp`, artOut))),
  );
}
for (const name of picons) {
  jobs.push(
    sharp(path(new URL(`picons/${name}.png`, fixtures)))
      .resize({ width: 200 })
      .webp({ quality: 90 })
      .toFile(path(new URL(`logo-${name}.webp`, artOut))),
  );
}
for (const name of await readdir(onnow)) {
  if (name.endsWith('.webp')) jobs.push(copyFile(path(new URL(name, onnow)), path(new URL(name, artOut))));
}
// Link previews use the repo's social preview; home-screen icons get the symbol on the dark surface.
const artwork = new URL('../../artwork/', import.meta.url);
const publicDir = new URL('../public/', import.meta.url);
jobs.push(copyFile(path(new URL('github-social-preview.png', artwork)), path(new URL('og.png', publicDir))));
jobs.push(
  sharp(path(new URL('tvheadend-player-symbol.svg', artwork)), { density: 300 })
    .resize({ width: 140, height: 140, fit: 'contain', background: '#0F1014' })
    .extend({ top: 20, bottom: 20, left: 20, right: 20, background: '#0F1014' })
    .flatten({ background: '#0F1014' })
    .png()
    .toFile(path(new URL('apple-touch-icon.png', publicDir))),
);
// The 404 page glows like the app's start-up screen, with the app's own plate.
jobs.push(copyFile(
  path(new URL('../../app/src/main/res/drawable-nodpi/startup_background_plate.webp', import.meta.url)),
  path(new URL('startup-plate.webp', artOut)),
));
jobs.push(copyFile(path(new URL('tvheadend-player-appliance-symbol.svg', artwork)), path(new URL('appliance-symbol.svg', artOut))));
await Promise.all(jobs);
console.log(`images: ${jobs.length} files in public/screenshots/ and public/art/`);
