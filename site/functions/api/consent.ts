import type { D1Database, PagesFunction } from '@cloudflare/workers-types';
import { policy, RETENTION_DAYS, sixMonthsFrom, UUID } from '../../src/lib/consent';
import type { Receipt } from '../../src/lib/consent';

interface Env { CONSENT_DB: D1Database }
interface Row {
  id: string; request_id: string; notice_version: string; purpose: string;
  accepted_at: number; expires_at: number; withdrawn_at: number | null; delete_after: number;
}

function reply(body: unknown, status = 200): Response {
  return Response.json(body, { status, headers: {
    'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff',
    'Referrer-Policy': 'no-referrer',
  } });
}
function error(code: string, status: number): Response { return reply({ error: { code } }, status); }
function receipt(row: Row): Receipt {
  return { id: row.id, noticeVersion: row.notice_version, purpose: row.purpose,
    acceptedAt: row.accepted_at, expiresAt: row.expires_at, withdrawnAt: row.withdrawn_at };
}

// Stream cap also covers requests without Content-Length.
async function readBody(request: Request): Promise<unknown> {
  const reader = request.body?.getReader();
  if (!reader) throw new Error('empty');
  let text = ''; let size = 0;
  const decoder = new TextDecoder();
  while (true) {
    const { value, done } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > 1024) { await reader.cancel(); throw new Error('large'); }
    text += decoder.decode(value, { stream: true });
  }
  return JSON.parse(text + decoder.decode());
}

export async function handleConsent(request: Request, env: Env): Promise<Response> {
  if (request.method !== 'POST') return error('METHOD_NOT_ALLOWED', 405);
  if (request.headers.get('Origin') !== new URL(request.url).origin ||
      (request.headers.has('Sec-Fetch-Site') && request.headers.get('Sec-Fetch-Site') !== 'same-origin')) {
    return error('ORIGIN_NOT_ALLOWED', 403);
  }
  if (request.headers.get('Content-Type')?.split(';')[0].trim() !== 'application/json') {
    return error('JSON_REQUIRED', 415);
  }
  let body;
  try { body = await readBody(request); } catch { return error('INVALID_BODY', 400); }
  if (!body || typeof body !== 'object' || Array.isArray(body)) return error('INVALID_BODY', 400);
  const input = body as Record<string, unknown>;
  const action = input.action;
  const allowed = action === 'accept' ? ['action', 'noticeVersion', 'requestId'] : ['action', 'receiptId'];
  if (Object.keys(input).some(key => !allowed.includes(key))) return error('INVALID_BODY', 400);
  if (action === 'accept') {
    if (input.noticeVersion !== policy.version) return error('NOTICE_CHANGED', 409);
    if (typeof input.requestId !== 'string' || !UUID.test(input.requestId)) return error('INVALID_BODY', 400);
  } else if ((action !== 'status' && action !== 'withdraw') ||
      typeof input.receiptId !== 'string' || !UUID.test(input.receiptId)) {
    return error('INVALID_BODY', 400);
  }
  const now = Date.now();
  try {
    if (action === 'accept') {
      const expiresAt = sixMonthsFrom(now);
      // UNIQUE request_id makes network retries return the original receipt.
      await env.CONSENT_DB.prepare(`INSERT INTO consent_receipts
        (id, request_id, notice_version, purpose, accepted_at, expires_at, delete_after)
        VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT(request_id) DO NOTHING`)
        .bind(crypto.randomUUID(), input.requestId, policy.version, policy.purpose, now, expiresAt,
          expiresAt + RETENTION_DAYS * 86400000).run();
      const row = await env.CONSENT_DB.prepare('SELECT * FROM consent_receipts WHERE request_id = ?')
        .bind(input.requestId).first<Row>();
      if (!row || row.withdrawn_at !== null || row.expires_at <= now || row.notice_version !== policy.version) {
        return error('CONSENT_EXPIRED', 409);
      }
      return reply({ receipt: receipt(row) });
    }
    if (action === 'withdraw') {
      // Idempotent, never renews retention on retry. Receipt ID is an unguessable capability.
      await env.CONSENT_DB.prepare(`UPDATE consent_receipts SET
        withdrawn_at = COALESCE(withdrawn_at, ?), delete_after = MIN(delete_after, ?)
        WHERE id = ?`).bind(now, now + RETENTION_DAYS * 86400000, input.receiptId).run();
      return reply({ withdrawn: true }); // Missing/deleted receipts need no further processing.
    }
    const row = await env.CONSENT_DB.prepare('SELECT * FROM consent_receipts WHERE id = ? AND delete_after > ?')
      .bind(input.receiptId, now).first<Row>();
    if (!row) return error('NOT_FOUND', 404);
    return reply({ receipt: receipt(row) });
  } catch {
    // Never log request bodies, receipt IDs, IPs or database errors.
    return error('UNAVAILABLE', 503);
  }
}

export const onRequest: PagesFunction<Env> = ({ request, env }) =>
  handleConsent(request as unknown as Request, env) as unknown as ReturnType<PagesFunction<Env>>;
