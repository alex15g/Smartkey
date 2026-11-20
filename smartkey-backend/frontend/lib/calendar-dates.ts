import { DEFAULT_LOCALE, intlLocale, type Locale } from "./i18n";

export type CalendarRange = { from: string; to: string };

export function isValidCalendarDate(value: string) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const [year, month, day] = value.split("-").map(Number);
  const check = new Date(Date.UTC(year, month - 1, day));
  return check.getUTCFullYear() === year && check.getUTCMonth() === month - 1 && check.getUTCDate() === day;
}

export function isValidCalendarRange(from: string, to: string) {
  return isValidCalendarDate(from) && isValidCalendarDate(to) && from <= to;
}

export function addCalendarDays(date: string, amount: number) {
  if (!isValidCalendarDate(date)) throw new RangeError("invalid calendar date");
  const [year, month, day] = date.split("-").map(Number);
  return new Date(Date.UTC(year, month - 1, day + amount)).toISOString().slice(0, 10);
}

export function propertyInstant(date: string, time: string, timezone: string) {
  if (!isValidCalendarDate(date) || !/^\d{2}:\d{2}(:\d{2})?$/.test(time)) {
    throw new RangeError("invalid property date or time");
  }
  const [year, month, day] = date.split("-").map(Number);
  const [hour, minute, second = 0] = time.split(":").map(Number);
  if (hour > 23 || minute > 59 || second > 59) throw new RangeError("invalid property time");

  const desiredUtc = Date.UTC(year, month - 1, day, hour, minute, second);
  let instant = desiredUtc;
  const formatter = new Intl.DateTimeFormat("en-CA", {
    timeZone: timezone, year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23",
  });
  for (let attempt = 0; attempt < 3; attempt += 1) {
    const parts = Object.fromEntries(formatter.formatToParts(new Date(instant)).map((part) => [part.type, part.value]));
    const representedUtc = Date.UTC(Number(parts.year), Number(parts.month) - 1, Number(parts.day),
      Number(parts.hour), Number(parts.minute), Number(parts.second));
    instant += desiredUtc - representedUtc;
  }
  return new Date(instant).toISOString();
}

export function calendarRangeInstants(from: string, to: string, timezone: string): CalendarRange | null {
  if (!isValidCalendarRange(from, to)) return null;
  return {
    from: propertyInstant(from, "00:00:00", timezone),
    to: propertyInstant(addCalendarDays(to, 1), "00:00:00", timezone),
  };
}

export function propertyStayInstants(checkIn: string, checkOut: string, checkInTime: string,
                                     checkOutTime: string, timezone: string) {
  if (!isValidCalendarDate(checkIn) || !isValidCalendarDate(checkOut) || checkOut <= checkIn) return null;
  return {
    checkIn: propertyInstant(checkIn, checkInTime, timezone),
    checkOut: propertyInstant(checkOut, checkOutTime, timezone),
  };
}

export function calendarRangeQuery(from: string, to: string, timezone: string,
                                   extra: Record<string, string> = {}) {
  const range = calendarRangeInstants(from, to, timezone);
  if (!range) return null;
  return new URLSearchParams({ ...extra, from: range.from, to: range.to }).toString();
}

export function dateInTimezone(instant: string, timezone: string) {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: timezone, year: "numeric", month: "2-digit", day: "2-digit",
  }).formatToParts(new Date(instant));
  const values = Object.fromEntries(parts.map((part) => [part.type, part.value]));
  return `${values.year}-${values.month}-${values.day}`;
}

export function formatInstantInTimezone(instant: string, timezone: string, locale: Locale = DEFAULT_LOCALE) {
  return new Intl.DateTimeFormat(intlLocale(locale), {
    timeZone: timezone, day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit",
  }).format(new Date(instant));
}

export function formatCalendarDate(date: string, locale: Locale = DEFAULT_LOCALE) {
  return new Date(`${date}T12:00:00Z`).toLocaleDateString(intlLocale(locale), {
    timeZone: "UTC", weekday: "short", day: "2-digit", month: "2-digit",
  });
}
