import { describe, expect, it } from "vitest";
import { localDateTimeToIso, validSearchDates } from "@/lib/booking";

describe("booking helpers", () => {
  it("requires an increasing date range and positive integer guest count", () => {
    expect(validSearchDates("2027-06-01", "2027-06-03", 2)).toBe(true);
    expect(validSearchDates("2027-06-03", "2027-06-03", 2)).toBe(false);
    expect(validSearchDates("2027-06-01", "2027-06-03", 0)).toBe(false);
    expect(validSearchDates("2027-06-01", "2027-06-03", 1.5)).toBe(false);
  });

  it("converts property-local date and time to an ISO instant", () => {
    expect(localDateTimeToIso("2027-01-15", "15:00", "Europe/Bucharest")).toBe("2027-01-15T13:00:00.000Z");
  });
});
