"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { intlLocale, type Locale, type MessageKey, type Translate } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { OwnerField } from "./OwnerField";

export type BackupCodeStatus = "ACTIVE" | "USED" | "REVOKED" | "EXPIRED";
export type BackupCode = {
  id: string; slotNumber: number; kind: string; label: string | null; status: BackupCodeStatus;
  needsReview: boolean; synced: boolean; validFrom: string; validUntil: string; usedAt: string | null; createdAt: string;
};
type PanelBox = { id: string; online: boolean; slots: { slotNumber: number; cabinId?: string | null }[] };
type Cabin = { id: string; name: string };
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
//the only place where a plain pin exists, it is never stored outside this component state
type IssuedPin = { slot: number; pin: string; validUntil: string };

const statusTone: Record<BackupCodeStatus, string> = { ACTIVE: "ok", USED: "warn", REVOKED: "neutral", EXPIRED: "neutral" };

function formatDate(value: string, locale: Locale) {
  return new Date(value).toLocaleString(intlLocale(locale));
}

//the backend answers in english, so the message is chosen from the http status
function statusOf(error: unknown) {
  return (error as { status?: number } | null)?.status;
}

function createError(error: unknown, t: Translate) {
  const status = statusOf(error);
  if (status === 409) return t("owner.bc.createE409");
  if (status === 404) return t("owner.bc.createE404");
  if (status === 400) return t("owner.bc.createE400");
  return t("owner.bc.createFailed");
}

function syncError(error: unknown, t: Translate) {
  const status = statusOf(error);
  if (status === 409) return t("owner.bc.syncE409");
  if (status === 429) return t("owner.bc.syncE429");
  return t("owner.bc.syncFailed");
}

