"use client";

import { useState } from "react";
import { intlLocale } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { StatusBadge } from "../ui/StatusBadge";
import type { CleaningTask } from "./owner-shared";

export function CleaningTaskCard({ task, request, onChanged, onError }: { task: CleaningTask; request: <T,>(path: string, init?: RequestInit) => Promise<T>; onChanged: () => Promise<void>; onError: (message: string) => void }) {
  const t = useT();
  const locale = useLocale();
  const [status, setStatus] = useState(task.status);
  const [note, setNote] = useState(task.ownerNote ?? "");
  const [shareLink, setShareLink] = useState("");
  async function save() {
    try { await request(`cleaning/tasks/${task.id}`, { method: "PATCH", body: JSON.stringify({ status, ownerNote: note }) }); await onChanged(); }
    catch (error) { onError(error instanceof Error ? error.message : t("owner.cl.saveFailed")); }
  }
  async function share() {
    try {
      const result = await request<{ path: string }>(`cleaning/tasks/${task.id}/share-link`, { method: "POST" });
      setShareLink(`${window.location.origin}${result.path}`);
    } catch (error) { onError(error instanceof Error ? error.message : t("owner.cl.linkFailed")); }
  }
  return <div className="grid gap-3 rounded-xl border border-stone-200 p-4 sm:grid-cols-[1fr_1fr_auto]"><div><strong>{task.cabinName} · {task.guestName}</strong> <StatusBadge kind="cleaning" status={task.status} /><p className="text-sm text-stone-600">{new Date(task.scheduledAt).toLocaleString(intlLocale(locale))}</p></div><label className="field"><span>{t("owner.c.status")}</span><select value={status} onChange={(event) => setStatus(event.target.value)}><option value="TO_CLEAN">{t("owner.cl.toClean")}</option><option value="IN_PROGRESS">{t("owner.cl.inProgress")}</option><option value="CLEAN">{t("owner.cl.clean")}</option></select></label><div className="flex flex-wrap items-end gap-3"><button className="button button-secondary" onClick={() => void share()}>{t("owner.cl.staffLink")}</button><button className="button" onClick={() => void save()}>{t("owner.c.save")}</button></div><label className="field sm:col-span-3"><span>{t("owner.c.note")}</span><input value={note} maxLength={1000} onChange={(event) => setNote(event.target.value)} /></label>{shareLink && <label className="field sm:col-span-3"><span>{t("owner.cl.privateLink")}</span><input readOnly value={shareLink} onFocus={(event) => event.currentTarget.select()} /></label>}</div>;
}
