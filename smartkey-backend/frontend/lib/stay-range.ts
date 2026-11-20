export type StayRange = { checkIn: string; checkOut: string };
export type BlockedPeriod = { checkIn: string; checkOut: string };

export const OVERLAP_MESSAGE = "Intervalul ales include date indisponibile.";

//both dates are chosen and the departure is not after the arrival
export function checkOutNotAfterCheckIn(checkIn: string, checkOut: string) {
  return checkIn !== "" && checkOut !== "" && checkOut <= checkIn;
}

//a night is blocked when it falls inside a period (check-out day is free)
export function isBlockedNight(date: string, periods: BlockedPeriod[]) {
  return periods.some((period) => date >= period.checkIn && date < period.checkOut);
}

export function rangeHasBlockedNight(checkIn: string, checkOut: string, periods: BlockedPeriod[]) {
  return periods.some((period) => period.checkIn < checkOut && period.checkOut > checkIn);
}

//first click picks the arrival, a later click picks the departure, anything else restarts
export function nextSelection(current: StayRange, clicked: string, periods: BlockedPeriod[]):
  { range: StayRange; error: string } {
  const picksDeparture = current.checkIn !== "" && current.checkOut === "" && clicked > current.checkIn;
  if (!picksDeparture) return { range: { checkIn: clicked, checkOut: "" }, error: "" };
  if (rangeHasBlockedNight(current.checkIn, clicked, periods)) return { range: current, error: OVERLAP_MESSAGE };
  return { range: { checkIn: current.checkIn, checkOut: clicked }, error: "" };
}

export function firstOfMonth(date: string) {
  return `${date.slice(0, 7)}-01`;
}

export function shiftMonth(firstDay: string, delta: number) {
  const [year, month] = firstDay.split("-").map(Number);
  const shifted = new Date(Date.UTC(year, month - 1 + delta, 1));
  return shifted.toISOString().slice(0, 10);
}

export function daysInMonth(firstDay: string) {
  const [year, month] = firstDay.split("-").map(Number);
  return new Date(Date.UTC(year, month, 0)).getUTCDate();
}

//monday-based weekday index of the first day, 0 = Monday
export function mondayOffset(firstDay: string) {
  return (new Date(`${firstDay}T00:00:00Z`).getUTCDay() + 6) % 7;
}
