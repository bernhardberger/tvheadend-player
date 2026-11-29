CREATE TABLE consent_receipts (
  id TEXT PRIMARY KEY,
  request_id TEXT NOT NULL UNIQUE,
  notice_version TEXT NOT NULL,
  purpose TEXT NOT NULL CHECK (purpose = 'usage-analytics'),
  accepted_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  withdrawn_at INTEGER,
  delete_after INTEGER NOT NULL
);
CREATE INDEX consent_delete_after ON consent_receipts(delete_after);
