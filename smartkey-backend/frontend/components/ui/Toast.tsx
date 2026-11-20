"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { useT } from "@/lib/i18n/context";

export type ToastTone = "ok" | "danger" | "info";
type ToastItem = { id: number; message: string; tone: ToastTone };
type ToastApi = { notify: (message: string, tone?: ToastTone) => void };

//an error stays until the user closes it, so it cannot vanish before it is read
const AUTO_DISMISS_MS: Record<ToastTone, number | null> = { ok: 5000, info: 5000, danger: null };
const MAX_VISIBLE = 4;

//without a provider (tests, isolated components) notifications are ignored
const ToastContext = createContext<ToastApi>({ notify: () => undefined });

export function useToast(): ToastApi {
  return useContext(ToastContext);
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([]);
  const lastId = useRef(0);
  const notify = useCallback((message: string, tone: ToastTone = "ok") => {
    if (!message) return;
    lastId.current += 1;
    const id = lastId.current;
    //the same message is shown once, several failing requests would otherwise pile up identical toasts
    setItems((current) => current.some((item) => item.message === message && item.tone === tone)
      ? current : [...current.slice(-(MAX_VISIBLE - 1)), { id, message, tone }]);
  }, []);
  const dismiss = useCallback((id: number) => setItems((current) => current.filter((item) => item.id !== id)), []);
  const api = useMemo(() => ({ notify }), [notify]);

  //the viewport is always mounted so screen readers register the live region before the first message
  return <ToastContext.Provider value={api}>
    {children}
    <div className="toast-viewport" aria-live="polite" aria-atomic="false">
      {items.map((item) => <ToastCard key={item.id} item={item} onDismiss={dismiss} />)}
    </div>
  </ToastContext.Provider>;
}

function ToastCard({ item, onDismiss }: { item: ToastItem; onDismiss: (id: number) => void }) {
  const t = useT();
  const [paused, setPaused] = useState(false);
  //the timer only runs while the pointer and the keyboard focus are away from the toast
  useEffect(() => {
    const delay = AUTO_DISMISS_MS[item.tone];
    if (paused || delay === null) return;
    const timer = window.setTimeout(() => onDismiss(item.id), delay);
    return () => window.clearTimeout(timer);
  }, [item.id, item.tone, onDismiss, paused]);
  return <div className={`toast toast-${item.tone}`} role={item.tone === "danger" ? "alert" : undefined} data-testid="toast"
    onMouseEnter={() => setPaused(true)} onMouseLeave={() => setPaused(false)}
    onFocus={() => setPaused(true)} onBlur={() => setPaused(false)}>
    <span className="toast-message">{item.message}</span>
    <button type="button" className="toast-close" aria-label={t("toast.dismiss")} onClick={() => onDismiss(item.id)}>
      <svg width="14" height="14" viewBox="0 0 14 14" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><path d="M2 2l10 10M12 2L2 12" /></svg>
    </button>
  </div>;
}
