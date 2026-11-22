"use client";

import { FormEvent, useRef, useState } from "react";
import Link from "next/link";
import { hasMessage, type Translate } from "../../lib/i18n";
import { useT } from "../../lib/i18n/context";
import { DEFAULT_TIMEZONE, shortTime, TIMEZONES, WHOLE_HOURS } from "../../lib/time-options";
import { OwnerField, OwnerSelectField, OwnerTextField } from "./OwnerField";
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
  const t = useT();
  //a known method has a translated name, an unknown one keeps its api name
  const methodLabel = (method: string) => { const key = `pay.${method}`; return hasMessage(key) ? t(key) : method; };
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
      if (!String(data.get(name) ?? "").trim()) errors[name] = t("owner.f.required");
    }
    for (const [name, max] of Object.entries(limits)) {
      if (String(data.get(name) ?? "").length > max) errors[name] = t("owner.f.maxChars", { max });
    }
    const slug = String(data.get("slug") ?? "");
    if (slug && !/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(slug)) errors.slug = t("owner.pf.slugInvalid");
    const email = String(data.get("publicEmail") ?? "");
    if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) errors.publicEmail = t("owner.pf.emailInvalid");
    const currency = String(data.get("currency") ?? "");
    if (currency && !/^[A-Z]{3}$/.test(currency)) errors.currency = t("owner.pf.currencyInvalid");
    const timezone = String(data.get("timezone") ?? "");
    if (timezone && timezone.length <= 80) {
      try { new Intl.DateTimeFormat("ro-RO", { timeZone: timezone }); }
      catch { errors.timezone = t("owner.pf.timezoneInvalid"); }
    }
    const deadline = String(data.get("cancellationDeadlineHours") ?? "");
    if (deadline && (!Number.isInteger(Number(deadline)) || Number(deadline) < 0)) {
      errors.cancellationDeadlineHours = t("owner.pf.deadlineInvalid");
    }
    let enabledCount = 0;
    for (const method of property.paymentMethods) {
      const enabled = data.get(`enabled-${method.method}`) === "on";
      const instructions = String(data.get(`instructions-${method.method}`) ?? "");
      if (enabled) enabledCount++;
      if (instructions.length > 2000) errors[`instructions-${method.method}`] = t("owner.f.maxChars", { max: 2000 });
      else if (enabled && !instructions.trim()) errors[`instructions-${method.method}`] = t("owner.pf.instructionsNeeded");
    }
    if (data.get("publicVisible") === "on" && enabledCount === 0) {
      errors.paymentMethods = t("owner.pf.needMethod");
    }
    if (property.paymentMethods.length !== 3) errors.paymentMethods = t("owner.pf.reload");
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
      setNotice(t("owner.pf.saved"));
    } catch (error) {
      const backendErrors = backendFieldErrors(error);
      if (Object.keys(backendErrors).length) setFieldErrors(backendErrors);
      else {
        const message = backendMessage(error, t("owner.f.unknownError"));
        const mapped = mapPropertyError(message, values(data), t);
        setFieldErrors(mapped.fields);
        setFormError(mapped.message ?? (Object.keys(mapped.fields).length
          ? t("owner.pf.fixField")
          : t("owner.pf.saveFailed", { message })));
      }
    } finally { setSaving(false); updateValidity(); }
  }

  const error = (name: string) => attempted || touched.has(name) ? fieldErrors[name] : undefined;
  const clearError = () => { setNotice(""); setFormError(""); };

  return <section className="mt-6 grid gap-5 lg:grid-cols-[1fr_280px]">
    <form ref={formRef} noValidate onSubmit={submit} onChange={changed} onBlur={blurred} className="card grid gap-4 p-5 sm:grid-cols-2">
      <p className="text-xs text-stone-500 sm:col-span-2"><span className="text-red-700">*</span> {t("owner.f.requiredLegend")}</p>
      <OwnerField name="name" label={t("owner.pf.name")} required maxLength={120} defaultValue={property.name} error={error("name")} onValueChange={clearError} />
      <OwnerField name="slug" label={t("owner.pf.slug")} required maxLength={140} pattern="[a-z0-9]+(?:-[a-z0-9]+)*" defaultValue={property.slug} error={error("slug")} onValueChange={clearError} hint={t("owner.pf.slugHint")} />
      <OwnerField name="location" label={t("owner.pf.location")} required maxLength={300} defaultValue={property.location} error={error("location")} onValueChange={clearError} />
      <OwnerSelectField name="timezone" label={t("owner.pf.timezone")} required options={TIMEZONES} existing={t("owner.pf.existing")} defaultValue={property.timezone || DEFAULT_TIMEZONE} error={error("timezone")} onValueChange={clearError} />
      <OwnerField name="publicEmail" label={t("owner.pf.publicEmail")} type="email" maxLength={254} defaultValue={property.publicEmail ?? ""} error={error("publicEmail")} onValueChange={clearError} />
      <OwnerField name="publicPhone" label={t("owner.pf.publicPhone")} maxLength={40} defaultValue={property.publicPhone ?? ""} error={error("publicPhone")} onValueChange={clearError} />
      <OwnerField name="currency" label={t("owner.pf.currency")} required maxLength={3} pattern="[A-Z]{3}" defaultValue={property.currency} error={error("currency")} onValueChange={clearError} />
      <OwnerSelectField name="checkInTime" label={t("owner.pf.checkIn")} required options={WHOLE_HOURS} existing={t("owner.pf.existing")} defaultValue={shortTime(property.checkInTime) || "15:00"} error={error("checkInTime")} onValueChange={clearError} />
      <OwnerSelectField name="checkOutTime" label={t("owner.pf.checkOut")} required options={WHOLE_HOURS} existing={t("owner.pf.existing")} defaultValue={shortTime(property.checkOutTime) || "11:00"} error={error("checkOutTime")} onValueChange={clearError} />
      <OwnerTextField name="description" label={t("owner.c.description")} maxLength={4000} rows={3} span defaultValue={property.description} error={error("description")} onValueChange={clearError} />
      <OwnerTextField name="termsText" label={t("owner.pf.terms")} required maxLength={6000} rows={3} span defaultValue={property.termsText} error={error("termsText")} onValueChange={clearError} />
      <OwnerField name="termsVersion" label={t("owner.pf.termsVersion")} required maxLength={80} defaultValue={property.termsVersion} error={error("termsVersion")} onValueChange={clearError} />
      <OwnerTextField name="cancellationPolicy" label={t("owner.pf.cancelPolicy")} required maxLength={6000} rows={3} span defaultValue={property.cancellationPolicy} error={error("cancellationPolicy")} onValueChange={clearError} />
      <OwnerField name="cancellationPolicyVersion" label={t("owner.pf.cancelVersion")} required maxLength={80} defaultValue={property.cancellationPolicyVersion} error={error("cancellationPolicyVersion")} onValueChange={clearError} />
      <OwnerField name="cancellationDeadlineHours" label={t("owner.pf.deadline")} type="number" min={0} step={1} defaultValue={String(property.cancellationDeadlineHours)} error={error("cancellationDeadlineHours")} onValueChange={clearError} />
      <label className="flex items-center gap-2"><input type="checkbox" name="publicVisible" defaultChecked={property.publicVisible} /> {t("owner.pf.publish")}</label>
      <label className="flex items-center gap-2"><input type="checkbox" name="guestCancellationEnabled" defaultChecked={property.guestCancellationEnabled} /> {t("owner.pf.guestCancel")}</label>
      {property.paymentMethods.map((item) => <div key={item.method} className="rounded-xl bg-stone-50 p-3">
        <label className="flex items-center gap-2 font-bold"><input type="checkbox" name={`enabled-${item.method}`} defaultChecked={item.enabled}
          onChange={(event) => setEnabledMethods((current) => {
            const next = new Set(current);
            if (event.target.checked) next.add(item.method); else next.delete(item.method);
            return next;
          })} /> {methodLabel(item.method)}</label>
        <OwnerTextField name={`instructions-${item.method}`} label={t("owner.pf.instructions", { method: methodLabel(item.method) })}
          required={enabledMethods.has(item.method)} maxLength={2000} rows={2} defaultValue={item.instructions}
          error={error(`instructions-${item.method}`)} onValueChange={clearError} />
      </div>)}
      {error("paymentMethods") && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{error("paymentMethods")}</p>}
      {formError && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{formError}</p>}
      {notice && <p className="notice sm:col-span-2" role="status">{notice}</p>}
      <button className="button sm:col-span-2" disabled={saving || !canSubmit}>{saving ? t("owner.f.saving") : t("owner.pf.submit")}</button>
    </form>
    <aside className="card h-fit p-5"><h2 className="font-bold">{t("owner.pf.publishTitle")}</h2><p className="mt-2 text-sm text-stone-600">{t("owner.pf.publishHint")}</p><Link className="mt-4 inline-block text-sm text-emerald-800 underline" href={property.slug ? `/p/${property.slug}` : "/"}>{t("owner.pf.openPublic")}</Link></aside>
  </section>;
}

function mapPropertyError(message: string, values: ProfileFormValues, t: Translate): { fields: FieldErrors; message?: string } {
  const text = message.toLocaleLowerCase("ro-RO");
  if (text.includes("slug is already in use")) return { fields: { slug: t("owner.pf.err.slugTaken") } };
  if (text.includes("timezone is invalid")) return { fields: { timezone: t("owner.pf.err.timezone") } };
  if (text.includes("enabled payment methods require instructions")) {
    return { fields: Object.fromEntries(values.paymentMethods.filter((item) => item.enabled)
      .map((item) => [`instructions-${item.method}`, t("owner.pf.instructionsNeeded")] )) };
  }
  if (text.includes("at least one offline payment method")) {
    return { fields: {}, message: t("owner.pf.err.publishMethod") };
  }
  return { fields: {} };
}
