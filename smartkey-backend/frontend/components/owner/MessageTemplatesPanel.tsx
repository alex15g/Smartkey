"use client";

import { FormEvent, useState } from "react";
import { DEFAULT_LOCALE, translate, type Locale, type MessageKey } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { OwnerField, OwnerTextField } from "./OwnerField";

export type MessageTemplate = {
  id: string | null; type: string; subjectTemplate: string; bodyTemplate: string;
  enabled: boolean; customizable: boolean; updatedAt?: string | null;
};
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

const typeLabelKeys = [
  "D2_CONFIRMATION", "D2A_REQUEST_RECEIVED", "D3_ARRIVAL_INSTRUCTIONS", "D4_ACCESS_CODES", "D4A_DEPARTURE_PIN",
  "D5_DEPARTURE_REMINDER", "D6_POST_STAY_REVIEW", "D7_CANCELLATION", "D7_RESERVATION_CHANGED", "D7_PAYMENT_REMINDER", "D7_STAY_TIME_DECISION",
];

//an unknown type keeps its code
function typeLabel(type: string, locale: Locale) {
  return typeLabelKeys.includes(type) ? translate(locale, `owner.mtp.type.${type}` as MessageKey) : type;
}

//must match the backend allowlist in MessageTemplateRenderer
export const templateVariables: [string, string][] = [
  ["guestName", "numele oaspetelui"], ["guestEmail", "emailul oaspetelui"], ["cabinName", "numele cabanei"],
  ["checkIn", "data sosirii"], ["checkOut", "data plecării"], ["guestCount", "numărul de oaspeți"],
  ["arrivalCode", "codul de sosire"], ["departureCode", "codul de plecare"],
  ["checkInInstructions", "instrucțiunile de sosire"], ["checkOutInstructions", "instrucțiunile de plecare"],
  ["reservationLink", "linkul rezervării"],
];

const totalPriceVariable: [string, string] = ["totalPrice", "prețul total"];
const amountDueVariable: [string, string] = ["amountDue", "suma de plătit"];
const dueDateVariable: [string, string] = ["dueDate", "data scadenței"];
const departurePinVariables: [string, string][] = [
  ["departureFrom", "începutul valabilității PIN-ului de plecare"], ["departureUntil", "sfârșitul valabilității PIN-ului de plecare"],
];
const stayTimeVariables: [string, string][] = [
  ["requestKind", "tipul cererii"], ["requestedTime", "ora cerută"], ["decision", "decizia proprietarului"],
];

//the payment variables exist only for the D7 types, a cancelled reservation has no guest link
export function variablesFor(type: string): [string, string][] {
  if (type === "D7_CANCELLATION") return templateVariables.filter(([name]) => name !== "reservationLink");
  if (type === "D7_RESERVATION_CHANGED") return [...templateVariables, totalPriceVariable];
  if (type === "D7_PAYMENT_REMINDER") return [...templateVariables, totalPriceVariable, amountDueVariable, dueDateVariable];
  if (type === "D7_STAY_TIME_DECISION") return [...templateVariables, ...stayTimeVariables];
  //the arrival pin is no longer valid when the departure pin is reissued
  if (type === "D4A_DEPARTURE_PIN") return [...templateVariables.filter(([name]) => name !== "arrivalCode"), ...departurePinVariables];
  return templateVariables;
}

type Preview = { subject: string; bodyHtml: string };

//the preview renders sample values on the server, nothing is saved or sent
function usePreview(request: Request, type: string) {
  const locale = useLocale();
  const [preview, setPreview] = useState<Preview | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function run(subjectTemplate: string, bodyTemplate: string) {
    setBusy(true); setError("");
    try {
      setPreview(await request<Preview>("message-templates/preview", {
        method: "POST", body: JSON.stringify({ type, subjectTemplate, bodyTemplate }),
      }));
    } catch (e) { setPreview(null); setError(templateErrorText(e, locale)); }
    finally { setBusy(false); }
  }

  return { preview, error, busy, run };
}

