import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccessCodePanel, type AccessCodeState } from "@/components/owner/AccessCodePanel";

const noCodes: AccessCodeState = {
  issued: false, validPair: false, issuedAt: null, arrival: "NONE", departure: "NONE",
  arrivalFrom: null, arrivalUntil: null, departureFrom: null, departureUntil: null,
};
const activePair: AccessCodeState = {
  issued: true, validPair: true, issuedAt: "2027-06-01T10:00:00Z", arrival: "ACTIVE", departure: "ACTIVE",
  arrivalFrom: "2027-06-01T12:00:00Z", arrivalUntil: "2027-06-03T07:00:00Z",
  departureFrom: "2027-06-01T12:00:00Z", departureUntil: "2027-06-03T09:00:00Z",
};
const issuedCodes = {
  arrivalCode: "111111", departureCode: "222222", arrivalFrom: "2027-06-01T12:00:00Z",
  arrivalUntil: "2027-06-03T07:00:00Z", departureFrom: "2027-06-01T12:00:00Z", departureUntil: "2027-06-03T09:00:00Z",
};

//fake owner api: get returns the current state, post returns the one-time codes
function fakeRequest(initial: AccessCodeState, post: () => Promise<unknown> = () => Promise.resolve(issuedCodes)) {
  let current = initial;
  const request = vi.fn(async (_path: string, init?: RequestInit) => {
    if (init?.method === "POST") {
      const result = await post();
      current = activePair;
      return result;
    }
    return current;
  });
  return request as unknown as Parameters<typeof AccessCodePanel>[0]["request"] & typeof request;
}

afterEach(() => { cleanup(); vi.restoreAllMocks(); localStorage.clear(); sessionStorage.clear(); });

