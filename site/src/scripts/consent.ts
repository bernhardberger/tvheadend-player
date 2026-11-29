import { policy, sixMonthsFrom, STORAGE_KEY, UUID } from '../lib/consent';
import type { ConsentRequest, Receipt, SavedChoice } from '../lib/consent';

const RETURN_FOCUS = 'tvhplayer-consent-return-focus';
const REQUEST_KEY = 'tvhplayer-consent-request';

function newRequestId(): string {
  // getRandomValues also supports the operator's HTTP LAN preview. Production
  // still requires HTTPS; neither path uses a predictable retry identifier.
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function readChoice(): SavedChoice | null {
  try {
    const item = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null');
    if (!item || !['accepted', 'declined'].includes(item.choice) || typeof item.version !== 'string' ||
      !Number.isFinite(item.expiresAt) || item.expiresAt > sixMonthsFrom(Date.now()) + 60000 ||
      (item.receiptId !== undefined && !UUID.test(item.receiptId)) ||
      (item.pendingWithdrawal !== undefined && !UUID.test(item.pendingWithdrawal)) ||
      (item.choice === 'accepted' && !item.receiptId)) return null;
    return item;
  } catch { return null; }
}

function saveChoice(value: SavedChoice): boolean {
  try { localStorage.setItem(STORAGE_KEY, JSON.stringify(value)); return true; } catch { return false; }
}

async function api(body: ConsentRequest): Promise<{ receipt?: Receipt; withdrawn?: boolean }> {
  const response = await fetch('/api/consent', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body), credentials: 'omit', cache: 'no-store', referrerPolicy: 'no-referrer',
    signal: AbortSignal.timeout(8000),
  });
  if (!response.ok) {
    // A stale/withdrawn retry ID must not trap future fresh acceptance attempts.
    if (response.status === 409) {
      try { sessionStorage.removeItem(REQUEST_KEY); } catch { /* Optional retry bookkeeping. */ }
    }
    throw new Error(response.status === 409 ? 'Retry with new request' : 'Receipt unavailable');
  }
  return response.json();
}

function validReceipt(receipt: Receipt | undefined): receipt is Receipt {
  return !!receipt && typeof receipt.id === 'string' && UUID.test(receipt.id) &&
    receipt.noticeVersion === policy.version && receipt.purpose === policy.purpose &&
    Number.isFinite(receipt.acceptedAt) && receipt.acceptedAt <= Date.now() + 60000 &&
    Number.isFinite(receipt.expiresAt) && receipt.expiresAt > Date.now() &&
    receipt.expiresAt <= sixMonthsFrom(receipt.acceptedAt) && receipt.withdrawnAt === null;
}