function PreviewResult({ preview, error }: { preview: Preview | null; error: string }) {
  const t = useT();
  return <>
    {error && <p className="mt-2 text-sm text-red-700" role="alert">{error}</p>}
    {preview && <div className="mt-3 rounded-lg border border-stone-200 p-3" aria-label={t("owner.mtp.previewAria")}>
      <p className="text-sm font-semibold">{t("owner.mtp.subjectLine", { subject: preview.subject })}</p>
      <iframe title={t("owner.mtp.previewFrame")} sandbox="" srcDoc={preview.bodyHtml}
        className="mt-2 h-48 w-full rounded border border-stone-200 bg-white" />
      <p className="mt-1 text-xs text-stone-500">{t("owner.mtp.previewNote")}</p>
    </div>}
  </>;
}

const requiredVariables: Record<string, string[]> = {
  D3_ARRIVAL_INSTRUCTIONS: ["checkInInstructions"],
  D4_ACCESS_CODES: ["arrivalCode", "departureCode", "checkInInstructions"],
  D4A_DEPARTURE_PIN: ["departureCode"],
  D5_DEPARTURE_REMINDER: ["checkOutInstructions"],
};

function variableTag(name: string) {
  return `{{${name}}}`;
}

//the backend answers in english, so the message is chosen from its text and the http status
export function templateErrorText(error: unknown, locale: Locale = DEFAULT_LOCALE) {
  const status = (error as { status?: number } | null)?.status;
  const detail = error instanceof Error ? error.message : "";
  const say = (key: MessageKey, vars?: Record<string, string>) => translate(locale, key, vars);
  if (status === 409) return say("owner.mtp.e.exists");
  if (status === 404) return say("owner.mtp.e.notFound");
  if (status === 400) {
    const variable = /unsupported template variable: (\w+)/.exec(detail);
    if (variable) return say("owner.mtp.e.variable", { tag: variableTag(variable[1]) });
    if (detail.includes("malformed template variable")) return say("owner.mtp.e.malformed");
    if (detail.includes("subject template is invalid")) return say("owner.mtp.e.subject");
    if (detail.includes("body template is invalid")) return say("owner.mtp.e.body");
    if (detail.includes("must include")) return say("owner.mtp.e.required");
    if (detail.includes("unsupported HTML element")) return say("owner.mtp.e.element");
    if (detail.includes("only the reservation link")) return say("owner.mtp.e.link");
    if (detail.includes("HTML attributes")) return say("owner.mtp.e.attributes");
    if (detail.includes("HTML")) return say("owner.mtp.e.html");
    return say("owner.mtp.e.invalid");
  }
  return say("owner.mtp.e.saveFailed");
}

export function MessageTemplatesPanel({ templates, request, onTemplatesChange }: {
  templates: MessageTemplate[]; request: Request; onTemplatesChange: (templates: MessageTemplate[]) => void;
}) {
  const t = useT();
  const [editing, setEditing] = useState<string | null>(null);

  async function reload() {
    onTemplatesChange(await request<MessageTemplate[]>("message-templates"));
  }

  return <div className="mt-5" aria-label={t("owner.mtp.panelAria")}>
    <h3 className="font-bold">{t("owner.mtp.title")}</h3>
    {templates.length === 0 && <p className="notice mt-3 text-sm">{t("owner.mtp.defaultsHere")}</p>}
    {templates.map((template) => <TemplateCard key={template.type} template={template} request={request}
      editing={editing === template.type} onEdit={(open) => setEditing(open ? template.type : null)} onSaved={reload} />)}
  </div>;
}

