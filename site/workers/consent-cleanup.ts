import type { D1Database, ExportedHandler } from '@cloudflare/workers-types';

export default {
  async scheduled(_event, env) {
    await env.CONSENT_DB.prepare('DELETE FROM consent_receipts WHERE delete_after <= ?')
      .bind(Date.now()).run();
  },
} satisfies ExportedHandler<{ CONSENT_DB: D1Database }>;
