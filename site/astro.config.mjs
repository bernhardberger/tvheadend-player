import { defineConfig } from 'astro/config';

export default defineConfig({
  site: 'https://tvhplayer.bernhardberger.at',
  trailingSlash: 'always',
  // privacy.astro renders ../privacy-policy.md from the repository root.
  vite: {
    server: {
      fs: { allow: ['..'] },
      // Local Pages emulator (npm run dev:cloudflare). Preserve Host so the API can check Origin.
      proxy: { '^/api/consent$': { target: 'http://localhost:4340', changeOrigin: false } },
    },
  },
});
