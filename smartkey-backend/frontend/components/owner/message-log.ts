import { hasMessage, translate, type Locale } from "../../lib/i18n";
import type { Row } from "./owner-shared";

//the template code (d2a, d7) helps when editing templates, the log only needs the plain name
export function messageTypeLabel(type: string, locale: Locale) {
  const key = `owner.mtp.type.${type}`;
  return hasMessage(key) ? translate(locale, key).replace(/^[A-Z0-9]+ · /, "") : type;
}

//known reasons get a sentence, an unknown code is still shown so it can be reported
export function messageErrorLabel(code: string, locale: Locale) {
  const key = `owner.msg.err.${code}`;
  return hasMessage(key) ? translate(locale, key) : translate(locale, "owner.msg.err.other", { code });
}

export function messageLogRows(rows: Row[], locale: Locale): Row[] {
  return rows.map((row) => ({
    ...row,
    type: messageTypeLabel(String(row.type ?? ""), locale),
    lastError: row.lastError ? messageErrorLabel(String(row.lastError), locale) : row.lastError,
  }));
}
