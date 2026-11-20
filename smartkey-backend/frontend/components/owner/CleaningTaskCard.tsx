"use client";

import { useState } from "react";
import { StatusBadge } from "../ui/StatusBadge";
import type { CleaningTask } from "./owner-shared";

export function CleaningTaskCard({ task, request, onChanged, onError }: { task: CleaningTask; request: <T,>(path: string, init?: RequestInit) => Promise<T>; onChanged: () => Promise<void>; onError: (message: string) => void }) {
  const [status, setStatus] = useState(task.status);
  const [note, setNote] = useState(task.ownerNote ?? "");
  const [shareLink, setShareLink] = useState("");
  async function save() {
    try { await request(`cleaning/tasks/${task.id}`, { method: "PATCH", body: JSON.stringify({ status, ownerNote: note }) }); await onChanged(); }
    catch (error) { onError(error instanceof Error ? error.message : "Salvarea nu a reușit."); }
  }
  async function share() {
    try {
      const result = await request<{ path: string }>(`cleaning/tasks/${task.id}/share-link`, { method: "POST" });
      setShareLink(`${window.location.origin}${result.path}`);
    } catch (error) { onError(error instanceof Error ? error.message : "Linkul nu s-a putut crea."); }
  }
  return <div className="grid gap-3 rounded-xl border border-stone-200 p-4 sm:grid-cols-[1fr_1fr_auto]"><div><strong>{task.cabinName} · {task.guestName}</strong> <StatusBadge kind="cleaning" status={task.status} /><p className="text-sm text-stone-600">{new Date(task.scheduledAt).toLocaleString("ro-RO")}</p></div><label className="field"><span>Stare</span><select value={status} onChange={(event) => setStatus(event.target.value)}><option value="TO_CLEAN">De curățat</option><option value="IN_PROGRESS">În curs</option><option value="CLEAN">Curată</option></select></label><div className="flex flex-wrap items-end gap-3"><button className="button button-secondary" onClick={() => void share()}>Link pentru personal</button><button className="button" onClick={() => void save()}>Salvează</button></div><label className="field sm:col-span-3"><span>Notă internă</span><input value={note} maxLength={1000} onChange={(event) => setNote(event.target.value)} /></label>{shareLink && <label className="field sm:col-span-3"><span>Link privat, valabil 30 de zile</span><input readOnly value={shareLink} onFocus={(event) => event.currentTarget.select()} /></label>}</div>;
}
