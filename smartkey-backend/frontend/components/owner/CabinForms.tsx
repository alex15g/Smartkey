"use client";

import { ChangeEvent, FormEvent, useState } from "react";
import { OwnerField, OwnerTextField } from "./OwnerField";
import { backendFieldErrors, backendMessage, FieldErrors, formFieldName } from "./form-errors";

export type OwnerCabin = {
  id: string; name: string; description: string; capacity: number; active: boolean;
  houseRules: string; facilities: string[]; featured: boolean; instantBooking?: boolean;
};

type CabinValues = Omit<OwnerCabin, "id" | "active">;
type CabinFormProps = { cabin?: OwnerCabin; onSave: (body: CabinValues) => Promise<void> };

function cabinErrors(data: FormData): FieldErrors {
  const errors: FieldErrors = {};
  const name = String(data.get("name") ?? "");
  const capacity = String(data.get("capacity") ?? "");
  const description = String(data.get("description") ?? "");
  const houseRules = String(data.get("houseRules") ?? "");
  const facilities = String(data.get("facilities") ?? "").split(",").map((item) => item.trim()).filter(Boolean);
  if (!name.trim()) errors.name = "Acest câmp este obligatoriu.";
  else if (name.length > 120) errors.name = "Folosește cel mult 120 de caractere.";
  if (!capacity || !Number.isInteger(Number(capacity)) || Number(capacity) < 1) {
    errors.capacity = "Introdu un număr întreg de persoane mai mare decât 0.";
  }
  if (description.length > 2000) errors.description = "Folosește cel mult 2000 de caractere.";
  if (houseRules.length > 4000) errors.houseRules = "Folosește cel mult 4000 de caractere.";
  if (facilities.length > 40) errors.facilities = "Poți adăuga cel mult 40 de facilități.";
  else if (facilities.some((item) => item.length > 100)) errors.facilities = "Fiecare facilitate poate avea cel mult 100 de caractere.";
  return errors;
}

