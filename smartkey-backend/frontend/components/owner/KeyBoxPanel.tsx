"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { intlLocale, type Locale, type MessageKey, type Translate } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { OwnerField } from "./OwnerField";
import { StatusBadge } from "../ui/StatusBadge";
import { SlotStateLine, firmwareLabel, modeLabel } from "./DeviceStateBadges";
import { BackupCodesPanel } from "./BackupCodesPanel";

export type KeyBoxSlot = { slotNumber: number; cabinId?: string | null; keyState?: string | null; doorState?: string | null };
export type KeyBox = {
  id: string; deviceId: string; name: string; online: boolean; mode: string; lastSeenAt?: string | null;
  firmwareVersion?: string | null; slots: KeyBoxSlot[];
};
export type KeyBoxCabin = { id: string; name: string };
export type CredentialState = {
  username: string; status: "PENDING" | "ACTIVE" | "REVOKED"; version: number;
  issuedAt: string | null; revokedAt: string | null; lastError: string | null;
};
export type HistoryKind = "events" | "alerts" | "commands";
//the only place where the plain mqtt password exists, it is never stored outside this component state
type IssuedPassword = { boxId: string; username: string; password: string; version: number };
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

function formatDate(value: string | null | undefined, locale: Locale) {
  return value ? new Date(value).toLocaleString(intlLocale(locale)) : "—";
}

//the backend answers in english, so the message is chosen from the http status
function errorText(error: unknown, conflict: string, fallback: string, t: Translate) {
  const status = (error as { status?: number } | null)?.status;
  if (status === 409) return conflict;
  if (status === 404) return t("owner.kb.err.notFound");
  if (status === 503) return t("owner.kb.err.broker");
  if (status === 400) return t("owner.kb.err.invalid");
  return fallback;
}

export function KeyBoxPanel({ boxes, cabins, request, onBoxesChange, onShowHistory }: {
  boxes: KeyBox[]; cabins: KeyBoxCabin[]; request: Request;
  onBoxesChange: (boxes: KeyBox[]) => void; onShowHistory: (boxId: string, kind: HistoryKind) => void;
}) {
  const t = useT();
  const [issued, setIssued] = useState<IssuedPassword | null>(null);
  const [deviceId, setDeviceId] = useState("");
  const [name, setName] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const usedCabins = new Set(boxes.flatMap((box) => box.slots.map((slot) => slot.cabinId)));
  const freeCabins = cabins.filter((cabin) => !usedCabins.has(cabin.id));

  async function register(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true); setError("");
    try {
      const created = await request<KeyBox & { mqttCredentials?: { username: string; password: string; version: number } | null }>(
        "key-boxes", { method: "POST", body: JSON.stringify({ deviceId: deviceId.trim(), name: name.trim() }) });
      //the password of the registration answer is shown through the same one-time block
      if (created.mqttCredentials) setIssued({ boxId: created.id, ...created.mqttCredentials });
      setDeviceId(""); setName("");
      onBoxesChange(await request<KeyBox[]>("key-boxes"));
    } catch (e) { setError(errorText(e, t("owner.kb.dupDevice"), t("owner.kb.registerFailed"), t)); }
    finally { setBusy(false); }
  }

  return <article className="card p-5">
    <h2 className="text-xl font-bold">{t("owner.kb.title")}</h2>
    <form className="mt-3 grid gap-3 rounded-xl border border-stone-200 p-4 sm:grid-cols-2" onSubmit={register} aria-label={t("owner.kb.registerAria")}>
      <h3 className="font-bold sm:col-span-2">{t("owner.kb.registerTitle")}</h3>
      <OwnerField name="keyBoxDeviceId" label={t("owner.kb.deviceIdLabel")} required maxLength={64} pattern="[A-Za-z0-9_\-]+"
        hint={t("owner.kb.deviceHint")} value={deviceId} onChange={(e) => setDeviceId(e.target.value)} />
      <OwnerField name="keyBoxName" label={t("owner.kb.boxName")} required maxLength={120} value={name} onChange={(e) => setName(e.target.value)} />
      {error && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{error}</p>}
      <button className="button sm:col-span-2" disabled={busy}>{t("owner.kb.register")}</button>
    </form>
    {boxes.length === 0 && <p className="notice mt-3">{t("owner.kb.none")}</p>}
    {boxes.map((box) => <KeyBoxCard key={box.id} box={box} boxes={boxes} cabins={cabins} freeCabins={freeCabins} request={request}
      issued={issued?.boxId === box.id ? issued : null} onIssued={setIssued} onBoxesChange={onBoxesChange} onShowHistory={onShowHistory} />)}
  </article>;
}

