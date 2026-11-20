import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GuestStayTimeRequests, stayTimeErrorMessage } from "@/components/public/GuestStayTimeRequests";

const mocks = vi.hoisted(() => ({ refresh: vi.fn(), requestGuestStayTime: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: mocks.refresh }) }));
vi.mock("@/lib/api/client", () => ({ requestGuestStayTime: mocks.requestGuestStayTime }));

function renderForm(overrides: Partial<Parameters<typeof GuestStayTimeRequests>[0]> = {}) {
  return render(<GuestStayTimeRequests token="tok-1" timezone="Europe/Bucharest" earlyAllowed lateAllowed requests={[]} {...overrides} />);
}

beforeEach(() => { mocks.refresh.mockReset(); mocks.requestGuestStayTime.mockReset(); });
afterEach(() => cleanup());

describe("guest stay time requests", () => {
  it("renders nothing when no request is possible and none exists", () => {
    const { container } = renderForm({ earlyAllowed: false, lateAllowed: false });
    expect(container).toBeEmptyDOMElement();
  });

  it("offers only the kinds the backend allows", () => {
    renderForm({ earlyAllowed: false });
    const options = within(screen.getByLabelText("Tip cerere")).getAllByRole("option").map((option) => option.textContent);
    expect(options).toEqual(["Check-out mai târziu"]);
  });

  it("offers the requested time as whole hours only", () => {
    renderForm();
    const time = screen.getByLabelText("Ora dorită");
    expect(time.tagName).toBe("SELECT");
    const labels = Array.from(time.querySelectorAll("option")).map((option) => option.textContent).filter((label) => label !== "—");
    expect(labels).toHaveLength(24);
    expect(labels.every((label) => /^\d\d:00$/.test(label ?? ""))).toBe(true);
  });

  it("sends the chosen kind, time and note and refreshes the page", async () => {
    mocks.requestGuestStayTime.mockResolvedValue({});
    renderForm();
    fireEvent.change(screen.getByLabelText("Tip cerere"), { target: { value: "LATE_CHECK_OUT" } });
    fireEvent.change(screen.getByLabelText("Ora dorită"), { target: { value: "13:00" } });
    fireEvent.change(screen.getByLabelText("Mențiune (opțional)"), { target: { value: "  zbor târziu " } });
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea" }));

    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent("Cererea a fost trimisă"));
    expect(mocks.requestGuestStayTime).toHaveBeenCalledWith("tok-1", { kind: "LATE_CHECK_OUT", time: "13:00", note: "zbor târziu" });
    expect(mocks.refresh).toHaveBeenCalled();
  });

  it("shows a romanian message when the backend refuses the time", async () => {
    mocks.requestGuestStayTime.mockRejectedValue(new Error("the requested time is too far from the standard time"));
    renderForm();
    fireEvent.change(screen.getByLabelText("Ora dorită"), { target: { value: "05:00" } });
    fireEvent.click(screen.getByRole("button", { name: "Trimite cererea" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Ora cerută este prea departe de ora standard.");
    expect(mocks.refresh).not.toHaveBeenCalled();
  });

  it("lists earlier requests with their status and the owner reason, and never asks for a pin", () => {
    renderForm({ earlyAllowed: false, lateAllowed: false, requests: [
      { kind: "LATE_CHECK_OUT", status: "REJECTED", requestedAt: "2027-06-03T10:00:00Z", decisionReason: "curățenia are nevoie de timp" },
      { kind: "EARLY_CHECK_IN", status: "PENDING", requestedAt: "2027-06-01T07:00:00Z", decisionReason: null },
    ] });
    expect(screen.getByText(/Refuzată/)).toBeInTheDocument();
    expect(screen.getByText(/Motiv: curățenia are nevoie de timp/)).toBeInTheDocument();
    expect(screen.getByText(/În așteptarea proprietarului/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Trimite cererea" })).toBeNull();
  });

  it("maps the backend rules to romanian", () => {
    expect(stayTimeErrorMessage("a request of this kind is already waiting for the owner")).toContain("Ai deja o cerere");
    expect(stayTimeErrorMessage("this request is not possible for the reservation")).toContain("nu mai este posibilă");
    expect(stayTimeErrorMessage("something else")).toBe("something else");
  });
});