function TemplateCard({ template, request, editing, onEdit, onSaved }: {
  template: MessageTemplate; request: Request; editing: boolean;
  onEdit: (open: boolean) => void; onSaved: () => Promise<void>;
}) {
  const t = useT();
  const locale = useLocale();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const savedPreview = usePreview(request, template.type);
  const label = typeLabel(template.type, locale);

  async function toggle() {
    setBusy(true); setError("");
    try {
      await request(`message-templates/${template.id}/enabled`, { method: "PATCH", body: JSON.stringify({ enabled: !template.enabled }) });
      await onSaved();
    } catch (e) { setError(templateErrorText(e, locale)); }
    finally { setBusy(false); }
  }

  return <section className="mt-3 rounded-xl border border-stone-200 p-4" aria-label={label}>
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h4 className="font-bold">{label}</h4>
      <span className="text-sm text-stone-500" data-testid={`template-status-${template.type}`}>
        {template.customizable ? (template.enabled ? t("owner.mtp.customEnabled") : t("owner.mtp.customDisabled")) : t("owner.mtp.default")}
      </span>
    </div>
    <p className="mt-1 text-sm">{t("owner.mtp.subjectLine", { subject: template.subjectTemplate })}</p>
    {error && !editing && <p className="mt-2 text-sm text-red-700" role="alert">{error}</p>}
    {!editing && <div className="mt-2 flex flex-wrap gap-2">
      <button className="button button-secondary" onClick={() => onEdit(true)}>{t("owner.c.edit")}</button>
      <button className="button button-secondary" disabled={savedPreview.busy}
        onClick={() => void savedPreview.run(template.subjectTemplate, template.bodyTemplate)}>{t("owner.mtp.preview")}</button>
      {template.customizable && <button className="button button-secondary" disabled={busy} onClick={() => void toggle()}>
        {template.enabled ? t("owner.mtp.disable") : t("owner.mtp.enable")}
      </button>}
    </div>}
    {!editing && <PreviewResult preview={savedPreview.preview} error={savedPreview.error} />}
    {!template.customizable && !editing && <p className="mt-2 text-xs text-stone-500">{t("owner.mtp.saveFirst")}</p>}
    {template.customizable && !template.enabled && <p className="mt-2 text-xs text-stone-500">{t("owner.mtp.disabledNote")}</p>}
    {editing && <TemplateForm key={`${template.type}-${template.updatedAt ?? "default"}`} template={template}
      request={request} onClose={() => onEdit(false)} onSaved={onSaved} />}
  </section>;
}

function TemplateForm({ template, request, onClose, onSaved }: {
  template: MessageTemplate; request: Request; onClose: () => void; onSaved: () => Promise<void>;
}) {
  const t = useT();
  const locale = useLocale();
  const [subject, setSubject] = useState(template.subjectTemplate);
  const [body, setBody] = useState(template.bodyTemplate);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const required = requiredVariables[template.type] ?? [];
  const draftPreview = usePreview(request, template.type);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    //cheap checks before the request, the backend stays the source of truth
    if (!subject.trim()) { setError(t("owner.mtp.subjectEmpty")); return; }
    if (!body.trim()) { setError(t("owner.mtp.bodyEmpty")); return; }
    setBusy(true); setError("");
    const payload = { type: template.type, subjectTemplate: subject.trim(), bodyTemplate: body.trim() };
    try {
      if (template.id) await request(`message-templates/${template.id}`, { method: "PUT", body: JSON.stringify(payload) });
      else await request("message-templates", { method: "POST", body: JSON.stringify(payload) });
      await onSaved();
      onClose();
    } catch (e) { setError(templateErrorText(e, locale)); }
    finally { setBusy(false); }
  }

  return <form className="mt-3 grid gap-3" noValidate onSubmit={save} aria-label={t("owner.cf.edit", { name: typeLabel(template.type, locale) })}>
    <OwnerField name={`subject-${template.type}`} label={t("owner.mtp.subject")} maxLength={255} value={subject} onChange={(e) => setSubject(e.target.value)} />
    <OwnerTextField name={`body-${template.type}`} label={t("owner.mtp.body")} rows={8} maxLength={20000} value={body}
      hint={t("owner.mtp.bodyHint")}
      onChange={(e) => setBody(e.target.value)} />
    <div className="text-sm">
      <p className="font-semibold">{t("owner.mtp.allowedVars")}</p>
      <ul className="mt-1 flex flex-wrap gap-2" aria-label={t("owner.mtp.allowedVars")}>
        {variablesFor(template.type).map(([name, description]) => <li key={name} className="rounded bg-stone-100 px-2 py-1" title={locale === "ro" ? description : t(`owner.mtp.var.${name}` as MessageKey)}>
          <code>{variableTag(name)}</code>
        </li>)}
      </ul>
      {required.length > 0 && <p className="mt-2 text-stone-600">{t("owner.mtp.requiredInBody", { list: required.map(variableTag).join(", ") })}</p>}
    </div>
    {error && <p className="text-sm text-red-700" role="alert">{error}</p>}
    <PreviewResult preview={draftPreview.preview} error={draftPreview.error} />
    <div className="flex gap-2">
      <button className="button" disabled={busy}>{t("owner.c.save")}</button>
      <button type="button" className="button button-secondary" disabled={draftPreview.busy}
        onClick={() => void draftPreview.run(subject.trim(), body.trim())}>{t("owner.mtp.preview")}</button>
      <button type="button" className="button button-secondary" onClick={onClose}>{t("owner.rt.discard")}</button>
    </div>
  </form>;
}
