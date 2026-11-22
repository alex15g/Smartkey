"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { formatDateTime } from "../../lib/booking";
import { type Locale, type MessageKey, type Translate } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { OwnerField } from "./OwnerField";

export type StaffCard = {
  id: string; label: string; cabinIds: string[]; status: "ACTIVE" | "REVOKED";
  createdAt: string; revokedAt: string | null; lastUsedAt: string | null;
};
type Cabin = { id: string; name: string };
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

//the same rule as the backend: 4 to 10 bytes in hex, separators ignored
const HEX_UID = /^([0-9A-F]{2}){4,10}$/;

function normalizedUid(value: string) {
  return value.replace(/[\s:-]/g, "").toUpperCase();
}

function formatDate(value: string, locale: Locale) {
  return formatDateTime(value, locale);
}

//the backend answers in english, so the message is chosen from the http status
function failure(error: unknown, messages: { 400?: string; 404?: string; 409?: string; fallback: string }) {
  const status = (error as { status?: number } | null)?.status;
  return (status === 400 ? messages[400] : status === 404 ? messages[404] : status === 409 ? messages[409] : undefined) ?? messages.fallback;
}

function CabinChoice({ cabins, selected, onChange, idPrefix, t }: {
  cabins: Cabin[]; selected: string[]; onChange: (ids: string[]) => void; idPrefix: string; t: Translate;
}) {
  if (cabins.length === 0) return <p className="notice sm:col-span-2">{t("owner.sc.noCabins")}</p>;
  return <fieldset className="field sm:col-span-2">
    <legend>{t("owner.sc.cabins")}</legend>
    <div className="mt-1 flex flex-wrap gap-x-5 gap-y-2">
      {cabins.map((cabin) => <label key={cabin.id} htmlFor={`${idPrefix}-${cabin.id}`} className="field-choice">
        <input id={`${idPrefix}-${cabin.id}`} type="checkbox" checked={selected.includes(cabin.id)}
          onChange={(event) => onChange(event.target.checked ? [...selected, cabin.id] : selected.filter((id) => id !== cabin.id))} />
        {cabin.name}
      </label>)}
    </div>
  </fieldset>;
}

