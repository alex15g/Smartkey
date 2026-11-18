"use client";

import { FormEvent, useRef, useState } from "react";
import Link from "next/link";
import { OwnerField, OwnerTextField } from "./OwnerField";
import { backendFieldErrors, backendMessage, FieldErrors, formFieldName } from "./form-errors";

export type OwnerProperty = {
  slug: string; name: string; description: string; location: string; publicEmail?: string; publicPhone?: string;
  publicVisible: boolean; checkInTime: string; checkOutTime: string; timezone: string; currency: string;
  termsVersion: string; termsText: string; cancellationPolicyVersion: string; cancellationPolicy: string;
  guestCancellationEnabled: boolean; cancellationDeadlineHours: number;
  paymentMethods: { method: string; enabled: boolean; instructions: string }[];
};

type ProfileFormValues = Omit<OwnerProperty, "paymentMethods"> & {
  paymentMethods: { method: string; enabled: boolean; instructions: string }[];
};

type Props = { property: OwnerProperty; onSave: (value: ProfileFormValues) => Promise<void> };

const limits: Record<string, number> = {
  slug: 140, name: 120, location: 300, timezone: 80, currency: 3, publicEmail: 254, publicPhone: 40,
  description: 4000, termsVersion: 80, termsText: 6000, cancellationPolicyVersion: 80,
  cancellationPolicy: 6000,
};

