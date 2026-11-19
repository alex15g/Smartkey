"use client";

import { FormEvent, useState } from "react";
import { OwnerField, OwnerTextField } from "./OwnerField";

export type MessageTemplate = {
  id: string | null; type: string; subjectTemplate: string; bodyTemplate: string;
  enabled: boolean; customizable: boolean; updatedAt?: string | null;
};
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

const typeLabels: Record<string, string> = {
  D2_CONFIRMATION: "D2 · Confirmare rezervare",
  D2A_REQUEST_RECEIVED: "D2A · Cerere de rezervare primită",
  D3_ARRIVAL_INSTRUCTIONS: "D3 · Instrucțiuni de sosire",
  D4_ACCESS_CODES: "D4 · Coduri de acces",
  D5_DEPARTURE_REMINDER: "D5 · Reminder de plecare",
  D6_POST_STAY_REVIEW: "D6 · Mesaj după sejur",
};

//must match the backend allowlist in MessageTemplateRenderer
export const templateVariables: [string, string][] = [
  ["guestName", "numele oaspetelui"], ["guestEmail", "emailul oaspetelui"], ["cabinName", "numele cabanei"],
  ["checkIn", "data sosirii"], ["checkOut", "data plecării"], ["guestCount", "numărul de oaspeți"],
  ["arrivalCode", "codul de sosire"], ["departureCode", "codul de plecare"],
  ["checkInInstructions", "instrucțiunile de sosire"], ["checkOutInstructions", "instrucțiunile de plecare"],
  ["reservationLink", "linkul rezervării"],
];

const requiredVariables: Record<string, string[]> = {
  D3_ARRIVAL_INSTRUCTIONS: ["checkInInstructions"],
  D4_ACCESS_CODES: ["arrivalCode", "departureCode", "checkInInstructions"],
  D5_DEPARTURE_REMINDER: ["checkOutInstructions"],
};

function variableTag(name: string) {
  return `{{${name}}}`;
}

//the backend answers in english, so the message is chosen from its text and the http status
export function templateErrorText(error: unknown) {
  const status = (error as { status?: number } | null)?.status;
  const detail = error instanceof Error ? error.message : "";
  if (status === 409) return "Există deja un șablon pentru acest tip. Reîncarcă lista.";
  if (status === 404) return "Șablonul nu a fost găsit.";
  if (status === 400) {
    const variable = /unsupported template variable: (\w+)/.exec(detail);
    if (variable) return `Variabila ${variableTag(variable[1])} nu este permisă.`;
    if (detail.includes("malformed template variable")) return "O variabilă este scrisă incorect. Verifică acoladele.";
    if (detail.includes("subject template is invalid")) return "Subiectul este gol, prea lung sau conține rând nou.";
    if (detail.includes("body template is invalid")) return "Corpul mesajului este gol sau prea lung.";
    if (detail.includes("must include")) return "Șablonul nu conține variabilele obligatorii pentru acest tip de mesaj.";
    if (detail.includes("unsupported HTML element")) return "Șablonul conține o etichetă HTML nepermisă.";
    if (detail.includes("only the reservation link")) return "Linkul poate folosi doar variabila {{reservationLink}}.";
    if (detail.includes("HTML attributes")) return "Atributele HTML nu sunt permise.";
    if (detail.includes("HTML")) return "HTML-ul din șablon este neînchis sau incorect.";
    return "Datele introduse nu sunt valide.";
  }
  return "Salvarea nu a reușit.";
}

export function MessageTemplatesPanel({ templates, request, onTemplatesChange }: {
  templates: MessageTemplate[]; request: Request; onTemplatesChange: (templates: MessageTemplate[]) => void;
}) {
  const [editing, setEditing] = useState<string | null>(null);

  async function reload() {
    onTemplatesChange(await request<MessageTemplate[]>("message-templates"));
  }

  return <div className="mt-5" aria-label="Șabloane de mesaje">
    <h3 className="font-bold">Șabloane</h3>
    {templates.length === 0 && <p className="notice mt-3 text-sm">Șabloanele implicite vor apărea aici.</p>}
    {templates.map((template) => <TemplateCard key={template.type} template={template} request={request}
      editing={editing === template.type} onEdit={(open) => setEditing(open ? template.type : null)} onSaved={reload} />)}
  </div>;
}

