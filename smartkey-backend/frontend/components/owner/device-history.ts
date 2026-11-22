import { hasMessage, translate, type Locale } from "../../lib/i18n";
import type { HistoryKind } from "./KeyBoxPanel";
import type { Row } from "./owner-shared";

//the field names are the ones of the api: events and alerts share one shape, commands have their own
const eventFields = ["type", "occurredAt", "slotNumber", "detail"];
const commandFields = ["type", "slotNumber", "status", "createdAt", "ackedAt"];

export function historyFields(kind: HistoryKind) {
  return kind === "commands" ? commandFields : eventFields;
}

//an unknown code is shown as it comes from the api, so a new backend value never breaks the table
function label(prefix: string, code: unknown, locale: Locale) {
  const key = `${prefix}.${String(code ?? "")}`;
  return code && hasMessage(key) ? translate(locale, key) : code;
}

export function historyRows(rows: Row[], kind: HistoryKind, locale: Locale): Row[] {
  const typePrefix = kind === "commands" ? "owner.dv.cmd" : "owner.dv.evt";
  return rows.map((row) => ({
    ...row,
    id: row.id ?? row.eventId,
    type: label(typePrefix, row.type, locale),
    ...(kind === "commands" ? { status: label("owner.dv.cmdStatus", row.status, locale) } : {}),
  }));
}