export function BackupCodesPanel({ box, cabins, request }: { box: PanelBox; cabins: Cabin[]; request: Request }) {
  const t = useT();
  const locale = useLocale();
  const path = `key-boxes/${box.id}/backup-codes`;
  const [codes, setCodes] = useState<BackupCode[] | null>(null);
  const [issued, setIssued] = useState<IssuedPin | null>(null);
  const [slot, setSlot] = useState(String(box.slots[0]?.slotNumber ?? ""));
  const [label, setLabel] = useState("");
  const [validDays, setValidDays] = useState("");
  const [confirmId, setConfirmId] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const reload = useCallback(async () => setCodes(await request<BackupCode[]>(path)), [request, path]);
  const hasSlots = box.slots.length > 0;
  useEffect(() => {
    //a box without slots has nothing to protect, so nothing is loaded
    if (!hasSlots) return;
    let active = true;
    request<BackupCode[]>(path).then((list) => { if (active) setCodes(list); })
      .catch(() => { if (active) setError(t("owner.bc.loadFailed")); });
    return () => { active = false; };
  }, [request, path, t, hasSlots]);

  if (!hasSlots) return null;
  const pending = (codes ?? []).filter((code) => code.status === "ACTIVE" && !code.synced).length;

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true); setError(""); setNotice(""); setCopied(false);
    const body: { label?: string; validDays?: number } = {};
    if (label.trim()) body.label = label.trim();
    if (validDays.trim()) body.validDays = Number(validDays);
    try {
      const created = await request<{ slotNumber: number; code: string; validUntil: string }>(
        `key-boxes/${box.id}/slots/${slot}/backup-codes`, { method: "POST", body: JSON.stringify(body) });
      setIssued({ slot: created.slotNumber, pin: created.code, validUntil: created.validUntil });
      setLabel(""); setValidDays("");
      //refresh only this list, the one-time pin stays in the component state
      await reload();
    } catch (e) { setError(createError(e, t)); }
    finally { setBusy(false); }
  }

  async function revoke(id: string) {
    setBusy(true); setError(""); setNotice(""); setConfirmId(null);
    try {
      await request<void>(`${path}/${id}`, { method: "DELETE" });
      await reload();
    } catch (e) { setError(statusOf(e) === 409 ? t("owner.bc.revokeE409") : t("owner.bc.revokeFailed")); }
    finally { setBusy(false); }
  }

  async function review(id: string) {
    setBusy(true); setError(""); setNotice("");
    try {
      await request<void>(`${path}/${id}/review`, { method: "POST" });
      await reload();
    } catch (e) { setError(statusOf(e) === 409 ? t("owner.bc.reviewE409") : t("owner.bc.reviewFailed")); }
    finally { setBusy(false); }
  }

  async function syncNow() {
    setBusy(true); setError(""); setNotice("");
    try {
      await request(`key-boxes/${box.id}/sync-codes`, { method: "POST" });
      setNotice(t("owner.bc.syncQueued"));
    } catch (e) { setError(syncError(e, t)); }
    finally { setBusy(false); }
  }

  async function copyPin() {
    if (!issued) return;
    try {
      await navigator.clipboard.writeText(issued.pin);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch { setError(t("owner.bc.copyFailed")); }
  }

  return <div className="mt-3 rounded-lg border border-stone-200 p-3 text-sm" aria-label={t("owner.bc.title")}>
    <h3 className="font-bold">{t("owner.bc.title")}</h3>
    <p className="mt-1 text-stone-500">{t("owner.bc.hint")}</p>
    <div className="mt-2 flex flex-wrap items-center gap-3">
      <p data-testid="backup-sync-state">{pending === 0 ? t("owner.bc.allSynced") : t("owner.bc.pendingSync", { count: pending })}</p>
      <button className="button button-secondary" disabled={busy || !box.online} title={box.online ? undefined : t("owner.bc.syncOffline")}
        onClick={() => void syncNow()}>{t("owner.bc.sync")}</button>
    </div>
    {notice && <p className="mt-2 text-emerald-800" role="status">{notice}</p>}
    {error && <p className="mt-2 text-red-700" role="alert">{error}</p>}

    <form className="mt-3 grid gap-3 rounded-lg bg-stone-50 p-3 sm:grid-cols-2" onSubmit={create} aria-label={t("owner.bc.formAria")}>
      <div className="field">
        <label htmlFor={`backup-slot-${box.id}`}>{t("owner.bc.slot")}</label>
        <select id={`backup-slot-${box.id}`} value={slot} onChange={(e) => setSlot(e.target.value)}>
          {box.slots.map((item) => {
            const cabin = cabins.find((c) => c.id === item.cabinId)?.name;
            return <option key={item.slotNumber} value={item.slotNumber}>
              {cabin ? t("owner.bc.slotOptionCabin", { slot: item.slotNumber, cabin }) : t("owner.bc.slotOption", { slot: item.slotNumber })}</option>;
          })}
        </select>
      </div>
      <OwnerField name={`backup-label-${box.id}`} label={t("owner.bc.label")} maxLength={60} value={label} onChange={(e) => setLabel(e.target.value)} />
      <OwnerField name={`backup-days-${box.id}`} label={t("owner.bc.validDays")} type="number" min={1} max={365} hint={t("owner.bc.validDaysHint")}
        value={validDays} onChange={(e) => setValidDays(e.target.value)} />
      <button className="button sm:col-span-2" disabled={busy || !slot}>{t("owner.bc.create")}</button>
    </form>

    {issued && <div className="mt-3 rounded-lg bg-emerald-50 p-3" role="status">
      <p className="font-bold">{t("owner.bc.once")}</p>
      <p>{t("owner.bc.pinLine", { slot: issued.slot, until: formatDate(issued.validUntil, locale) })}</p>
      <p>{t("owner.bc.pin")} <code className="font-mono text-base font-bold" data-testid="backup-pin">{issued.pin}</code></p>
      <div className="mt-2 flex items-center gap-3">
        <button className="button button-secondary" onClick={() => void copyPin()}>{t("owner.bc.copy")}</button>
        {copied && <span aria-live="polite">{t("owner.bc.copied")}</span>}
        <button className="text-emerald-800 underline" onClick={() => { setIssued(null); setCopied(false); }}>{t("owner.bc.hide")}</button>
      </div>
    </div>}

    {codes !== null && codes.length === 0 && <p className="notice mt-3">{t("owner.bc.none")}</p>}
    {codes !== null && codes.length > 0 && <ul className="mt-3 grid gap-2" aria-label={t("owner.bc.listAria")}>
      {codes.map((code) => <li key={code.id} className="rounded-lg border border-stone-200 p-3" data-testid={`backup-code-${code.id}`}>
        <div className="flex flex-wrap items-center gap-2">
          <strong>{t("owner.bc.codeLine", { slot: code.slotNumber, label: code.label ?? t("owner.bc.noLabel") })}</strong>
          <span className={`badge badge-${statusTone[code.status] ?? "neutral"}`} data-status={code.status}>{t(`owner.bc.st.${code.status}` as MessageKey)}</span>
          {code.status === "ACTIVE" && <span className={`badge badge-${code.synced ? "ok" : "warn"}`}>{code.synced ? t("owner.bc.synced") : t("owner.bc.notSynced")}</span>}
          {code.needsReview && <span className="badge badge-danger">{t("owner.bc.needsReview")}</span>}
        </div>
        <p className="mt-1 text-stone-500">
          {code.usedAt ? t("owner.bc.usedAt", { date: formatDate(code.usedAt, locale) }) : t("owner.bc.validUntil", { date: formatDate(code.validUntil, locale) })}
        </p>
        {code.status === "ACTIVE" && confirmId !== code.id && <button className="button button-secondary mt-2" disabled={busy} onClick={() => setConfirmId(code.id)}>{t("owner.bc.revoke")}</button>}
        {code.needsReview && <button className="button button-secondary mt-2" disabled={busy} title={t("owner.bc.reviewHint")} onClick={() => void review(code.id)}>{t("owner.bc.review")}</button>}
        {confirmId === code.id && <div className="mt-2 rounded-lg bg-amber-50 p-3" role="alertdialog" aria-label={t("owner.bc.revokeDialog")}>
          <p>{t("owner.bc.revokeText")}</p>
          <div className="mt-2 flex gap-2">
            <button className="button button-danger" disabled={busy} onClick={() => void revoke(code.id)}>{t("owner.bc.revokeDialog")}</button>
            <button className="button button-secondary" onClick={() => setConfirmId(null)}>{t("owner.rt.discard")}</button>
          </div>
        </div>}
      </li>)}
    </ul>}
  </div>;
}
