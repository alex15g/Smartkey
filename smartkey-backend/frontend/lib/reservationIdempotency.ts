type StoredRequest = {
  key: string;
  fingerprint: string;
};

function storageKey(cabinId: string) {
  return `smartkey:reservation:${cabinId}`;
}

async function fingerprint(payload: Record<string, unknown>) {
  const canonical = JSON.stringify(Object.entries(payload).sort(([left], [right]) => left.localeCompare(right)));
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(canonical));
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

export async function getReservationIdempotencyKey(cabinId: string, payload: Record<string, unknown>) {
  const requestFingerprint = await fingerprint(payload);
  const keyName = storageKey(cabinId);
  const saved = sessionStorage.getItem(keyName);

  if (saved) {
    try {
      const previous = JSON.parse(saved) as StoredRequest;
      if (previous.fingerprint === requestFingerprint && previous.key) return previous.key;
    } catch {
      sessionStorage.removeItem(keyName);
    }
  }

  const key = crypto.randomUUID();
  sessionStorage.setItem(keyName, JSON.stringify({ key, fingerprint: requestFingerprint }));
  return key;
}

export function clearReservationIdempotencyKey(cabinId: string, key: string) {
  const keyName = storageKey(cabinId);
  try {
    const saved = sessionStorage.getItem(keyName);
    if (saved && (JSON.parse(saved) as StoredRequest).key === key) {
      sessionStorage.removeItem(keyName);
    }
  } catch {
    sessionStorage.removeItem(keyName);
  }
}
