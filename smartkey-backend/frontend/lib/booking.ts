import { DEFAULT_LOCALE, intlLocale, type Locale } from "./i18n";

export function validSearchDates(checkIn: string, checkOut: string, guests: number): boolean {
  return Boolean(checkIn && checkOut && checkOut > checkIn && Number.isInteger(guests) && guests > 0);
}

export function money(value: number, currency: string, locale: Locale = DEFAULT_LOCALE): string {
  return new Intl.NumberFormat(intlLocale(locale), { style: "currency", currency }).format(value);
}

//the portal amounts look like the public ones, a missing or unknown currency still keeps two decimals
export function amountText(value: number | string | null | undefined, currency: string | null | undefined, locale: Locale = DEFAULT_LOCALE): string {
  if (value == null || value === "") return "—";
  const amount = Number(value);
  if (!Number.isFinite(amount)) return String(value);
  try {
    if (currency) return money(amount, currency, locale);
  } catch {
    //an invalid currency code falls back to the plain number
  }
  const plain = new Intl.NumberFormat(intlLocale(locale), { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(amount);
  return currency ? `${plain} ${currency}` : plain;
}

//a stay range for people, 26–28 nov. 2026 instead of the iso dates
export function formatStayRange(checkIn: string, checkOut: string, locale: Locale = DEFAULT_LOCALE): string {
  const start = new Date(`${checkIn}T12:00:00Z`);
  const end = new Date(`${checkOut}T12:00:00Z`);
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime())) return `${checkIn} – ${checkOut}`;
  const format = new Intl.DateTimeFormat(intlLocale(locale), { day: "numeric", month: "short", year: "numeric", timeZone: "UTC" });
  return format.formatRange(start, end);
}

//whole nights between two calendar dates, 0 when the range is not usable yet
export function nightsBetween(checkIn: string, checkOut: string): number {
  if (!checkIn || !checkOut || checkOut <= checkIn) return 0;
  return Math.round((Date.parse(`${checkOut}T00:00:00Z`) - Date.parse(`${checkIn}T00:00:00Z`)) / 86_400_000);
}

export function localDateTimeToIso(date: string, time: string, timeZone: string): string {
  const [year, month, day] = date.split("-").map(Number);
  const [hour, minute] = time.split(":").map(Number);
  const desired = Date.UTC(year, month - 1, day, hour, minute);
  let result = desired;
  for (let attempt = 0; attempt < 3; attempt += 1) {
    const parts = new Intl.DateTimeFormat("en-CA", {
      timeZone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    }).formatToParts(new Date(result));
    const values = Object.fromEntries(parts.map((part) => [part.type, part.value]));
    const observed = Date.UTC(Number(values.year), Number(values.month) - 1, Number(values.day), Number(values.hour), Number(values.minute));
    result += desired - observed;
  }
  return new Date(result).toISOString();
}

export function formatStayDate(value: string, timeZone: string, locale: Locale = DEFAULT_LOCALE): string {
  return new Intl.DateTimeFormat(intlLocale(locale), { dateStyle: "medium", timeZone }).format(new Date(value));
}

//date and time down to the minute, the seconds only make the tables harder to read
export function formatDateTime(value: string, locale: Locale = DEFAULT_LOCALE): string {
  return new Intl.DateTimeFormat(intlLocale(locale), { year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit" }).format(new Date(value));
}