function KeyBoxCard({ box, boxes, cabins, freeCabins, request, issued, onIssued, onBoxesChange, onShowHistory }: {
  box: KeyBox; boxes: KeyBox[]; cabins: KeyBoxCabin[]; freeCabins: KeyBoxCabin[]; request: Request;
  issued: IssuedPassword | null; onIssued: (value: IssuedPassword | null) => void;
  onBoxesChange: (boxes: KeyBox[]) => void; onShowHistory: (boxId: string, kind: HistoryKind) => void;
}) {
  const t = useT();
  const locale = useLocale();
  const [expanded, setExpanded] = useState(issued !== null);
  return <details open={expanded} onToggle={(e) => setExpanded(e.currentTarget.open)} className="mt-3 rounded-xl border border-stone-200 p-4">
    <summary className="cursor-pointer font-bold">{box.name} <span className="ml-2 inline-flex flex-wrap items-center gap-2 font-normal"><StatusBadge kind="device" status={box.online ? "ONLINE" : "OFFLINE"} /><StatusBadge kind="device" status={box.mode} label={modeLabel(box.mode, locale)} /></span></summary>
    <p className="mt-2 text-sm text-stone-500">{t("owner.kb.deviceLine", { deviceId: box.deviceId, lastSeen: box.lastSeenAt ? new Date(box.lastSeenAt).toLocaleString(intlLocale(locale)) : t("owner.kb.unknownTime"), firmware: firmwareLabel(box.firmwareVersion, locale) })}</p>
    <div className="mt-2 text-sm">{t("owner.kb.slots")}{box.slots.length === 0 ? " —" : <ul className="mt-1 grid gap-1">{box.slots.map((slot) => <SlotStateLine key={slot.slotNumber} slotNumber={slot.slotNumber} cabinName={slot.cabinId ? (cabins.find((c) => c.id === slot.cabinId)?.name ?? t("owner.kb.cabinFallback")) : null} keyState={slot.keyState} doorState={slot.doorState} />)}</ul>}</div>
    <RemoteUnlockSection box={box} cabins={cabins} request={request} />
    <BackupCodesPanel box={box} cabins={cabins} request={request} />
    <SlotForm box={box} boxes={boxes} freeCabins={freeCabins} request={request} onBoxesChange={onBoxesChange} />
    <MqttCredentialsSection boxId={box.id} request={request} issued={issued} onIssued={onIssued} />
    <div className="mt-3 flex gap-3">
      <button className="text-sm text-emerald-800 underline" onClick={() => onShowHistory(box.id, "events")}>{t("owner.kb.history.events")}</button>
      <button className="text-sm text-emerald-800 underline" onClick={() => onShowHistory(box.id, "alerts")}>{t("owner.kb.history.alerts")}</button>
      <button className="text-sm text-emerald-800 underline" onClick={() => onShowHistory(box.id, "commands")}>{t("owner.kb.history.commands")}</button>
    </div>
  </details>;
}

const MIN_REASON = 5;

//the backend is the real guard, the button state only avoids requests that would be refused
function unlockBlocker(box: KeyBox, slot: KeyBoxSlot, t: Translate) {
  if (!box.online) return t("owner.kb.ul.offline");
  if (box.mode !== "ONLINE") return t("owner.kb.ul.degraded");
  if (slot.doorState === "OPEN") return t("owner.kb.ul.open");
  return "";
}

function unlockError(error: unknown, t: Translate) {
  const status = (error as { status?: number } | null)?.status;
  if (status === 404) return t("owner.kb.ul.e404");
  if (status === 409) return t("owner.kb.ul.e409");
  if (status === 429) return t("owner.kb.ul.e429");
  if (status === 400) return t("owner.kb.ul.e400", { min: MIN_REASON });
  return t("owner.kb.ul.failed");
}

