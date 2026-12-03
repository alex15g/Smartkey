import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ExtendStayPanel } from "@/components/owner/ExtendStayPanel";
import { ReservationCard } from "@/components/owner/ReservationCard";
import type { Reservation } from "@/components/owner/owner-shared";

afterEach(() => cleanup());

function setup(request: ReturnType<typeof vi.fn>) {
  const onChanged = vi.fn().mockResolvedValue(undefined);
  render(<ExtendStayPanel reservationId="res-1" request={request as never} onChanged={onChanged} />);
  return { onChanged };
}

function submit(days: string) {
  fireEvent.change(screen.getByLabelText("Zile în plus (1-90)"), { target: { value: days } });
  fireEvent.click(screen.getByRole("button", { name: "Prelungește sejurul" }));
}

describe("ExtendStayPanel", () => {
  it("posts the number of days and shows the new check-out", async () => {
    const request = vi.fn().mockResolvedValue({ reservation: { checkOut: "2027-07-15T08:00:00Z" }, priceRecalculated: true });
    const { onChanged } = setup(request);
    submit("3");
    await waitFor(() => expect(request).toHaveBeenCalledWith("reservations/res-1/extend", { method: "POST", body: JSON.stringify({ days: 3 }) }));
    expect(await screen.findByText(/prelungit cu 3 zi\(le\)/)).toBeInTheDocument();
    expect(screen.queryByText(/Prețul nu s-a recalculat/)).toBeNull();
    expect(onChanged).toHaveBeenCalled();
  });

  it("warns that the price was not recalculated", async () => {
    setup(vi.fn().mockResolvedValue({ reservation: { checkOut: "2027-07-15T08:00:00Z" }, priceRecalculated: false }));
    submit("2");
    expect(await screen.findByText(/Prețul nu s-a recalculat/)).toBeInTheDocument();
  });

  it("shows a clear message for an overlap (409) and does not refresh", async () => {
    const { onChanged } = setup(vi.fn().mockRejectedValue(Object.assign(new Error("overlap"), { status: 409 })));
    submit("2");
    expect(await screen.findByRole("alert")).toHaveTextContent("Perioada se suprapune cu altă rezervare sau blocare.");
    expect(onChanged).not.toHaveBeenCalled();
  });

  it("maps 422 and unknown failures to their own messages", async () => {
    setup(vi.fn().mockRejectedValue(Object.assign(new Error("x"), { status: 422 })));
    submit("1");
    expect(await screen.findByRole("alert")).toHaveTextContent("Doar un sejur în curs");
    cleanup();
    setup(vi.fn().mockRejectedValue(new Error("boom")));
    submit("1");
    expect(await screen.findByRole("alert")).toHaveTextContent("Prelungirea sejurului nu a reușit.");
  });

  it.each(["0", "91", "1.5", ""])("blocks the invalid value '%s' without calling the api", (value) => {
    const request = vi.fn();
    setup(request);
    fireEvent.change(screen.getByLabelText("Zile în plus (1-90)"), { target: { value } });
    expect(screen.getByRole("button", { name: "Prelungește sejurul" })).toBeDisabled();
    expect(request).not.toHaveBeenCalled();
  });
});

describe("ReservationCard extend action", () => {
  function card(status: string) {
    const row = { id: "res-1", cabinId: "c1", cabinName: "Cabana", guestName: "Ana", guestEmail: "a@example.test", guestCount: 2,
      checkIn: "2027-07-10T12:00:00Z", checkOut: "2027-07-12T08:00:00Z", status, paymentStatus: "UNPAID" } as Reservation;
    render(<ReservationCard row={row} boxes={[]} messages={[]} stayRequests={[]} request={vi.fn().mockResolvedValue({}) as never}
      onChanged={vi.fn()} onError={vi.fn()} />);
  }

  it("is offered only for a checked-in stay", () => {
    card("CHECKED_IN");
    expect(screen.getByRole("button", { name: "Prelungește sejurul" })).toBeInTheDocument();
    cleanup();
    for (const status of ["PENDING", "CONFIRMED", "OVERDUE", "CHECKED_OUT", "CANCELLED", "NO_SHOW"]) {
      card(status);
      expect(screen.queryByRole("button", { name: "Prelungește sejurul" }), status).toBeNull();
      cleanup();
    }
  });
});