export function CabinForm({ cabin, onSave }: CabinFormProps) {
  const [errors, setErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState("");
  const [notice, setNotice] = useState("");
  const [saving, setSaving] = useState(false);
  const [attempted, setAttempted] = useState(false);
  const [touched, setTouched] = useState<Set<string>>(new Set());
  const [canSubmit, setCanSubmit] = useState(Boolean(cabin?.name && cabin.capacity > 0));

  function update(event: React.ChangeEvent<HTMLFormElement>) {
    setNotice(""); setFormError("");
    const name = formFieldName(event.target);
    if (name) setErrors((current) => { const next = { ...current }; delete next[name]; return next; });
    const next = cabinErrors(new FormData(event.currentTarget));
    setCanSubmit(Object.keys(next).length === 0);
    if (attempted) setErrors(next);
  }

  function blurred(event: React.FocusEvent<HTMLFormElement>) {
    const name = formFieldName(event.target);
    if (!name) return;
    setTouched((current) => new Set(current).add(name));
    setErrors(cabinErrors(new FormData(event.currentTarget)));
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setAttempted(true); setNotice(""); setFormError("");
    const data = new FormData(event.currentTarget);
    const validationErrors = cabinErrors(data);
    setErrors(validationErrors); setCanSubmit(Object.keys(validationErrors).length === 0);
    if (Object.keys(validationErrors).length) return;
    setSaving(true);
    try {
      await onSave({
        name: String(data.get("name")), description: String(data.get("description") ?? ""),
        capacity: Number(data.get("capacity")), houseRules: String(data.get("houseRules") ?? ""),
        facilities: String(data.get("facilities") ?? "").split(",").map((value) => value.trim()).filter(Boolean),
        featured: data.get("featured") === "on",
        //a new cabin always starts with instant booking off
        instantBooking: cabin ? data.get("instantBooking") === "on" : undefined,
      });
      setNotice(cabin ? "Modificările cabanei au fost salvate." : "Cabana a fost creată.");
    } catch (error) {
      const backendErrors = backendFieldErrors(error);
      if (Object.keys(backendErrors).length) setErrors(backendErrors);
      else setFormError(`Cabana nu a putut fi salvată: ${backendMessage(error, "Eroare necunoscută.")}`);
    } finally { setSaving(false); }
  }

  const fieldError = (name: string) => attempted || touched.has(name) ? errors[name] : undefined;
  const clearMessage = () => { setNotice(""); setFormError(""); };

  return <form noValidate onSubmit={submit} onChange={update} onBlur={blurred} className="card grid gap-3 p-5 sm:grid-cols-2">
    <h2 className="text-lg font-bold sm:col-span-2">{cabin ? `Editează ${cabin.name}` : "Adaugă o cabană"}</h2>
    <p className="text-xs text-stone-500 sm:col-span-2"><span className="text-red-700">*</span> Câmp obligatoriu</p>
    <OwnerField name="name" label="Nume" required maxLength={120} defaultValue={cabin?.name ?? ""} error={fieldError("name")} onValueChange={clearMessage} />
    <OwnerField name="capacity" label="Capacitate" type="number" min={1} step={1} required defaultValue={cabin ? String(cabin.capacity) : ""} error={fieldError("capacity")} onValueChange={clearMessage} />
    <OwnerTextField name="description" label="Descriere" maxLength={2000} rows={3} span defaultValue={cabin?.description ?? ""} error={fieldError("description")} onValueChange={clearMessage} />
    <OwnerTextField name="houseRules" label="Reguli" maxLength={4000} rows={3} span defaultValue={cabin?.houseRules ?? ""} error={fieldError("houseRules")} onValueChange={clearMessage} />
    <OwnerField name="facilities" label="Facilități, separate prin virgulă" defaultValue={cabin?.facilities.join(", ") ?? ""} error={fieldError("facilities")} onValueChange={clearMessage} hint="Cel mult 40 de valori, fiecare cu maximum 100 de caractere." />
    <label className="flex items-center gap-2"><input type="checkbox" name="featured" defaultChecked={cabin?.featured ?? false} /> Evidențiată</label>
    {cabin && <label className="flex items-center gap-2 sm:col-span-2"><input type="checkbox" name="instantBooking" defaultChecked={cabin.instantBooking ?? false} /> Rezervare instant: rezervările din site se confirmă automat, fără aprobarea ta</label>}
    {formError && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{formError}</p>}
    {notice && <p className="notice sm:col-span-2" role="status">{notice}</p>}
    <button className="button sm:col-span-2" disabled={saving || !canSubmit}>{saving ? "Se salvează…" : cabin ? "Salvează cabana" : "Creează cabana"}</button>
  </form>;
}

const MAX_PHOTO_SIZE = 5 * 1024 * 1024;

export function CabinPhotoUpload({ onUpload }: { onUpload: (file: File) => Promise<void> }) {
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [uploading, setUploading] = useState(false);

  function selectFile(event: ChangeEvent<HTMLInputElement>) {
    const selected = event.target.files?.[0] ?? null;
    setFile(selected); setNotice("");
    if (!selected) { setError(""); return; }
    if (!selected.size) { setError("Imaginea nu poate fi goală."); return; }
    if (selected.type !== "image/jpeg" && selected.type !== "image/png") {
      setError("Alege o imagine JPEG sau PNG."); return;
    }
    if (selected.size > MAX_PHOTO_SIZE) {
      setError("Imaginea trebuie să aibă cel mult 5 MiB."); return;
    }
    setError("");
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setNotice("");
    if (!file || file.size > MAX_PHOTO_SIZE || (file.type !== "image/jpeg" && file.type !== "image/png")) return;
    const form = event.currentTarget;
    setUploading(true);
    try {
      await onUpload(file);
      setNotice("Fotografia a fost încărcată."); setFile(null); form.reset();
    } catch (reason) {
      setError(`Fotografia nu a putut fi încărcată: ${backendMessage(reason, "verifică formatul și dimensiunile imaginii.")}`);
    } finally { setUploading(false); }
  }

  const valid = Boolean(file && !error);
  return <form noValidate onSubmit={submit} className="mt-4 flex flex-wrap items-end gap-3">
    <div className="field">
      <label htmlFor="cabin-photo">Imagine JPEG sau PNG (max. 5 MiB) <span className="ml-1 text-red-700" aria-hidden="true">*</span></label>
      <input id="cabin-photo" name="file" type="file" accept="image/jpeg,image/png" required
        aria-invalid={error ? true : undefined} aria-describedby={error ? "cabin-photo-error" : undefined}
        onChange={selectFile} />
      {error && <p className="text-sm text-red-700" id="cabin-photo-error" role="alert">{error}</p>}
    </div>
    <button className="button" disabled={!valid || uploading}>{uploading ? "Se încarcă…" : "Încarcă fotografia"}</button>
    {notice && <p className="notice" role="status">{notice}</p>}
  </form>;
}
