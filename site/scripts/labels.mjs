// Fails the build when the manual names a button, setting or message the app no longer has.
// Every *italic* or **bold** span in the manual is a label; a path like
// "Settings → Playback → Stream profile" is checked part by part. Each part must be one of the
// app's English strings, or be listed in labels-allowed.txt (Tvheadend's own menus, remote keys
// and other words the manual emphasizes that aren't app strings).
import { readFile, readdir } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';

const root = new URL('../../', import.meta.url);
// The English resources of each module; strings are split over several files per folder.
const valueDirs = ['presentation/src/main/res/values/', 'app/src/main/res/values/', 'appliance/src/main/res/values/'];
const manualDir = new URL('../src/content/help/', import.meta.url);
const allowedFile = new URL('../labels-allowed.txt', import.meta.url);

const normalize = (s) =>
  s
    .replace(/[‘’]/g, "'")
    .replace(/[“”]/g, '"')
    .replace(/\s+/g, ' ')
    .trim()
    .replace(/[.:…]+$/, '')
    .replace(/\.\.\.$/, '')
    .trim()
    .toLowerCase();

const unescapeXml = (s) =>
  s
    .replace(/<[^>]+>/g, '')
    .replace(/\\n/g, ' ')
    .replace(/\\u([0-9a-fA-F]{4})/g, (_, hex) => String.fromCharCode(parseInt(hex, 16)))
    .replace(/\\(['"@?])/g, '$1')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&apos;/g, "'")
    .replace(/&#8230;/g, '…')
    .replace(/&amp;/g, '&')
    .replace(/^"(.*)"$/s, '$1');

const exact = new Set();
const patterns = [];
const stringFiles = [];
for (const dir of valueDirs) {
  for (const name of await readdir(fileURLToPath(new URL(dir, root)))) if (name.endsWith('.xml')) stringFiles.push(dir + name);
}
for (const file of stringFiles) {
  const xml = await readFile(fileURLToPath(new URL(file, root)), 'utf8');
  for (const [, body] of xml.matchAll(/<(?:string|item)\b[^>]*>([\s\S]*?)<\/(?:string|item)>/g)) {
    const text = normalize(unescapeXml(body));
    if (!text) continue;
    if (/%(\d+\$)?[sd]/.test(text)) {
      // A string that is mostly placeholders ("S%1$d", "%1$s • %2$s") would match almost anything.
      if (text.replace(/%(\d+\$)?[sd]/g, '').replace(/[^a-z]/g, '').length < 4) continue;
      const source = text
        .split(/(%(?:\d+\$)?[sd])/)
        .map((part) => (/^%/.test(part) ? (part.endsWith('d') ? '\\d+' : '.+') : part.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')))
        .join('');
      patterns.push(new RegExp(`^${source}$`));
    } else exact.add(text);
  }
}

const allowed = new Set(
  (await readFile(fileURLToPath(allowedFile), 'utf8'))
    .split('\n')
    .map((line) => line.replace(/#.*/, ''))
    .filter((line) => line.trim())
    .map(normalize),
);

const known = (label) => {
  const n = normalize(label);
  return allowed.has(n) || exact.has(n) || patterns.some((p) => p.test(n));
};

const problems = [];
for (const name of (await readdir(manualDir)).filter((f) => f.endsWith('.md')).sort()) {
  const text = await readFile(fileURLToPath(new URL(name, manualDir)), 'utf8');
  const body = text
    .replace(/^---[\s\S]*?\n---\n/, '')
    .replace(/```[\s\S]*?```/g, '')
    .replace(/`[^`\n]*`/g, '');
  const lines = body.split('\n');
  const offset = text.split('\n').length - lines.length;
  lines.forEach((line, i) => {
    // **bold** first, then *italic* in what's left.
    const spans = [];
    const rest = line.replace(/\*\*([^*]+?)\*\*/g, (_, s) => (spans.push(s), ' '));
    for (const [, s] of rest.matchAll(/(?<![\w*])\*([^*\s][^*]*?)\*(?![\w*])/g)) spans.push(s);
    for (const span of spans) {
      if (known(span)) continue;
      for (const part of span.split(/\s*→\s*/)) {
        if (!known(part)) problems.push(`${name}:${i + 1 + offset}: "${part}"${part === span ? '' : ` in "${span}"`}`);
      }
    }
  });
}

if (problems.length) {
  console.error(`labels: ${problems.length} emphasized labels match no app string and aren't in labels-allowed.txt:`);
  for (const p of problems) console.error(`  ${p}`);
  console.error('Fix the manual to match the app, or add a non-app term to site/labels-allowed.txt.');
  process.exit(1);
}
console.log('labels: every emphasized label in the manual matches the app or labels-allowed.txt');
