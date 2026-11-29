import { defineConfig } from 'astro/config';

export default defineConfig({
  site: 'https://tvhplayer.bernhardberger.at',
  trailingSlash: 'always',
  // privacy.astro renders ../privacy-policy.md from the repository root.
  vite: { server: { fs: { allow: ['..'] } } },
});
