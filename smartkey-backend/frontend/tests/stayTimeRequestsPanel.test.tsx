import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { StayTimeRequest, StayTimeRequestsPanel, stayTimeDecisionError } from "@/components/owner/StayTimeRequestsPanel";

function item(overrides: Partial<StayTimeRequest> = {}): StayTimeRequest {
  return {
    id: "req-1", reservationId: "res-1", kind: "LATE_CHECK_OUT", status: "PENDING",
    requestedAt: "2027-06-03T10:00:00Z", originalAt: "2027-06-03T08:00:00Z", guestNote: "zbor târziu", decisionReason: null,
    cabinName: "Cabana Test", guestName: "Ana Pop", checkIn: "2027-06-01T12:00:00Z", checkOut: "2027-06-03T08:00:00Z",
    neighbourAt: "2027-06-03T12:00:00Z", conflict: false, ...overrides,
  };
}

function setup(requests: StayTimeRequest[], answer: () => unknown = () => ({})) {
  const request = vi.fn(async () => answer());
  const onChanged = vi.fn(async () => {});
  render(<StayTimeRequestsPanel requests={requests} request={request as never} onChanged={onChanged} />);
  return { request, onChanged };
}

afterEach(() => cleanup());

describe("owner stay time requests", () => {
  it("shows the request, the guest note and the neighbouring stay", () => {
    setup([item()]);
    expect(screen.getByText(/Check-out mai târziu · Ana Pop · Cabana Test/)).toBeInTheDocument();
    expect(screen.getByText(/Mențiune oaspete: zbor târziu/)).toBeInTheDocument();
    expect(screen.getByText(/Următoarea sosire pe cabană/)).toBeInTheDocument();
  });

  it("approves with a post and refreshes", async () => {
    const { request, onChanged } = setup([item()]);
    fireEvent.click(screen.getByRole("button", { name: "Aprobă" }));

    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    const [path, init] = request.mock.calls[0] as unknown as [string, RequestInit];
    expect(path).toBe("reservations/res-1/stay-time-requests/req-1/approve");
    expect(init.method).toBe("POST");
    expect(init.body).toBeUndefined();
  });

  it("needs a reason before it can reject and sends it", async () => {
    const { request, onChanged } = setup([item()]);
    const reject = screen.getByRole("button", { name: "Refuză" });
    expect(reject).toBeDisabled();
    fireEvent.change(screen.getByLabelText("Motiv refuz req-1"), { target: { value: " sosește alt oaspete " } });
    fireEvent.click(reject);

    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    const [path, init] = request.mock.calls[0] as unknown as [string, RequestInit];
    expect(path).toBe("reservations/res-1/stay-time-requests/req-1/reject");
    expect(JSON.parse(init.body as string)).toEqual({ reason: "sosește alt oaspete" });
  });

  it("warns about a conflict and blocks the approval", () => {
    setup([item({ conflict: true })]);
    expect(screen.getByRole("alert")).toHaveTextContent("se suprapune");
    expect(screen.getByRole("button", { name: "Aprobă" })).toBeDisabled();
  });

  it("shows a romanian message when the backend refuses the approval", async () => {
    const onError = vi.fn();
    const request = vi.fn(async () => { throw new Error("the cabin is already booked in the requested period"); });
    render(<StayTimeRequestsPanel requests={[item()]} request={request as never} onChanged={async () => {}} onError={onError} />);
    fireEvent.click(screen.getByRole("button", { name: "Aprobă" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Perioada cerută se suprapune");
    expect(onError).toHaveBeenCalledWith("Perioada cerută se suprapune cu o altă rezervare sau blocare.");
  });

  it("renders nothing without requests unless an empty text is given", () => {
    const { container } = render(<StayTimeRequestsPanel requests={[]} request={vi.fn() as never} onChanged={async () => {}} />);
    expect(container).toBeEmptyDOMElement();
    expect(stayTimeDecisionError("other")).toBe("other");
  });
});
