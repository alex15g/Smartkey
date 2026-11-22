"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState, useSyncExternalStore } from "react";
import { usePathname } from "next/navigation";
import { getAccessToken, refreshAccessToken, setAccessToken, subscribeToSession } from "./session";

const SESSION_ROUTES = /^\/(owner|staff)(\/|$)/;

//only the signed in areas restore the session, a visitor of the public pages never calls the refresh endpoint
//an unknown path keeps the old behaviour and restores it
export function needsSessionRestore(pathname: string | null) {
  return pathname === null || SESSION_ROUTES.test(pathname);
}

type AuthState = {
  accessToken: string | null;
  role: string | null;
  ready: boolean;
  signIn: (email: string, password: string) => Promise<string | null>;
  signOut: () => Promise<void>;
  refresh: () => Promise<string | null>;
};

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const accessToken = useSyncExternalStore(subscribeToSession, getAccessToken, () => null);
  const pathname = usePathname();
  const [ready, setReady] = useState(false);
  const role = useMemo(() => accessToken ? tokenRole(accessToken) : null, [accessToken]);

  const refresh = useCallback(() => refreshAccessToken(), []);

  //the session is restored once, when the first signed in page opens
  useEffect(() => {
    if (ready || !needsSessionRestore(pathname)) return;
    const timer = window.setTimeout(() => {
      //a fresh sign-in already holds a token, there is nothing to restore
      if (getAccessToken()) {
        setReady(true);
        return;
      }
      void refresh().finally(() => setReady(true));
    }, 0);
    return () => window.clearTimeout(timer);
  }, [pathname, ready, refresh]);

  const signIn = useCallback(async (email: string, password: string) => {
    const response = await fetch("/api/auth/login", {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password }),
    });
    //the status lets the sign-in page answer in the chosen language
    if (!response.ok) throw Object.assign(new Error(await message(response)), { status: response.status });
    const session = await response.json() as { accessToken: string };
    setAccessToken(session.accessToken);
    const userRole = tokenRole(session.accessToken);
    return userRole;
  }, []);

  const signOut = useCallback(async () => {
    try {
      await fetch("/api/auth/logout", { method: "POST" });
    } finally {
      setAccessToken(null);
    }
  }, []);

  const value = useMemo(() => ({ accessToken, role, ready, signIn, signOut, refresh }), [accessToken, role, ready, signIn, signOut, refresh]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

function tokenRole(token: string) {
  try {
    const payload = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    return (JSON.parse(atob(payload)) as { role?: string }).role ?? null;
  } catch {
    return null;
  }
}

export function useAuth() {
  const value = useContext(AuthContext);
  if (!value) throw new Error("AuthProvider is missing");
  return value;
}

export async function message(response: Response) {
  const body = await response.json().catch(() => ({})) as { message?: string; detail?: string };
  return body.message ?? body.detail ?? `Request failed (${response.status})`;
}