export function PropertyProfileForm({ property, onSave }: Props) {
  const formRef = useRef<HTMLFormElement>(null);
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState("");
  const [notice, setNotice] = useState("");
  const [saving, setSaving] = useState(false);
  const [attempted, setAttempted] = useState(false);
  const [touched, setTouched] = useState<Set<string>>(new Set());
  const [enabledMethods, setEnabledMethods] = useState(() => new Set(property.paymentMethods
    .filter((method) => method.enabled).map((method) => method.method)));
  const [canSubmit, setCanSubmit] = useState(true);

  function values(data: FormData): ProfileFormValues {
    return {
      ...property,
      name: String(data.get("name") ?? ""), slug: String(data.get("slug") ?? ""),
      description: String(data.get("description") ?? ""), location: String(data.get("location") ?? ""),
      publicEmail: String(data.get("publicEmail") ?? ""), publicPhone: String(data.get("publicPhone") ?? ""),
      timezone: String(data.get("timezone") ?? ""), currency: String(data.get("currency") ?? ""),
      publicVisible: data.get("publicVisible") === "on", checkInTime: String(data.get("checkInTime") ?? ""),
      checkOutTime: String(data.get("checkOutTime") ?? ""), termsVersion: String(data.get("termsVersion") ?? ""),
      termsText: String(data.get("termsText") ?? ""),
      cancellationPolicyVersion: String(data.get("cancellationPolicyVersion") ?? ""),
      cancellationPolicy: String(data.get("cancellationPolicy") ?? ""),
      guestCancellationEnabled: data.get("guestCancellationEnabled") === "on",
      cancellationDeadlineHours: Number(data.get("cancellationDeadlineHours") ?? 0),
      paymentMethods: property.paymentMethods.map((method) => ({ ...method,
        enabled: data.get(`enabled-${method.method}`) === "on",
        instructions: String(data.get(`instructions-${method.method}`) ?? ""),
      })),
    };
  }

  function validate(data: FormData) {
    const errors: FieldErrors = {};
    const required = ["slug", "name", "location", "timezone", "currency", "checkInTime", "checkOutTime",
      "termsVersion", "termsText", "cancellationPolicyVersion", "cancellationPolicy"];
    for (const name of required) {
      if (!String(data.get(name) ?? "").trim()) errors[name] = "Acest câmp este obligatoriu.";
    }
    for (const [name, max] of Object.entries(limits)) {
      if (String(data.get(name) ?? "").length > max) errors[name] = `Folosește cel mult ${max} de caractere.`;
    }
    const slug = String(data.get("slug") ?? "");
    if (slug && !/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(slug)) errors.slug = "Folosește litere mici, cifre și cratime între cuvinte.";
    const email = String(data.get("publicEmail") ?? "");
    if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) errors.publicEmail = "Introdu o adresă de email validă.";
    const currency = String(data.get("currency") ?? "");
    if (currency && !/^[A-Z]{3}$/.test(currency)) errors.currency = "Introdu codul ISO al monedei, din trei litere mari.";
    const timezone = String(data.get("timezone") ?? "");
    if (timezone && timezone.length <= 80) {
      try { new Intl.DateTimeFormat("ro-RO", { timeZone: timezone }); }
      catch { errors.timezone = "Introdu un fus orar IANA valid, de exemplu Europe/Bucharest."; }
    }
    const deadline = String(data.get("cancellationDeadlineHours") ?? "");
    if (deadline && (!Number.isInteger(Number(deadline)) || Number(deadline) < 0)) {
      errors.cancellationDeadlineHours = "Valoarea trebuie să fie un număr întreg de cel puțin 0.";
    }
    let enabledCount = 0;
    for (const method of property.paymentMethods) {
      const enabled = data.get(`enabled-${method.method}`) === "on";
      const instructions = String(data.get(`instructions-${method.method}`) ?? "");
      if (enabled) enabledCount++;
      if (instructions.length > 2000) errors[`instructions-${method.method}`] = "Folosește cel mult 2000 de caractere.";
      else if (enabled && !instructions.trim()) errors[`instructions-${method.method}`] = "Adaugă instrucțiuni pentru metoda activată.";
    }
    if (data.get("publicVisible") === "on" && enabledCount === 0) {
      errors.paymentMethods = "Activează cel puțin o metodă de plată offline înainte de publicare.";
    }
    if (property.paymentMethods.length !== 3) errors.paymentMethods = "Reîncarcă profilul și încearcă din nou.";
    return errors;
  }

  function updateValidity() {
    const form = formRef.current;
    if (form) setCanSubmit(Object.keys(validate(new FormData(form))).length === 0);
  }

  function changed(event: React.ChangeEvent<HTMLFormElement>) {
    setNotice(""); setFormError("");
    const name = formFieldName(event.target);
    if (name) setFieldErrors((current) => { const next = { ...current }; delete next[name]; return next; });
    if (attempted) setFieldErrors(validate(new FormData(event.currentTarget)));
    updateValidity();
  }

  function blurred(event: React.FocusEvent<HTMLFormElement>) {
    const name = formFieldName(event.target);
    if (!name) return;
    setTouched((current) => new Set(current).add(name));
    setFieldErrors(validate(new FormData(event.currentTarget)));
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setAttempted(true); setFormError(""); setNotice("");
    const data = new FormData(event.currentTarget);
    const errors = validate(data);
    setFieldErrors(errors); setCanSubmit(Object.keys(errors).length === 0);
    if (Object.keys(errors).length) return;
    setSaving(true);
    try {
      await onSave(values(data));
      setNotice("Profilul proprietății a fost salvat.");
    } catch (error) {
      const backendErrors = backendFieldErrors(error);
      if (Object.keys(backendErrors).length) setFieldErrors(backendErrors);
      else {
        const message = backendMessage(error, "Eroare necunoscută.");
        const mapped = mapPropertyError(message, values(data));
        setFieldErrors(mapped.fields);
        setFormError(mapped.message ?? (Object.keys(mapped.fields).length
          ? "Corectează câmpul evidențiat și încearcă din nou."
          : `Profilul nu a putut fi salvat: ${message}`));
      }
    } finally { setSaving(false); updateValidity(); }
  }

  const error = (name: string) => attempted || touched.has(name) ? fieldErrors[name] : undefined;
  const clearError = () => { setNotice(""); setFormError(""); };

  return <section className="mt-6 grid gap-5 lg:grid-cols-[1fr_280px]">
    <form ref={formRef} noValidate onSubmit={submit} onChange={changed} onBlur={blurred} className="card grid gap-4 p-5 sm:grid-cols-2">
      <p className="text-xs text-stone-500 sm:col-span-2"><span className="text-red-700">*</span> Câmp obligatoriu</p>
      <OwnerField name="name" label="Numele proprietății" required maxLength={120} defaultValue={property.name} error={error("name")} onValueChange={clearError} />
      <OwnerField name="slug" label="Adresă publică (slug)" required maxLength={140} pattern="[a-z0-9]+(?:-[a-z0-9]+)*" defaultValue={property.slug} error={error("slug")} onValueChange={clearError} hint="Litere mici, cifre și cratime." />
      <OwnerField name="location" label="Localitate" required maxLength={300} defaultValue={property.location} error={error("location")} onValueChange={clearError} />
      <OwnerField name="timezone" label="Fus orar IANA" required maxLength={80} defaultValue={property.timezone} error={error("timezone")} onValueChange={clearError} />
      <OwnerField name="publicEmail" label="Email public" type="email" maxLength={254} defaultValue={property.publicEmail ?? ""} error={error("publicEmail")} onValueChange={clearError} />
      <OwnerField name="publicPhone" label="Telefon public" maxLength={40} defaultValue={property.publicPhone ?? ""} error={error("publicPhone")} onValueChange={clearError} />
      <OwnerField name="currency" label="Monedă ISO" required maxLength={3} pattern="[A-Z]{3}" defaultValue={property.currency} error={error("currency")} onValueChange={clearError} />
      <OwnerField name="checkInTime" label="Ora check-in" type="time" required defaultValue={property.checkInTime} error={error("checkInTime")} onValueChange={clearError} />
      <OwnerField name="checkOutTime" label="Ora check-out" type="time" required defaultValue={property.checkOutTime} error={error("checkOutTime")} onValueChange={clearError} />
      <OwnerTextField name="description" label="Descriere" maxLength={4000} rows={3} span defaultValue={property.description} error={error("description")} onValueChange={clearError} />
      <OwnerTextField name="termsText" label="Termeni" required maxLength={6000} rows={3} span defaultValue={property.termsText} error={error("termsText")} onValueChange={clearError} />
      <OwnerField name="termsVersion" label="Versiunea termenilor" required maxLength={80} defaultValue={property.termsVersion} error={error("termsVersion")} onValueChange={clearError} />
      <OwnerTextField name="cancellationPolicy" label="Politica de anulare" required maxLength={6000} rows={3} span defaultValue={property.cancellationPolicy} error={error("cancellationPolicy")} onValueChange={clearError} />
      <OwnerField name="cancellationPolicyVersion" label="Versiunea politicii" required maxLength={80} defaultValue={property.cancellationPolicyVersion} error={error("cancellationPolicyVersion")} onValueChange={clearError} />
      <OwnerField name="cancellationDeadlineHours" label="Termen anulare (ore)" type="number" min={0} step={1} defaultValue={String(property.cancellationDeadlineHours)} error={error("cancellationDeadlineHours")} onValueChange={clearError} />
      <label className="flex items-center gap-2"><input type="checkbox" name="publicVisible" defaultChecked={property.publicVisible} /> Publică pagina proprietății</label>
      <label className="flex items-center gap-2"><input type="checkbox" name="guestCancellationEnabled" defaultChecked={property.guestCancellationEnabled} /> Permite anularea de către oaspete</label>
      {property.paymentMethods.map((item) => <div key={item.method} className="rounded-xl bg-stone-50 p-3">
        <label className="flex items-center gap-2 font-bold"><input type="checkbox" name={`enabled-${item.method}`} defaultChecked={item.enabled}
          onChange={(event) => setEnabledMethods((current) => {
            const next = new Set(current);
            if (event.target.checked) next.add(item.method); else next.delete(item.method);
            return next;
          })} /> {item.method}</label>
        <OwnerTextField name={`instructions-${item.method}`} label={`Instrucțiuni ${item.method}`}
          required={enabledMethods.has(item.method)} maxLength={2000} rows={2} defaultValue={item.instructions}
          error={error(`instructions-${item.method}`)} onValueChange={clearError} />
      </div>)}
      {error("paymentMethods") && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{error("paymentMethods")}</p>}
      {formError && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{formError}</p>}
      {notice && <p className="notice sm:col-span-2" role="status">{notice}</p>}
      <button className="button sm:col-span-2" disabled={saving || !canSubmit}>{saving ? "Se salvează…" : "Salvează profilul"}</button>
    </form>
    <aside className="card h-fit p-5"><h2 className="font-bold">Publicare</h2><p className="mt-2 text-sm text-stone-600">Pagina este vizibilă când profilul este complet, există o cabană activă și cel puțin o metodă de plată offline este configurată.</p><Link className="mt-4 inline-block text-sm text-emerald-800 underline" href={property.slug ? `/p/${property.slug}` : "/"}>Deschide pagina publică</Link></aside>
  </section>;
}

function mapPropertyError(message: string, values: ProfileFormValues): { fields: FieldErrors; message?: string } {
  const text = message.toLocaleLowerCase("ro-RO");
  if (text.includes("slug is already in use")) return { fields: { slug: "Această adresă publică este deja folosită." } };
  if (text.includes("timezone is invalid")) return { fields: { timezone: "Fusul orar nu este valid." } };
  if (text.includes("enabled payment methods require instructions")) {
    return { fields: Object.fromEntries(values.paymentMethods.filter((item) => item.enabled)
      .map((item) => [`instructions-${item.method}`, "Adaugă instrucțiuni pentru metoda activată."] )) };
  }
  if (text.includes("at least one offline payment method")) {
    return { fields: {}, message: "Activează cel puțin o metodă de plată pentru publicare." };
  }
  return { fields: {} };
}