function TemplateCard({ template, request, editing, onEdit, onSaved }: {
  template: MessageTemplate; request: Request; editing: boolean;
  onEdit: (open: boolean) => void; onSaved: () => Promise<void>;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const label = typeLabels[template.type] ?? template.type;

  async function toggle() {
    setBusy(true); setError("");
    try {
      await request(`message-templates/${template.id}/enabled`, { method: "PATCH", body: JSON.stringify({ enabled: !template.enabled }) });
      await onSaved();
    } catch (e) { setError(templateErrorText(e)); }
    finally { setBusy(false); }
  }

  return <section className="mt-3 rounded-xl border border-stone-200 p-4" aria-label={label}>
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h4 className="font-bold">{label}</h4>
      <span className="text-sm text-stone-500" data-testid={`template-status-${template.type}`}>
        {template.customizable ? (template.enabled ? "Personalizat · Activat" : "Personalizat · Dezactivat") : "Implicit"}
      </span>
    </div>
    <p className="mt-1 text-sm">Subiect: {template.subjectTemplate}</p>
    {error && !editing && <p className="mt-2 text-sm text-red-700" role="alert">{error}</p>}
    {!editing && <div className="mt-2 flex flex-wrap gap-2">
      <button className="button button-secondary" onClick={() => onEdit(true)}>Editează</button>
      {template.customizable && <button className="button button-secondary" disabled={busy} onClick={() => void toggle()}>
        {template.enabled ? "Dezactivează" : "Activează"}
      </button>}
    </div>}
    {!template.customizable && !editing && <p className="mt-2 text-xs text-stone-500">Salvează o dată o variantă proprie pentru a putea dezactiva șablonul.</p>}
    {template.customizable && !template.enabled && <p className="mt-2 text-xs text-stone-500">Șablonul este dezactivat: la trimitere se folosește șablonul implicit.</p>}
    {editing && <TemplateForm key={`${template.type}-${template.updatedAt ?? "default"}`} template={template}
      request={request} onClose={() => onEdit(false)} onSaved={onSaved} />}
  </section>;
}

function TemplateForm({ template, request, onClose, onSaved }: {
  template: MessageTemplate; request: Request; onClose: () => void; onSaved: () => Promise<void>;
}) {
  const [subject, setSubject] = useState(template.subjectTemplate);
  const [body, setBody] = useState(template.bodyTemplate);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const required = requiredVariables[template.type] ?? [];

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    //cheap checks before the request, the backend stays the source of truth
    if (!subject.trim()) { setError("Subiectul nu poate fi gol."); return; }
    if (!body.trim()) { setError("Corpul mesajului nu poate fi gol."); return; }
    setBusy(true); setError("");
    const payload = { type: template.type, subjectTemplate: subject.trim(), bodyTemplate: body.trim() };
    try {
      if (template.id) await request(`message-templates/${template.id}`, { method: "PUT", body: JSON.stringify(payload) });
      else await request("message-templates", { method: "POST", body: JSON.stringify(payload) });
      await onSaved();
      onClose();
    } catch (e) { setError(templateErrorText(e)); }
    finally { setBusy(false); }
  }

  return <form className="mt-3 grid gap-3" noValidate onSubmit={save} aria-label={`Editează ${typeLabels[template.type] ?? template.type}`}>
    <OwnerField name={`subject-${template.type}`} label="Subiect" maxLength={255} value={subject} onChange={(e) => setSubject(e.target.value)} />
    <OwnerTextField name={`body-${template.type}`} label="Corp mesaj" rows={8} maxLength={20000} value={body}
      hint="Etichete HTML permise: p, br, strong, b, em, i, ul, ol, li și a (doar cu href=&quot;{{reservationLink}}&quot;)."
      onChange={(e) => setBody(e.target.value)} />
    <div className="text-sm">
      <p className="font-semibold">Variabile permise</p>
      <ul className="mt-1 flex flex-wrap gap-2" aria-label="Variabile permise">
        {templateVariables.map(([name, description]) => <li key={name} className="rounded bg-stone-100 px-2 py-1" title={description}>
          <code>{variableTag(name)}</code>
        </li>)}
      </ul>
      {required.length > 0 && <p className="mt-2 text-stone-600">Obligatoriu în corp: {required.map(variableTag).join(", ")}</p>}
    </div>
    {error && <p className="text-sm text-red-700" role="alert">{error}</p>}
    <div className="flex gap-2">
      <button className="button" disabled={busy}>Salvează</button>
      <button type="button" className="button button-secondary" onClick={onClose}>Renunță</button>
    </div>
  </form>;
}
