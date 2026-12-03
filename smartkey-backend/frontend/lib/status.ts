import { DEFAULT_LOCALE, hasMessage, translate, type Locale } from "./i18n";

export type StatusTone = "ok" | "warn" | "danger" | "info" | "neutral";
export type StatusKind = "reservation" | "payment" | "device" | "deposit" | "cleaning" | "maintenance" | "cabin" | "message";

//the same code can mean different things per area, so the tone is picked by kind first
const tones: Record<StatusKind, Record<string, StatusTone>> = {
  reservation: {
    PENDING: "warn", CONFIRMED: "info", CHECKED_IN: "ok", CHECKED_OUT: "neutral",
    CANCELLED: "neutral", REJECTED: "danger", OVERDUE: "danger", NO_SHOW: "neutral",
    //shown only in the portal, the reservation itself is still pending in the api
    PENDING_EXPIRED: "danger",
  },
  payment: { UNPAID: "danger", NOT_RECORDED: "danger", PENDING: "warn", PARTIAL: "warn", DEPOSIT_PAID: "info", PAID: "ok" },
  device: { ONLINE: "ok", OFFLINE: "neutral", DEGRADED: "warn", ALERT: "danger", TAMPER: "danger" },
  deposit: { PENDING: "warn", COLLECTED: "info", RETURNED: "ok", WITHHELD: "danger", PARTIALLY_WITHHELD: "warn" },
  cleaning: { TO_CLEAN: "warn", IN_PROGRESS: "info", CLEAN: "ok" },
  maintenance: { OPEN: "warn", IN_PROGRESS: "info", RESOLVED: "ok", CANCELLED: "neutral" },
  cabin: { FREE: "ok", OCCUPIED: "info", TO_CLEAN: "warn", OFFLINE: "neutral", ALERT: "danger" },
  message: { SCHEDULED: "info", PENDING: "warn", PROCESSING: "info", SENT: "ok", RETRYING: "warn", FAILED: "danger", CANCELLED: "neutral" },
};

//unknown codes stay neutral so a new backend status never breaks the page
export function statusTone(kind: StatusKind, status: string): StatusTone {
  return tones[kind][status] ?? "neutral";
}

//a pending request whose check-in has passed gets its own badge, the api status stays untouched
export function reservationDisplayStatus(status: string, checkIn: unknown, now: number = Date.now()) {
  return status === "PENDING" && typeof checkIn === "string" && Date.parse(checkIn) < now ? "PENDING_EXPIRED" : status;
}

//unknown codes are shown as they come from the api
export function statusLabel(status: string, locale: Locale = DEFAULT_LOCALE) {
  const key = `status.${status}`;
  return hasMessage(key) ? translate(locale, key) : status;
}
