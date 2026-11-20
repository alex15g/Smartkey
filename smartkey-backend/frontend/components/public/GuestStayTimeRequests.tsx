"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { requestGuestStayTime } from "@/lib/api/client";
import type { GuestStayTimeRequest } from "@/lib/api/types";
import { DEFAULT_LOCALE, intlLocale, translate, type Locale } from "@/lib/i18n";
import { useLocale, useT } from "@/lib/i18n/context";
import { hourOptions } from "@/lib/time-options";

const kinds = ["EARLY_CHECK_IN", "LATE_CHECK_OUT"] as const;

//backend messages for the stay time rules, shown in the chosen language
export function stayTimeErrorMessage(message: string, locale: Locale = DEFAULT_LOCALE) {
  if (message.includes("too far")) return translate(locale, "stay.err.tooFar");
  if (message.includes("before the standard check-in")) return translate(locale, "stay.err.beforeStandard");
  if (message.includes("after the standard check-out")) return translate(locale, "stay.err.afterStandard");
  if (message.includes("already waiting")) return translate(locale, "stay.err.pending");
  if (message.includes("not possible")) return translate(locale, "stay.err.notPossible");
  return message;
}

export function GuestStayTimeRequests({ token, timezone, earlyAllowed, lateAllowed, requests }: {
  token: string; timezone: string; earlyAllowed: boolean; lateAllowed: boolean; requests: GuestStayTimeRequest[];
}) {
  const router = useRouter();
  const t = useT();
  const locale = useLocale();
  const allowedKinds = kinds.filter((kind) => (kind === "EARLY_CHECK_IN" ? earlyAllowed : lateAllowed));
  const [kind, setKind] = useState<string>("");
  const [time, setTime] = useState("");
  const [note, setNote] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [sent, setSent] = useState(false);
  const selectedKind = allowedKinds.find((item) => item === kind) ?? allowedKinds[0];

  function formatTime(value: string) {
    return new Intl.DateTimeFormat(intlLocale(locale), { dateStyle: "medium", timeStyle: "short", timeZone: timezone }).format(new Date(value));
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    setLoading(true); setError(""); setSent(false);
    try {
      await requestGuestStayTime(token, { kind: selectedKind, time, note: note.trim() || undefined });
      setSent(true); setTime(""); setNote("");
      router.refresh();
    } catch (caught) {
      setError(caught instanceof Error ? stayTimeErrorMessage(caught.message, locale) : t("stay.failed"));
    } finally { setLoading(false); }
  }

  if (!allowedKinds.length && !requests.length) return null;
  return <div className="mt-6 border-t border-stone-200 pt-5">
    <h3 className="font-bold">{t("stay.title")}</h3>
    {requests.length > 0 && <ul className="mt-3 grid gap-2 text-sm">
      {requests.map((item, index) => <li key={`${item.kind}-${item.requestedAt}-${index}`} className="rounded-lg bg-stone-50 p-3">
        <strong>{t(`stay.kind.${item.kind}`)}</strong> · {formatTime(item.requestedAt)} · {t(`stay.status.${item.status}`)}
        {item.decisionReason && <span className="block text-stone-600">{t("stay.reason", { text: item.decisionReason })}</span>}
      </li>)}
    </ul>}
    {allowedKinds.length > 0 && <form className="mt-4 grid gap-3 sm:grid-cols-2" onSubmit={submit}>
      <label className="field"><span>{t("stay.type")}</span>
        <select value={selectedKind} onChange={(event) => setKind(event.target.value)}>
          {allowedKinds.map((item) => <option key={item} value={item}>{t(`stay.kind.${item}`)}</option>)}
        </select></label>
      <label className="field"><span>{t("stay.time")}</span>
        <select value={time} onChange={(event) => setTime(event.target.value)} required>
          <option value="">—</option>
          {hourOptions(time).map((hour) => <option key={hour} value={hour}>{hour}</option>)}
        </select></label>
      <label className="field sm:col-span-2"><span>{t("stay.note")}</span>
        <textarea value={note} maxLength={500} onChange={(event) => setNote(event.target.value)} /></label>
      <p className="text-xs text-stone-500 sm:col-span-2">{t("stay.help", { timezone })}</p>
      <button className="button button-secondary sm:col-span-2" disabled={loading}>{loading ? t("stay.submitting") : t("stay.submit")}</button>
    </form>}
    {sent && <p role="status" className="notice mt-3">{t("stay.sent")}</p>}
    {error && <p role="alert" className="error mt-3">{error}</p>}
  </div>;
}
