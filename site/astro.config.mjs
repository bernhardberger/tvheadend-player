import { satteri } from '@astrojs/markdown-satteri';
import { defineConfig } from 'astro/config';
import { defineHastPlugin } from 'satteri';

const site = 'https://tvhplayer.bernhardberger.at';

// Links to other sites in the Markdown pages open in a new tab, as in the templates.
const externalLinks = defineHastPlugin({
  name: 'external-links',
  element: {
    filter: ['a'],
    visit(node, context) {
      const href = String(node.properties.href ?? '');
      if (/^https?:\/\//.test(href) && !href.startsWith(site)) {
        context.setProperty(node, 'target', '_blank');
        context.setProperty(node, 'rel', 'noopener');
      }
    },
  },
});

export default defineConfig({
  site,
  markdown: { processor: satteri({ hastPlugins: [externalLinks] }) },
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
