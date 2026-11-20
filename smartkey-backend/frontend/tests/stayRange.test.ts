import { describe, expect, it } from "vitest";
import { checkOutNotAfterCheckIn, daysInMonth, mondayOffset, nextSelection, OVERLAP_MESSAGE, rangeHasBlockedNight, shiftMonth } from "@/lib/stay-range";

const blocked = [{ checkIn: "2027-06-10", checkOut: "2027-06-12" }];
const empty = { checkIn: "", checkOut: "" };

describe("check-out after check-in", () => {
  it("flags a departure that is the same day or earlier and ignores incomplete ranges", () => {
    expect(checkOutNotAfterCheckIn("2027-06-10", "2027-06-10")).toBe(true);
    expect(checkOutNotAfterCheckIn("2027-06-10", "2027-06-09")).toBe(true);
    expect(checkOutNotAfterCheckIn("2027-06-10", "2027-06-11")).toBe(false);
    expect(checkOutNotAfterCheckIn("", "2027-06-09")).toBe(false);
    expect(checkOutNotAfterCheckIn("2027-06-10", "")).toBe(false);
  });
});

describe("stay range selection", () => {
  it("first click picks the arrival and the next later click the departure", () => {
    const first = nextSelection(empty, "2027-06-01", blocked);
    expect(first).toEqual({ range: { checkIn: "2027-06-01", checkOut: "" }, error: "" });
    expect(nextSelection(first.range, "2027-06-03", blocked).range).toEqual({ checkIn: "2027-06-01", checkOut: "2027-06-03" });
  });

  it("restarts on an earlier click or when a range is already complete", () => {
    expect(nextSelection({ checkIn: "2027-06-05", checkOut: "" }, "2027-06-02", blocked).range)
      .toEqual({ checkIn: "2027-06-02", checkOut: "" });
    expect(nextSelection({ checkIn: "2027-06-01", checkOut: "2027-06-03" }, "2027-06-07", blocked).range)
      .toEqual({ checkIn: "2027-06-07", checkOut: "" });
  });

  it("rejects a range that contains a blocked night and keeps the arrival", () => {
    const result = nextSelection({ checkIn: "2027-06-09", checkOut: "" }, "2027-06-11", blocked);
    expect(result.error).toBe(OVERLAP_MESSAGE);
    expect(result.range).toEqual({ checkIn: "2027-06-09", checkOut: "" });
  });

  it("allows leaving on the first blocked day and arriving on the last blocked day", () => {
    expect(rangeHasBlockedNight("2027-06-08", "2027-06-10", blocked)).toBe(false);
    expect(rangeHasBlockedNight("2027-06-12", "2027-06-14", blocked)).toBe(false);
    expect(rangeHasBlockedNight("2027-06-11", "2027-06-13", blocked)).toBe(true);
  });

  it("computes month helpers", () => {
    expect(shiftMonth("2027-12-01", 1)).toBe("2028-01-01");
    expect(shiftMonth("2027-01-01", -1)).toBe("2026-12-01");
    expect(daysInMonth("2028-02-01")).toBe(29);
    expect(mondayOffset("2027-06-01")).toBe(1);
  });
});
