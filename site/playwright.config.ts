import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './tests',
  fullyParallel: false,
  workers: 1,
  use: { baseURL: 'http://localhost:4341', browserName: 'chromium' },
  webServer: [{
    command: 'npm run db:migrate:local && npm run build:cloudflare && npx wrangler pages dev dist --port 4341',
    url: 'http://localhost:4341',
    env: { PUBLIC_ANALYTICS_TOKEN: '00000000000000000000000000000000' },
    reuseExistingServer: false,
    timeout: 120000,
  }, {
    command: 'npx wrangler dev --config wrangler.cleanup.jsonc --test-scheduled --port 4342',
    url: 'http://localhost:4342/cdn-cgi/local/scheduled',
    reuseExistingServer: false,
    timeout: 120000,
  }],
});
