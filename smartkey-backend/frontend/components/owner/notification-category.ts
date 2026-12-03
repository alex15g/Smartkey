import { hasMessage, translate, type Locale } from "../../lib/i18n";
import type { StatusTone } from "../../lib/status";

const tones: Record<string, StatusTone> = {
  RESERVATION_CHECKED_IN: "ok", RESERVATION_CHECKED_OUT: "neutral", RESERVATION_NO_SHOW: "warn",
  RESERVATION_REQUEST: "info", RESERVATION_INSTANT_CONFIRMED: "info", GUEST_CANCELLATION: "warn", STAY_TIME_REQUEST: "info",
  GUEST_MESSAGE_FAILED: "warn", CABIN_CLEAN: "ok", INCIDENT_REPORTED: "warn", PAYMENT_OVERDUE: "warn", ACCESS_CODES_MISSING: "danger",
  ICAL_CONFLICT: "danger", ICAL_DATES_CHANGED: "warn", ICAL_REMOVED: "warn", DEVICE_POWER_RESTORED: "ok",
};

//the other device_* categories are alerts raised by the box, so they stand out
export function notificationTone(category: string): StatusTone {
  return tones[category] ?? (category.startsWith("DEVICE_") ? "danger" : "neutral");
}

//a device_* category reuses the label of its device event, an unknown code is shown as the api sends it
export function notificationLabel(category: string, locale: Locale) {
  const own = `owner.nt.cat.${category}`;
  if (hasMessage(own)) return translate(locale, own);
  const event = `owner.dv.evt.${category.replace(/^DEVICE_/, "")}`;
  return category.startsWith("DEVICE_") && hasMessage(event) ? translate(locale, event) : category;
}
