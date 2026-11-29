import policy from '../consent/notice-2026-11-29.1.json' with { type: 'json' };

export { policy };
export const STORAGE_KEY = 'tvhplayer-analytics-consent-v1';
export const RETENTION_DAYS = 30;
export const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

// Six calendar months, clamped to the last day of the destination month.
export function sixMonthsFrom(time: number): number {
  const date = new Date(time);
  const day = date.getUTCDate();
  date.setUTCDate(1);
  date.setUTCMonth(date.getUTCMonth() + 6);
  const last = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + 1, 0)).getUTCDate();
  date.setUTCDate(Math.min(day, last));
  return date.getTime();
}

export interface Receipt {
  id: string;
  noticeVersion: string;
  purpose: string;
  acceptedAt: number;
  expiresAt: number;
  withdrawnAt: number | null;
}

export type ConsentRequest =
  | { action: 'accept'; noticeVersion: string; requestId: string }
  | { action: 'status' | 'withdraw'; receiptId: string };

export interface SavedChoice {
  version: string;
  choice: 'accepted' | 'declined';
  expiresAt: number;
  receiptId?: string;
  pendingWithdrawal?: string;
}