function RemoteUnlockSection({ box, cabins, request }: { box: KeyBox; cabins: KeyBoxCabin[]; request: Request }) {
  const t = useT();
  const [target, setTarget] = useState<KeyBoxSlot | null>(null);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [done, setDone] = useState("");
  if (box.slots.length === 0) return null;

  function close() {
    setTarget(null); setReason(""); setError("");
  }

  async function unlock() {
    if (!target) return;
    setBusy(true); setError(""); setDone("");
    try {
      await request(`key-boxes/${box.id}/slots/${target.slotNumber}/unlock`, { method: "POST", body: JSON.stringify({ reason: reason.trim() }) });
      setDone(t("owner.kb.ul.done", { slot: target.slotNumber }));
      close();
    } catch (e) { setError(unlockError(e, t)); }
    finally { setBusy(false); }
  }

  return <div className="mt-3 rounded-lg border border-stone-200 p-3 text-sm" aria-label={t("owner.kb.ul.region")}>
    <h3 className="font-bold">{t("owner.kb.ul.region")}</h3>
    <div className="mt-2 flex flex-wrap gap-2">
      {box.slots.map((slot) => {
        const blocker = unlockBlocker(box, slot, t);
        const cabin = cabins.find((c) => c.id === slot.cabinId)?.name;
        return <button key={slot.slotNumber} className="button button-secondary" disabled={busy || blocker !== ""} title={blocker || undefined}
          onClick={() => { setTarget(slot); setDone(""); setError(""); }}>
          {cabin ? t("owner.kb.ul.btnCabin", { slot: slot.slotNumber, cabin }) : t("owner.kb.ul.btn", { slot: slot.slotNumber })}
        </button>;
      })}
    </div>
    {done && <p className="mt-2 text-emerald-800" role="status">{done}</p>}
    {!target && error && <p className="mt-2 text-red-700" role="alert">{error}</p>}
    {target && <div className="mt-2 rounded-lg bg-amber-50 p-3" role="alertdialog" aria-label={t("owner.kb.ul.dialog")}>
      <p>{t("owner.kb.ul.text", { slot: target.slotNumber })}</p>
      {target.keyState === "WITH_GUEST" && <p className="mt-1 font-bold">{t("owner.kb.ul.warning")}</p>}
      <div className="field mt-2">
        <label htmlFor={`unlock-reason-${box.id}`}>{t("owner.kb.ul.reason")}</label>
        <textarea id={`unlock-reason-${box.id}`} value={reason} maxLength={200} rows={2} onChange={(e) => setReason(e.target.value)} />
        <p className="text-xs text-stone-500">{t("owner.kb.ul.reasonHint")}</p>
      </div>
      {error && <p className="mt-2 text-red-700" role="alert">{error}</p>}
      <div className="mt-2 flex gap-2">
        <button className="button" disabled={busy || reason.trim().length < MIN_REASON} onClick={() => void unlock()}>{t("owner.kb.ul.dialog")}</button>
        <button className="button button-secondary" disabled={busy} onClick={close}>{t("owner.rt.discard")}</button>
      </div>
    </div>}
  </div>;
}

function SlotForm({ box, boxes, freeCabins, request, onBoxesChange }: {
  box: KeyBox; boxes: KeyBox[]; freeCabins: KeyBoxCabin[]; request: Request; onBoxesChange: (boxes: KeyBox[]) => void;
}) {
  const t = useT();
  const nextSlot = Math.max(0, ...box.slots.map((slot) => slot.slotNumber)) + 1;
  const [slotNumber, setSlotNumber] = useState(String(nextSlot));
  const [cabinId, setCabinId] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const selectedCabin = freeCabins.some((cabin) => cabin.id === cabinId) ? cabinId : freeCabins[0]?.id ?? "";

  async function assign(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true); setError("");
    try {
      const updated = await request<KeyBox>(`key-boxes/${box.id}/slots`, {
        method: "POST", body: JSON.stringify({ slotNumber: Number(slotNumber), cabinId: selectedCabin }),
      });
      onBoxesChange(boxes.map((item) => item.id === box.id ? { ...item, slots: updated.slots } : item));
      setSlotNumber(String(Math.max(0, ...updated.slots.map((slot) => slot.slotNumber)) + 1));
    } catch (e) {
      const detail = e instanceof Error ? e.message : "";
      const conflict = detail.includes("cabin") ? t("owner.kb.slotCabinTaken") : t("owner.kb.slotTaken");
      setError(errorText(e, conflict, t("owner.kb.assignFailed"), t));
    } finally { setBusy(false); }
  }

  return <form className="mt-3 grid gap-3 rounded-lg bg-stone-50 p-3 sm:grid-cols-2" onSubmit={assign} aria-label={t("owner.kb.assignAria", { name: box.name })}>
    <OwnerField name={`slot-number-${box.id}`} label={t("owner.kb.slotNumber")} type="number" min={1} required value={slotNumber}
      onChange={(e) => setSlotNumber(e.target.value)} />
    <div className="field">
      <label htmlFor={`slot-cabin-${box.id}`}>{t("owner.c.cabin")}</label>
      <select id={`slot-cabin-${box.id}`} value={selectedCabin} onChange={(e) => setCabinId(e.target.value)} disabled={freeCabins.length === 0}>
        {freeCabins.length === 0 && <option value="">{t("owner.kb.noFreeCabin")}</option>}
        {freeCabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}
      </select>
    </div>
    {error && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{error}</p>}
    <button className="button button-secondary sm:col-span-2" disabled={busy || !selectedCabin}>{t("owner.kb.assign")}</button>
  </form>;
}

