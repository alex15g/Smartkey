import { describe, expect, it } from "vitest";
import { DEFAULT_TIMEZONE, hourOptions, shortTime, TIMEZONES, WHOLE_HOURS, wholeHourOr, withCurrent } from "@/lib/time-options";

describe("time options", () => {
  it("offers 24 whole hours from 00:00 to 23:00 and no half hours", () => {
    expect(WHOLE_HOURS).toHaveLength(24);
    expect(WHOLE_HOURS[0]).toBe("00:00");
    expect(WHOLE_HOURS[23]).toBe("23:00");
    expect(WHOLE_HOURS.every((hour) => /^([01]\d|2[0-3]):00$/.test(hour))).toBe(true);
  });

  it("has the default time zone first, UTC, European zones and only valid IANA names", () => {
    expect(TIMEZONES[0]).toBe(DEFAULT_TIMEZONE);
    expect(DEFAULT_TIMEZONE).toBe("Europe/Bucharest");
    expect(TIMEZONES).toContain("UTC");
    expect(new Set(TIMEZONES).size).toBe(TIMEZONES.length);
    for (const zone of TIMEZONES) expect(() => new Intl.DateTimeFormat("en", { timeZone: zone })).not.toThrow();
  });

  it("cuts api times to hours and minutes", () => {
    expect(shortTime("15:00:00")).toBe("15:00");
    expect(shortTime("11:00")).toBe("11:00");
    expect(shortTime(null)).toBe("");
    expect(shortTime(undefined)).toBe("");
  });

  it("keeps a saved value that is not in the list as the first option", () => {
    expect(withCurrent(TIMEZONES, "America/New_York")[0]).toBe("America/New_York");
    expect(withCurrent(TIMEZONES, "UTC")).toEqual([...TIMEZONES]);
    expect(withCurrent(TIMEZONES, "")).toEqual([...TIMEZONES]);
    expect(hourOptions("14:30:00")[0]).toBe("14:30");
    expect(hourOptions("14:30:00")).toHaveLength(25);
    expect(hourOptions("15:00:00")).toEqual([...WHOLE_HOURS]);
    expect(hourOptions("")).toEqual([...WHOLE_HOURS]);
  });

  it("starts a new date and hour field at the property hour only when it is a whole hour", () => {
    expect(wholeHourOr("14:00:00", "15:00")).toBe("14:00");
    expect(wholeHourOr("14:30:00", "15:00")).toBe("15:00");
    expect(wholeHourOr(null, "11:00")).toBe("11:00");
    expect(wholeHourOr(undefined, "11:00")).toBe("11:00");
  });
});