export function StaffCardsPanel({ cabins, request }: { cabins: Cabin[]; request: Request }) {
  const t = useT();
  const locale = useLocale();
  const [cards, setCards] = useState<StaffCard[] | null>(null);
  const [label, setLabel] = useState("");
  const [uid, setUid] = useState("");
  const [selected, setSelected] = useState<string[]>([]);
  const [uidError, setUidError] = useState("");
  const [cabinError, setCabinError] = useState("");
  const [editId, setEditId] = useState<string | null>(null);
  const [editLabel, setEditLabel] = useState("");
  const [editCabins, setEditCabins] = useState<string[]>([]);
  const [confirmId, setConfirmId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const reload = useCallback(async () => setCards(await request<StaffCard[]>("staff-cards")), [request]);
  useEffect(() => {
    let active = true;
    request<StaffCard[]>("staff-cards").then((list) => { if (active) setCards(list); })
      .catch(() => { if (active) setError(t("owner.sc.loadFailed")); });
    return () => { active = false; };
  }, [request, t]);

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(""); setNotice("");
    const clean = normalizedUid(uid);
    const badUid = !HEX_UID.test(clean);
    const noCabin = selected.length === 0;
    setUidError(badUid ? t("owner.sc.uidInvalid") : "");
    setCabinError(noCabin ? t("owner.sc.cabinsRequired") : "");
    if (badUid || noCabin) return;
    setBusy(true);
    try {
      await request("staff-cards", { method: "POST", body: JSON.stringify({ label: label.trim(), uid: clean, cabinIds: selected }) });
      //the uid is cleared at once, it exists only in this field until the card is registered
      setUid(""); setLabel(""); setSelected([]);
      setNotice(t("owner.sc.created"));
      await reload();
    } catch (e) {
      setError(failure(e, { 400: t("owner.sc.createE400"), 404: t("owner.sc.createE404"), 409: t("owner.sc.createE409"), fallback: t("owner.sc.createFailed") }));
    } finally { setBusy(false); }
  }

  async function save(card: StaffCard) {
    setBusy(true); setError(""); setNotice("");
    try {
      await request(`staff-cards/${card.id}`, { method: "PATCH", body: JSON.stringify({ label: editLabel.trim(), cabinIds: editCabins }) });
      setEditId(null);
      setNotice(t("owner.sc.saved"));
      await reload();
    } catch (e) {
      setError(failure(e, { 400: t("owner.sc.createE400"), 404: t("owner.sc.updateE404"), 409: t("owner.sc.updateE409"), fallback: t("owner.sc.updateFailed") }));
    } finally { setBusy(false); }
  }

  async function revoke(id: string) {
    setBusy(true); setError(""); setNotice(""); setConfirmId(null);
    try {
      await request<void>(`staff-cards/${id}`, { method: "DELETE" });
      setNotice(t("owner.sc.revoked"));
      await reload();
    } catch { setError(t("owner.sc.revokeFailed")); }
    finally { setBusy(false); }
  }

  function startEdit(card: StaffCard) {
    setEditId(card.id); setEditLabel(card.label); setEditCabins(card.cabinIds); setConfirmId(null); setError(""); setNotice("");
  }

  const cabinName = (id: string) => cabins.find((cabin) => cabin.id === id)?.name ?? t("owner.sc.cabinFallback");

  return <article className="card p-5" aria-label={t("owner.sc.title")}>
    <h2 className="text-xl font-bold">{t("owner.sc.title")}</h2>
    <p className="mt-1 text-sm text-stone-500">{t("owner.sc.hint")}</p>
    {notice && <p className="mt-2 text-sm text-emerald-800" role="status">{notice}</p>}
    {error && <p className="mt-2 text-sm text-red-700" role="alert">{error}</p>}

    <form className="mt-3 grid gap-3 rounded-lg bg-stone-50 p-3 sm:grid-cols-2" onSubmit={create} aria-label={t("owner.sc.formAria")} noValidate>
      <OwnerField name="staff-card-label" label={t("owner.sc.label")} required maxLength={60} value={label} onChange={(e) => setLabel(e.target.value)} />
      <OwnerField name="staff-card-uid" label={t("owner.sc.uid")} required maxLength={40} autoComplete="off" spellCheck={false}
        hint={t("owner.sc.uidHint")} error={uidError} value={uid} onChange={(e) => setUid(e.target.value)} />
      <CabinChoice cabins={cabins} selected={selected} onChange={setSelected} idPrefix="staff-card-cabin" t={t} />
      {cabinError && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{cabinError}</p>}
      <button className="button sm:col-span-2" disabled={busy || label.trim() === "" || cabins.length === 0}>{t("owner.sc.create")}</button>
    </form>

    {cards !== null && cards.length === 0 && <p className="notice mt-3">{t("owner.sc.none")}</p>}
    {cards !== null && cards.length > 0 && <ul className="mt-3 grid gap-2" aria-label={t("owner.sc.listAria")}>
      {cards.map((card) => <li key={card.id} className="rounded-lg border border-stone-200 p-3" data-testid={`staff-card-${card.id}`}>
        <div className="flex flex-wrap items-center gap-2">
          <strong>{card.label}</strong>
          <span className={`badge badge-${card.status === "ACTIVE" ? "ok" : "neutral"}`} data-status={card.status}>{t(`owner.sc.st.${card.status}` as MessageKey)}</span>
        </div>
        <p className="mt-1 text-sm text-stone-600">{t("owner.sc.cabinsLine", { cabins: card.cabinIds.map(cabinName).join(", ") })}</p>
        <p className="text-sm text-stone-500">
          {card.revokedAt ? t("owner.sc.revokedAt", { date: formatDate(card.revokedAt, locale) })
            : card.lastUsedAt ? t("owner.sc.lastUsed", { date: formatDate(card.lastUsedAt, locale) }) : t("owner.sc.neverUsed")}
        </p>
        {card.status === "ACTIVE" && editId !== card.id && confirmId !== card.id && <div className="mt-2 flex flex-wrap gap-2">
          <button className="button button-secondary" disabled={busy} aria-label={t("owner.sc.editAria", { label: card.label })} onClick={() => startEdit(card)}>{t("owner.sc.edit")}</button>
          <button className="button button-secondary" disabled={busy} onClick={() => { setConfirmId(card.id); setError(""); setNotice(""); }}>{t("owner.sc.revoke")}</button>
        </div>}
        {editId === card.id && <div className="mt-2 grid gap-3 rounded-lg bg-stone-50 p-3 sm:grid-cols-2">
          <OwnerField name={`staff-card-edit-label-${card.id}`} label={t("owner.sc.label")} required maxLength={60} value={editLabel} onChange={(e) => setEditLabel(e.target.value)} />
          <CabinChoice cabins={cabins} selected={editCabins} onChange={setEditCabins} idPrefix={`staff-card-edit-${card.id}`} t={t} />
          <div className="flex gap-2 sm:col-span-2">
            <button className="button" disabled={busy || editLabel.trim() === "" || editCabins.length === 0} onClick={() => void save(card)}>{t("owner.sc.save")}</button>
            <button className="button button-secondary" onClick={() => setEditId(null)}>{t("owner.sc.cancel")}</button>
          </div>
        </div>}
        {confirmId === card.id && <div className="mt-2 rounded-lg bg-amber-50 p-3" role="alertdialog" aria-label={t("owner.sc.revokeDialog")}>
          <p>{t("owner.sc.revokeText")}</p>
          <div className="mt-2 flex gap-2">
            <button className="button button-danger" disabled={busy} onClick={() => void revoke(card.id)}>{t("owner.sc.revokeDialog")}</button>
            <button className="button button-secondary" onClick={() => setConfirmId(null)}>{t("owner.sc.cancel")}</button>
          </div>
        </div>}
      </li>)}
    </ul>}
  </article>;
}