function MqttCredentialsSection({ boxId, request, issued, onIssued }: {
  boxId: string; request: Request; issued: IssuedPassword | null; onIssued: (value: IssuedPassword | null) => void;
}) {
  const t = useT();
  const locale = useLocale();
  const [state, setState] = useState<CredentialState | null>(null);
  const [confirm, setConfirm] = useState<"rotate" | "revoke" | null>(null);
  const [copied, setCopied] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const path = `key-boxes/${boxId}/mqtt-credentials`;

  const loadState = useCallback(() => request<CredentialState>(path).then(setState), [request, path]);
  useEffect(() => {
    let active = true;
    request<CredentialState>(path).then((value) => { if (active) setState(value); })
      .catch(() => { if (active) setError(t("owner.kb.mq.stateFailed")); });
    return () => { active = false; };
  }, [request, path, t]);

  async function issue() {
    setBusy(true); setError(""); setConfirm(null); setCopied(false);
    try {
      const result = await request<{ username: string; password: string; version: number }>(path, { method: "POST" });
      onIssued({ boxId, ...result });
      //refresh only this section, a full page reload could drop the one-time password
      await loadState();
    } catch (e) { setError(errorText(e, t("owner.kb.mq.issueConflict"), t("owner.kb.mq.issueFailed"), t)); }
    finally { setBusy(false); }
  }

  async function revoke() {
    setBusy(true); setError(""); setConfirm(null);
    try {
      await request<void>(path, { method: "DELETE" });
      onIssued(null);
      await loadState();
    } catch (e) { setError(errorText(e, t("owner.kb.mq.revokeConflict"), t("owner.kb.mq.revokeFailed"), t)); }
    finally { setBusy(false); }
  }

  async function copyPassword() {
    if (!issued) return;
    try {
      await navigator.clipboard.writeText(issued.password);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch { setError(t("owner.kb.mq.copyFailed")); }
  }

  const active = state?.status === "ACTIVE";
  return <div className="mt-3 rounded-lg border border-stone-200 p-3 text-sm" aria-label={t("owner.kb.mq.title")}>
    <h3 className="font-bold">{t("owner.kb.mq.title")}</h3>
    {state && <p className="mt-1" data-testid="credential-status">
      {t("owner.kb.mq.line", { status: t(`owner.kb.st.${state.status}` as MessageKey), version: state.version, user: state.username, issued: formatDate(state.issuedAt, locale), revoked: formatDate(state.revokedAt, locale) })}
      {state.lastError && t("owner.kb.mq.lastError", { error: state.lastError })}
    </p>}
    {error && <p className="mt-2 text-red-700" role="alert">{error}</p>}
    {!confirm && <div className="mt-2 flex flex-wrap gap-2">
      <button className="button button-secondary" disabled={busy || !state} onClick={() => active ? setConfirm("rotate") : void issue()}>
        {active ? t("owner.kb.mq.rotate") : t("owner.kb.mq.issue")}
      </button>
      {active && <button className="button button-secondary" disabled={busy} onClick={() => setConfirm("revoke")}>{t("owner.kb.mq.revoke")}</button>}
    </div>}
    {confirm === "rotate" && <div className="mt-2 rounded-lg bg-amber-50 p-3" role="alertdialog" aria-label={t("owner.kb.mq.rotateAria")}>
      <p>{t("owner.kb.mq.rotateText")}</p>
      <div className="mt-2 flex gap-2">
        <button className="button" disabled={busy} onClick={() => void issue()}>{t("owner.kb.mq.rotateAria")}</button>
        <button className="button button-secondary" onClick={() => setConfirm(null)}>{t("owner.rt.discard")}</button>
      </div>
    </div>}
    {confirm === "revoke" && <div className="mt-2 rounded-lg bg-amber-50 p-3" role="alertdialog" aria-label={t("owner.kb.mq.revokeAria")}>
      <p>{t("owner.kb.mq.revokeText")}</p>
      <div className="mt-2 flex gap-2">
        <button className="button" disabled={busy} onClick={() => void revoke()}>{t("owner.kb.mq.revokeAria")}</button>
        <button className="button button-secondary" onClick={() => setConfirm(null)}>{t("owner.rt.discard")}</button>
      </div>
    </div>}
    {issued && <div className="mt-3 rounded-lg bg-emerald-50 p-3" role="status">
      <p className="font-bold">{t("owner.kb.mq.once")}</p>
      <p>{t("owner.kb.mq.user")} <strong className="font-mono" data-testid="mqtt-username">{issued.username}</strong> {t("owner.kb.mq.version", { version: issued.version })}</p>
      <p>{t("owner.kb.mq.password")} <code className="font-mono text-base font-bold" data-testid="mqtt-password">{issued.password}</code></p>
      <div className="mt-2 flex items-center gap-3">
        <button className="button button-secondary" onClick={() => void copyPassword()}>{t("owner.kb.mq.copy")}</button>
        {copied && <span aria-live="polite">{t("owner.kb.mq.copied")}</span>}
        <button className="text-emerald-800 underline" onClick={() => { onIssued(null); setCopied(false); }}>{t("owner.kb.mq.hide")}</button>
      </div>
    </div>}
  </div>;
}