export function initConsent(): void {
  const note = document.querySelector<HTMLElement>('.analytics-note');
  const opener = document.querySelector<HTMLButtonElement>('[data-analytics-settings]');
  if (!note || !opener) return;
  const status = note.querySelector<HTMLElement>('.note-status')!;
  const message = note.querySelector<HTMLElement>('.note-error')!;
  const receiptLabel = note.querySelector<HTMLElement>('.note-receipt')!;
  const [primary, secondary] = note.querySelectorAll<HTMLButtonElement>('[data-choice]');
  let saved = readChoice();
  let managing = false;
  let active = false;
  let generation = 0;
  let expiryTimer: ReturnType<typeof setTimeout>;
  let requestId: string | undefined;
  let memoryOnly = false;
  const current = () => saved && saved.version === policy.version && saved.expiresAt > Date.now();
  const accepted = () => current() && saved?.choice === 'accepted';

  const sync = () => {
    opener.hidden = false;
    opener.setAttribute('aria-expanded', String(!note.hidden));
    status.hidden = !managing;
    status.textContent = accepted() ? 'Usage statistics: allowed' : 'Usage statistics: off';
    if (saved?.pendingWithdrawal) status.textContent += ' · receipt update pending';
    primary.textContent = managing ? (accepted() ? 'Turn off statistics' : 'Allow statistics') : policy.accept;
    secondary.textContent = managing ? 'Keep current choice' : policy.decline;
    receiptLabel.hidden = !managing || !saved?.receiptId;
    receiptLabel.textContent = saved?.receiptId ? `Consent receipt: ${saved.receiptId}` : '';
  };
  const close = () => { note.hidden = true; sync(); opener.focus({ preventScroll: true }); };

  const stopAndReload = () => {
    // Cloudflare has no documented teardown API. An additive CSP blocks even
    // visibilitychange/pagehide beacons before the old document is discarded.
    const csp = document.createElement('meta');
    csp.httpEquiv = 'Content-Security-Policy';
    csp.content = "connect-src 'none'; script-src 'self'; img-src 'self' data:; frame-src 'none'";
    document.head.append(csp);
    document.querySelector('[data-consent-beacon]')?.remove();
    try { sessionStorage.setItem(RETURN_FOCUS, '1'); } catch { /* Optional focus restoration. */ }
    location.reload();
  };

  const loadAnalytics = () => {
    if (active || !accepted() || !note.dataset.token) return;
    active = true;
    const script = document.createElement('script');
    script.src = 'https://static.cloudflareinsights.com/beacon.min.js';
    script.async = true;
    script.dataset.consentBeacon = '';
    // Explicit endpoint; no same-origin /cdn-cgi/rum fallback, no SPA router.
    script.setAttribute('data-cf-beacon', JSON.stringify({ token: note.dataset.token, spa: false,
      send: { to: 'https://cloudflareinsights.com/cdn-cgi/rum' } }));
    document.head.append(script);
  };

  const retryWithdrawal = async () => {
    const id = saved?.pendingWithdrawal;
    if (!id) return true;
    try {
      const result = await api({ action: 'withdraw', receiptId: id });
      if (result.withdrawn !== true) return false;
      if (saved?.pendingWithdrawal === id) {
        delete saved.pendingWithdrawal;
        saveChoice(saved);
        sync();
      }
      return true;
    } catch { return false; }
  };

  const armExpiry = () => {
    clearTimeout(expiryTimer);
    if (current()) expiryTimer = setTimeout(() => void reconcile(),
      Math.min(saved!.expiresAt - Date.now() + 20, 2147483647));
  };

  const reconcile = async () => {
    const turn = ++generation;
    primary.disabled = false;
    message.textContent = '';
    if (!memoryOnly) saved = readChoice();
    if (saved && saved.expiresAt <= Date.now() && !saved.pendingWithdrawal) {
      try { localStorage.removeItem(STORAGE_KEY); } catch { /* Already ignored in memory. */ }
      saved = null;
    }
    if (active && !accepted()) { stopAndReload(); return; }
    note.hidden = !!current();
    sync(); armExpiry();
    if (saved?.pendingWithdrawal) await retryWithdrawal();
    if (turn !== generation || !accepted() || active) return;
    try {
      const { receipt } = await api({ action: 'status', receiptId: saved!.receiptId! });
      if (turn !== generation) return;
      if (!validReceipt(receipt) || receipt.id !== saved!.receiptId) throw new Error('Inactive receipt');
      loadAnalytics();
    } catch {
      if (turn !== generation) return;
      // An unverified acceptance is no longer a usable choice. Ask again rather
      // than showing settings that misleadingly say statistics are allowed.
      saved = null;
      memoryOnly = true;
      try { localStorage.removeItem(STORAGE_KEY); } catch { /* Ignore it in memory too. */ }
      requestId = undefined;
      try { sessionStorage.removeItem(REQUEST_KEY); } catch { /* Optional retry bookkeeping. */ }
      clearTimeout(expiryTimer);
      managing = false; note.hidden = false; sync();
    }
  };

  const decline = () => {
    ++generation;
    requestId = undefined;
    try { sessionStorage.removeItem(REQUEST_KEY); } catch { /* Optional retry bookkeeping. */ }
    const previous = saved;
    saved = { version: policy.version, choice: 'declined', expiresAt: sixMonthsFrom(Date.now()),
      ...(previous?.receiptId ? { receiptId: previous.receiptId } : {}),
      ...(previous?.pendingWithdrawal || previous?.choice === 'accepted'
        ? { pendingWithdrawal: previous.pendingWithdrawal ?? previous.receiptId } : {}),
    };
    memoryOnly = !saveChoice(saved);
    primary.disabled = false;
    message.textContent = '';
    if (active) {
      // If persistent storage is now blocked, remove the previous acceptance
      // before reloading. A URL latch makes this reload fail closed as well.
      if (memoryOnly) {
        try { localStorage.removeItem(STORAGE_KEY); } catch { /* Browser storage unavailable. */ }
        location.hash = 'analytics-off';
      }
      stopAndReload(); return;
    }
    armExpiry(); close();
    void retryWithdrawal();
  };

  const accept = async () => {
    const turn = ++generation;
    primary.disabled = true;
    message.textContent = 'Saving your choice…';
    try {
      // Do not load analytics if this browser cannot reliably remember withdrawal.
      localStorage.setItem('tvhplayer-consent-storage-check', '1');
      localStorage.removeItem('tvhplayer-consent-storage-check');
      if (!await retryWithdrawal()) throw new Error('Pending withdrawal');
      if (turn !== generation) return;
      try { requestId ??= sessionStorage.getItem(REQUEST_KEY) ?? undefined; } catch { /* In-memory retry. */ }
      if (!requestId || !UUID.test(requestId)) requestId = newRequestId();
      try { sessionStorage.setItem(REQUEST_KEY, requestId); } catch { /* In-memory retry. */ }
      const { receipt } = await api({ action: 'accept', noticeVersion: policy.version, requestId });
      if (!validReceipt(receipt)) throw new Error('Invalid receipt');
      if (turn !== generation) {
        // A decline/storage change while the acceptance was in flight wins.
        await api({ action: 'withdraw', receiptId: receipt.id });
        return;
      }
      const choice: SavedChoice = { version: policy.version, choice: 'accepted',
        receiptId: receipt.id, expiresAt: receipt.expiresAt };
      if (!saveChoice(choice)) {
        await api({ action: 'withdraw', receiptId: receipt.id });
        throw new Error('Storage unavailable');
      }
      saved = choice; memoryOnly = false; requestId = undefined;
      try { sessionStorage.removeItem(REQUEST_KEY); } catch { /* Optional retry bookkeeping. */ }
      message.textContent = ''; armExpiry(); close(); loadAnalytics();
    } catch (error) {
      if (error instanceof Error && error.message === 'Retry with new request') requestId = undefined;
      if (turn === generation) message.textContent = 'I could not save your choice. Analytics stays off. You can try again later.';
    } finally {
      if (turn === generation) primary.disabled = false;
    }
  };

  opener.addEventListener('click', () => {
    managing = true; note.hidden = false; sync(); primary.focus();
  });
  primary.addEventListener('click', () => { if (managing && accepted()) decline(); else void accept(); });
  secondary.addEventListener('click', () => { if (managing) close(); else decline(); });
  note.addEventListener('keydown', event => { if (event.key === 'Escape') close(); });
  window.addEventListener('storage', event => {
    if (event.key === STORAGE_KEY || event.key === null) { memoryOnly = false; void reconcile(); }
  });
  window.addEventListener('pageshow', event => { if (event.persisted) void reconcile(); });
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && !primary.disabled) void reconcile();
  });
  window.addEventListener('online', () => void retryWithdrawal());
  if (location.hash === '#analytics-off') {
    // Emergency withdrawal latch when storage becomes unavailable mid-session.
    decline();
    history.replaceState(null, '', location.pathname + location.search);
  }
  void reconcile();
  try {
    if (sessionStorage.getItem(RETURN_FOCUS)) {
      sessionStorage.removeItem(RETURN_FOCUS); opener.focus({ preventScroll: true });
    }
  } catch { /* Optional focus restoration. */ }
}
