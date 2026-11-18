const listeners = new Set<() => void>();
let accessToken: string | null = null;
let refreshRequest: Promise<string | null> | null = null;

export function getAccessToken() {
  return accessToken;
}

export function subscribeToSession(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function setAccessToken(token: string | null) {
  accessToken = token;
  listeners.forEach((listener) => listener());
}

export function refreshAccessToken() {
  if (refreshRequest) return refreshRequest;

  refreshRequest = fetch("/api/auth/refresh", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: "{}",
  }).then(async (response) => {
    if (!response.ok) {
      setAccessToken(null);
      return null;
    }
    const session = await response.json() as { accessToken?: string };
    if (typeof session.accessToken !== "string") {
      setAccessToken(null);
      return null;
    }
    setAccessToken(session.accessToken);
    return session.accessToken;
  }).catch(() => {
    setAccessToken(null);
    return null;
  }).finally(() => {
    refreshRequest = null;
  });

  return refreshRequest;
}
