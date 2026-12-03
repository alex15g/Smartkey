import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AnonymizeReservationButton } from "@/components/owner/AnonymizeReservationButton";

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

function setup(status: string, anonymized = false, request = vi.fn().mockResolvedValue({})) {
  const onChanged = vi.fn().mockResolvedValue(undefined);
  const onError = vi.fn();
  render(<AnonymizeReservationButton reservationId="r-1" status={status} anonymized={anonymized}
    request={request as never} onChanged={onChanged} onError={onError} />);
  return { request, onChanged, onError };
}

describe("AnonymizeReservationButton", () => {
  it.each(["CHECKED_OUT", "CANCELLED", "REJECTED", "NO_SHOW"])("is shown for a finished %s reservation", (status) => {
    setup(status);
    expect(screen.getByRole("button", { name: "Anonimizează" })).toBeInTheDocument();
  });

  it.each(["PENDING", "CONFIRMED", "CHECKED_IN", "OVERDUE"])("is hidden for an active %s reservation", (status) => {
    setup(status);
    expect(screen.queryByRole("button", { name: "Anonimizează" })).toBeNull();
  });

  it("is hidden when the reservation is already anonymized", () => {
    setup("CHECKED_OUT", true);
    expect(screen.queryByRole("button", { name: "Anonimizează" })).toBeNull();
  });

  it("does nothing when the owner cancels the confirmation", () => {
    vi.spyOn(window, "confirm").mockReturnValue(false);
    const { request, onChanged } = setup("CANCELLED");
    fireEvent.click(screen.getByRole("button", { name: "Anonimizează" }));
    expect(request).not.toHaveBeenCalled();
    expect(onChanged).not.toHaveBeenCalled();
  });

  it("posts the anonymization after confirmation and reloads", async () => {
    vi.spyOn(window, "confirm").mockReturnValue(true);
    const { request, onChanged } = setup("CHECKED_OUT");
    fireEvent.click(screen.getByRole("button", { name: "Anonimizează" }));
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    expect(request).toHaveBeenCalledWith("reservations/r-1/anonymize", { method: "POST" });
  });

  it("reports the error when the request fails", async () => {
    vi.spyOn(window, "confirm").mockReturnValue(true);
    const { onError, onChanged } = setup("CHECKED_OUT", false, vi.fn().mockRejectedValue(new Error("boom")));
    fireEvent.click(screen.getByRole("button", { name: "Anonimizează" }));
    await waitFor(() => expect(onError).toHaveBeenCalledWith("boom"));
    expect(onChanged).not.toHaveBeenCalled();
  });
});