describe("access code panel", () => {
  it("shows that no valid pair exists and issues without a confirmation", async () => {
    const request = fakeRequest(noCodes);
    render(<AccessCodePanel reservationId="r1" status="CONFIRMED" request={request} />);

    expect(await screen.findByText(/Nu există PIN-uri active/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Emite PIN-uri" }));

    expect(await screen.findByTestId("arrival-pin")).toHaveTextContent("111111");
    expect(screen.getByTestId("departure-pin")).toHaveTextContent("222222");
    expect(screen.getByText(/Se afișează o singură dată/)).toBeInTheDocument();
    expect(request).toHaveBeenCalledWith("reservations/r1/access-code", { method: "POST" });
  });

  it("asks for confirmation before a reissue and warns about the guest email", async () => {
    const request = fakeRequest(activePair);
    render(<AccessCodePanel reservationId="r1" status="CONFIRMED" request={request} />);

    await screen.findByText(/Există o pereche de PIN-uri validă/);
    fireEvent.click(screen.getByRole("button", { name: "Reemite PIN-uri" }));
    expect(screen.getByRole("alertdialog")).toHaveTextContent("revocă PIN-urile active");
    expect(screen.getByRole("alertdialog")).toHaveTextContent("trimise și oaspetelui prin email");
    expect(request.mock.calls.some(([, init]) => init?.method === "POST")).toBe(false);

    fireEvent.click(screen.getByRole("button", { name: "Renunță" }));
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(request.mock.calls.some(([, init]) => init?.method === "POST")).toBe(false);

    fireEvent.click(screen.getByRole("button", { name: "Reemite PIN-uri" }));
    fireEvent.click(screen.getByRole("button", { name: "Confirmă reemiterea" }));
    expect(await screen.findByTestId("departure-pin")).toHaveTextContent("222222");
    expect(request.mock.calls.filter(([, init]) => init?.method === "POST")).toHaveLength(1);
  });

  it("does not mention the guest email when the stay is already checked in", async () => {
    render(<AccessCodePanel reservationId="r1" status="CHECKED_IN" request={fakeRequest(activePair)} />);

    await screen.findByText(/Există o pereche de PIN-uri validă/);
    fireEvent.click(screen.getByRole("button", { name: "Reemite PIN-uri" }));
    expect(screen.getByRole("alertdialog")).not.toHaveTextContent("oaspetelui");
  });

  it("shows only the departure code when there is no arrival code", async () => {
    const request = fakeRequest(noCodes, () => Promise.resolve({ ...issuedCodes, arrivalCode: null }));
    render(<AccessCodePanel reservationId="r1" status="CHECKED_IN" request={request} />);

    await screen.findByText(/Nu există PIN-uri active/);
    fireEvent.click(screen.getByRole("button", { name: "Emite PIN-uri" }));
    expect(await screen.findByTestId("departure-pin")).toHaveTextContent("222222");
    expect(screen.queryByTestId("arrival-pin")).not.toBeInTheDocument();
  });

  it("refreshes only its own state after issuing and keeps the pins visible", async () => {
    const request = fakeRequest(noCodes);
    render(<AccessCodePanel reservationId="r1" status="CONFIRMED" request={request} />);

    await screen.findByText(/Nu există PIN-uri active/);
    fireEvent.click(screen.getByRole("button", { name: "Emite PIN-uri" }));
    await screen.findByTestId("arrival-pin");
    await waitFor(() => expect(screen.getByTestId("access-code-state")).toHaveTextContent("Există o pereche"));
    expect(screen.getByTestId("arrival-pin")).toHaveTextContent("111111");
  });

  it("never writes the pins to browser storage and clears them on hide", async () => {
    const local = vi.spyOn(Storage.prototype, "setItem");
    const log = vi.spyOn(console, "log");
    render(<AccessCodePanel reservationId="r1" status="CONFIRMED" request={fakeRequest(noCodes)} />);

    await screen.findByText(/Nu există PIN-uri active/);
    fireEvent.click(screen.getByRole("button", { name: "Emite PIN-uri" }));
    await screen.findByTestId("arrival-pin");

    expect(local).not.toHaveBeenCalled();
    expect(log).not.toHaveBeenCalled();
    expect(document.cookie).not.toContain("111111");
    fireEvent.click(screen.getByRole("button", { name: "Ascunde PIN-urile" }));
    expect(screen.queryByTestId("arrival-pin")).not.toBeInTheDocument();
    expect(document.body).not.toHaveTextContent("111111");
  });

  it("shows an error and no pin when the issue fails", async () => {
    const request = fakeRequest(noCodes, () => Promise.reject(new Error("the arrival access window has expired")));
    render(<AccessCodePanel reservationId="r1" status="CONFIRMED" request={request} />);

    await screen.findByText(/Nu există PIN-uri active/);
    fireEvent.click(screen.getByRole("button", { name: "Emite PIN-uri" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("the arrival access window has expired");
    expect(screen.queryByTestId("departure-pin")).not.toBeInTheDocument();
  });

  it("disables the button while the request is running", async () => {
    let finish: (value: unknown) => void = () => undefined;
    const request = fakeRequest(noCodes, () => new Promise((resolve) => { finish = resolve; }));
    render(<AccessCodePanel reservationId="r1" status="CONFIRMED" request={request} />);

    await screen.findByText(/Nu există PIN-uri active/);
    fireEvent.click(screen.getByRole("button", { name: "Emite PIN-uri" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Emite PIN-uri" })).toBeDisabled());
    finish(issuedCodes);
    await screen.findByTestId("arrival-pin");
  });

  it("shows the used and expired phases", async () => {
    const state: AccessCodeState = { ...activePair, validPair: false, arrival: "USED", departure: "EXPIRED" };
    render(<AccessCodePanel reservationId="r1" status="OVERDUE" request={fakeRequest(state)} />);

    expect(await screen.findByTestId("access-code-state")).toHaveTextContent("Sosire: folosit");
    expect(screen.getByTestId("access-code-state")).toHaveTextContent("Plecare: expirat");
    expect(screen.getByTestId("access-code-state")).toHaveTextContent("nu mai sunt toate valabile");
  });
});
