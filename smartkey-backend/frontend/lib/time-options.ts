//curated choices for the time zone and the time of day, shared by the owner and the public forms

export const DEFAULT_TIMEZONE = "Europe/Bucharest";

export const TIMEZONES = [
  "Europe/Bucharest", "Europe/Chisinau", "Europe/Sofia", "Europe/Athens", "Europe/Helsinki", "Europe/Kyiv",
  "Europe/Istanbul", "Europe/Budapest", "Europe/Vienna", "Europe/Berlin", "Europe/Paris", "Europe/Rome",
  "Europe/Madrid", "Europe/Amsterdam", "Europe/Brussels", "Europe/Zurich", "Europe/Prague", "Europe/Warsaw",
  "Europe/London", "Europe/Dublin", "Europe/Lisbon", "UTC",
] as const;

//00:00 to 23:00, the property and the guest forms work with whole hours only
export const WHOLE_HOURS: readonly string[] = Array.from({ length: 24 }, (_, hour) => `${String(hour).padStart(2, "0")}:00`);

//api times can come as 15:00:00, the forms use hours and minutes
export function shortTime(value: string | null | undefined) {
  return (value ?? "").slice(0, 5);
}

//an already saved value that is not in the list stays selectable until the user picks another one
export function withCurrent(options: readonly string[], current: string | null | undefined) {
  const value = current ?? "";
  return value && !options.includes(value) ? [value, ...options] : [...options];
}

export function hourOptions(current?: string | null) {
  const value = shortTime(current);
  return withCurrent(WHOLE_HOURS, value);
}

//a saved property time is the starting hour only when it is a whole hour, otherwise the fallback is used
export function wholeHourOr(value: string | null | undefined, fallback: string) {
  const hour = shortTime(value);
  return WHOLE_HOURS.includes(hour) ? hour : fallback;
}
