"use client";

import { useLocale } from "@/lib/i18n/context";
import { statusLabel, statusTone, type StatusKind } from "@/lib/status";

//label overrides the default text when a page has its own wording for the same status
export function StatusBadge({ kind, status, label }: { kind: StatusKind; status: string; label?: string }) {
  const locale = useLocale();
  return <span className={`badge badge-${statusTone(kind, status)}`} data-status={status}>{label ?? statusLabel(status, locale)}</span>;
}
