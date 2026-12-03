import { hasMessage, translate, type Locale } from "../../lib/i18n";
import { statusLabel } from "../../lib/status";
import type { HistoryKind } from "./KeyBoxPanel";
import type { Row } from "./owner-shared";

//the field names are the ones of the api: events and alerts share one shape, commands have their own
const eventFields = ["type", "occurredAt", "late", "slotNumber", "detail"];
const commandFields = ["type", "slotNumber", "status", "createdAt", "ackedAt"];

export function historyFields(kind: HistoryKind) {
  return kind === "commands" ? commandFields : eventFields;
}

//an unknown code is shown as it comes from the api, so a new backend value never breaks the table
function label(prefix: string, code: unknown, locale: Locale) {
  const key = `${prefix}.${String(code ?? "")}`;
  return code && hasMessage(key) ? translate(locale, key) : code;
}

const MODES = ["ONLINE", "DEGRADED"];

//the detail of an event says more than its raw code: the mode switch and the offline door alert get a sentence
function eventDetail(row: Row, locale: Locale) {
  const detail = row.detail;
  if (row.type === "MODE_CHANGED" && MODES.includes(String(detail))) {
    const to = statusLabel(String(detail), locale);
    return MODES.includes(String(row.previousMode)) ? translate(locale, "owner.dv.modeFrom", { from: statusLabel(String(row.previousMode), locale), to }) : to;
  }
  const key = `owner.dv.detail.${String(row.type)}.${String(detail)}`;
  return hasMessage(key) ? translate(locale, key) : detail;
}

export function historyRows(rows: Row[], kind: HistoryKind, locale: Locale): Row[] {
  const typePrefix = kind === "commands" ? "owner.dv.cmd" : "owner.dv.evt";
  return rows.map((row) => ({
    ...row,
    id: row.id ?? row.eventId,
    type: label(typePrefix, row.type, locale),
    ...(kind === "commands" ? {} : { late: row.late === true ? translate(locale, "owner.dv.late") : null, detail: eventDetail(row, locale) }),
    ...(kind === "commands" ? { status: label("owner.dv.cmdStatus", row.status, locale) } : {}),
  }));
}
