"use client";

import { ChangeEvent, useCallback, useEffect, useState } from "react";
import { useT } from "../../lib/i18n/context";
import { OwnerPhoto } from "./OwnerPhoto";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
export type ChecklistItem = { id: string; position: number; label: string; done: boolean; doneAt: string | null };
export type TaskPhoto = { id: string; url: string; contentType: string; size: number };

//base is cleaning/tasks for the owner and staff/cleaning/tasks for staff accounts
export function TaskChecklistPanel({ taskId, base, request, canDeletePhotos = false, onError }: {
  taskId: string; base: "cleaning/tasks" | "staff/cleaning/tasks"; request: Request; canDeletePhotos?: boolean; onError?: (message: string) => void;
}) {
  const t = useT();
  const [items, setItems] = useState<ChecklistItem[]>([]);
  const [photos, setPhotos] = useState<TaskPhoto[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const fail = useCallback((reason: unknown, fallback: string) => {
    const message = reason instanceof Error ? reason.message : fallback;
    setError(message); onError?.(message);
  }, [onError]);

  const load = useCallback(async () => {
    try {
      const [list, files] = await Promise.all([
        request<ChecklistItem[]>(`${base}/${taskId}/checklist`), request<TaskPhoto[]>(`${base}/${taskId}/photos`),
      ]);
      setItems(list); setPhotos(files); setError("");
    } catch (reason) { fail(reason, t("owner.ck.loadFailed")); }
  }, [base, fail, request, t, taskId]);

  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function toggle(item: ChecklistItem) {
    try {
      setItems(await request<ChecklistItem[]>(`${base}/${taskId}/checklist/${item.id}`, {
        method: "PATCH", body: JSON.stringify({ done: !item.done }),
      }));
      setError("");
    } catch (reason) { fail(reason, t("owner.ck.itemFailed")); }
  }

  async function upload(event: ChangeEvent<HTMLInputElement>) {
    const input = event.currentTarget;
    const file = input.files?.[0];
    if (!file) return;
    setBusy(true);
    try {
      const body = new FormData(); body.set("file", file);
      await request(`${base}/${taskId}/photos`, { method: "POST", body });
      await load();
    } catch (reason) { fail(reason, t("owner.ck.photoUploadFailed")); }
    finally { setBusy(false); input.value = ""; }
  }

  async function remove(photo: TaskPhoto) {
    try { await request(`${base}/${taskId}/photos/${photo.id}`, { method: "DELETE" }); await load(); }
    catch (reason) { fail(reason, t("owner.ck.photoDeleteFailed")); }
  }

  return <div className="grid gap-4 text-sm">
    {error && <p role="alert" className="error">{error}</p>}
    <div>
      <h3 className="font-bold">{t("owner.ck.title")}</h3>
      {items.length === 0 && <p className="notice mt-2">{t("owner.ck.none")}</p>}
      <ul className="mt-2 grid gap-1">
        {items.map((item) => <li key={item.id}>
          <label className="flex items-center gap-2">
            <input type="checkbox" checked={item.done} onChange={() => void toggle(item)} />
            <span>{item.label}</span>
          </label>
        </li>)}
      </ul>
    </div>
    <div>
      <h3 className="font-bold">{t("owner.ck.photos")}</h3>
      {photos.length === 0 && <p className="notice mt-2">{t("owner.ck.noPhotos")}</p>}
      <div className="mt-2 grid gap-3 sm:grid-cols-3">
        {photos.map((photo) => <figure key={photo.id}>
          <OwnerPhoto src={photo.url} alt={t("owner.ck.photoAlt")} />
          {canDeletePhotos && <button type="button" className="mt-1 text-sm text-red-700 underline" onClick={() => void remove(photo)}>{t("owner.ck.deletePhoto")}</button>}
        </figure>)}
      </div>
      <label className="field mt-3"><span>{t("owner.ck.addPhoto")}</span>
        <input type="file" accept="image/jpeg,image/png" disabled={busy || photos.length >= 10} onChange={(event) => void upload(event)} />
      </label>
    </div>
  </div>;
}
