import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FaqPanel } from "@/components/owner/FaqPanel";
import { HouseGuidePanel } from "@/components/owner/HouseGuidePanel";
import { OnlineCheckInInfo } from "@/components/owner/OnlineCheckInInfo";
import { checkInErrorMessage, GuestCheckInForm } from "@/components/public/GuestCheckInForm";
import { GuestHouseGuide } from "@/components/public/GuestHouseGuide";

const mocks = vi.hoisted(() => ({ refresh: vi.fn(), submitGuestCheckIn: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: mocks.refresh }) }));
vi.mock("@/lib/api/client", () => ({ submitGuestCheckIn: mocks.submitGuestCheckIn }));

beforeEach(() => { mocks.refresh.mockReset(); mocks.submitGuestCheckIn.mockReset(); });
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe("guest online check-in form", () => {
  it("renders nothing when check-in is not allowed and none exists", () => {
    const { container } = render(<GuestCheckInForm token="t" allowed={false} houseRules={null} checkIn={null} />);
    expect(container).toBeEmptyDOMElement();
  });

  it("sends the arrival time, the plate and the rules acceptance", async () => {
    mocks.submitGuestCheckIn.mockResolvedValue({});
    render(<GuestCheckInForm token="tok-1" allowed houseRules="Fără fumat" checkIn={null} />);
    expect(screen.getByText("Fără fumat")).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Ora estimată de sosire"), { target: { value: "18:00" } });
    fireEvent.change(screen.getByLabelText("Număr de înmatriculare (opțional)"), { target: { value: " B 123 ABC " } });
    fireEvent.click(screen.getByLabelText("Am citit și accept regulile casei."));
    fireEvent.click(screen.getByRole("button", { name: "Trimite check-in-ul" }));

    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent("Check-in-ul a fost salvat"));
    expect(mocks.submitGuestCheckIn).toHaveBeenCalledWith("tok-1", { estimatedArrivalTime: "18:00", vehiclePlate: "B 123 ABC", rulesAccepted: true });
    expect(mocks.refresh).toHaveBeenCalled();
  });

  it("omits an empty plate and shows an api error", async () => {
    mocks.submitGuestCheckIn.mockRejectedValue(new Error("online check-in is not possible for this reservation"));
    render(<GuestCheckInForm token="tok-1" allowed houseRules={null} checkIn={null} />);
    fireEvent.change(screen.getByLabelText("Ora estimată de sosire"), { target: { value: "09:00" } });
    fireEvent.click(screen.getByLabelText("Am citit și accept regulile casei."));
    fireEvent.click(screen.getByRole("button", { name: "Trimite check-in-ul" }));

    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("nu mai este disponibil"));
    expect(mocks.submitGuestCheckIn).toHaveBeenCalledWith("tok-1", { estimatedArrivalTime: "09:00", vehiclePlate: undefined, rulesAccepted: true });
  });

  it("shows the saved check-in and lets the guest update it", () => {
    render(<GuestCheckInForm token="t" allowed houseRules={null}
      checkIn={{ estimatedArrivalTime: "20:00:00", vehiclePlate: "B 1 ABC", completedAt: "2026-11-19T10:00:00Z" }} />);
    expect(screen.getByText(/Sosire estimată: 20:00/)).toBeInTheDocument();
    expect(screen.getByDisplayValue("20:00")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Actualizează check-in-ul" })).toBeInTheDocument();
  });

  it("offers whole hours and keeps an earlier non-whole arrival time selectable", () => {
    render(<GuestCheckInForm token="t" allowed houseRules={null}
      checkIn={{ estimatedArrivalTime: "18:30:00", vehiclePlate: null, completedAt: "2026-11-19T10:00:00Z" }} />);
    const arrival = screen.getByLabelText("Ora estimată de sosire");
    expect(arrival.tagName).toBe("SELECT");
    expect(arrival).toHaveValue("18:30");
    const labels = Array.from(arrival.querySelectorAll("option")).map((option) => option.textContent);
    expect(labels).toContain("23:00");
    expect(labels.filter((label) => label?.endsWith(":30"))).toEqual(["18:30"]);
  });

  it("keeps unknown backend messages", () => {
    expect(checkInErrorMessage("something else")).toBe("something else");
  });
});

describe("guest house guide", () => {
  it("renders nothing without sections", () => {
    const { container } = render(<GuestHouseGuide sections={[]} />);
    expect(container).toBeEmptyDOMElement();
  });

  it("lists the sections", () => {
    render(<GuestHouseGuide sections={[{ title: "Wi-Fi", body: "rețea lake" }, { title: "Aragaz", body: "apasă" }]} />);
    expect(screen.getByText("Ghidul casei")).toBeInTheDocument();
    expect(screen.getByText("Wi-Fi")).toBeInTheDocument();
    expect(screen.getByText("Aragaz")).toBeInTheDocument();
  });
});

describe("owner house guide panel", () => {
  const cabins = [{ id: "c1", name: "Cabana Stejar" }];

  it("warns against access codes and loads the sections", async () => {
    const request = vi.fn().mockResolvedValue([{ id: "s1", cabinId: null, cabinName: null, title: "Wi-Fi", body: "rețea", sortOrder: 0 }]);
    render(<HouseGuidePanel cabins={cabins} request={request as never} />);
    expect(screen.getByText(/Nu scrie aici coduri de acces sau PIN-uri/)).toBeInTheDocument();
    await waitFor(() => expect(screen.getByText("rețea")).toBeInTheDocument());
    expect(request).toHaveBeenCalledWith("house-guide");
  });

  it("creates a section for a cabin", async () => {
    const request = vi.fn((path: string, init?: RequestInit) => Promise.resolve(init?.method ? {} : []));
    render(<HouseGuidePanel cabins={cabins} request={request as never} />);
    await waitFor(() => expect(request).toHaveBeenCalledWith("house-guide"));
    fireEvent.change(screen.getAllByLabelText("Se aplică pentru")[0], { target: { value: "c1" } });
    fireEvent.change(screen.getByLabelText("Titlu"), { target: { value: "Sobă" } });
    fireEvent.change(screen.getByLabelText("Text"), { target: { value: "Cum se aprinde" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează secțiunea" }));

    await waitFor(() => expect(request).toHaveBeenCalledWith("house-guide", expect.objectContaining({ method: "POST" })));
    const call = request.mock.calls.find((item) => item[1]?.method === "POST");
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ cabinId: "c1", title: "Sobă", body: "Cum se aprinde", sortOrder: 0 });
  });

  it("deletes a section after the confirmation", async () => {
    vi.spyOn(window, "confirm").mockReturnValue(true);
    const request = vi.fn((path: string, init?: RequestInit) => Promise.resolve(init?.method ? undefined
      : [{ id: "s1", cabinId: null, cabinName: null, title: "Wi-Fi", body: "rețea", sortOrder: 0 }]));
    render(<HouseGuidePanel cabins={cabins} request={request as never} />);
    await waitFor(() => expect(screen.getByText("Wi-Fi")).toBeInTheDocument());
    fireEvent.click(screen.getByRole("button", { name: "Șterge" }));
    await waitFor(() => expect(request).toHaveBeenCalledWith("house-guide/s1", { method: "DELETE" }));
  });
});

describe("owner faq panel", () => {
  it("loads the items and creates a new one", async () => {
    const request = vi.fn((path: string, init?: RequestInit) => Promise.resolve(init?.method ? {} : [{ id: "f1", question: "Parcare?", answer: "Gratuită", sortOrder: 0 }]));
    render(<FaqPanel request={request as never} />);
    await waitFor(() => expect(screen.getByText("Gratuită")).toBeInTheDocument());
    fireEvent.change(screen.getByLabelText("Întrebare"), { target: { value: "Animale?" } });
    fireEvent.change(screen.getByLabelText("Răspuns"), { target: { value: "Da" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează întrebarea" }));

    await waitFor(() => expect(request).toHaveBeenCalledWith("faq", expect.objectContaining({ method: "POST" })));
    const call = request.mock.calls.find((item) => item[1]?.method === "POST");
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ question: "Animale?", answer: "Da", sortOrder: 0 });
  });

  it("shows an error from the api", async () => {
    const request = vi.fn().mockRejectedValue(new Error("nu merge"));
    render(<FaqPanel request={request as never} />);
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("nu merge"));
  });
});

describe("owner online check-in info", () => {
  it("does not call the api for a pending request or an anonymized stay", () => {
    const request = vi.fn();
    const { container } = render(<OnlineCheckInInfo reservationId="r" status="PENDING" request={request as never} />);
    expect(container).toBeEmptyDOMElement();
    cleanup();
    render(<OnlineCheckInInfo reservationId="r" status="CHECKED_OUT" anonymized request={request as never} />);
    expect(request).not.toHaveBeenCalled();
  });

  it("shows the completed check-in", async () => {
    const request = vi.fn().mockResolvedValue({ estimatedArrivalTime: "18:30:00", vehiclePlate: "B 1 ABC", completedAt: "x" });
    render(<OnlineCheckInInfo reservationId="r1" status="CONFIRMED" request={request as never} />);
    await waitFor(() => expect(screen.getByText(/completat · sosire estimată 18:30 · auto B 1 ABC/)).toBeInTheDocument());
    expect(request).toHaveBeenCalledWith("reservations/r1/check-in");
  });

  it("shows that the check-in is missing when the api has no content", async () => {
    const request = vi.fn().mockResolvedValue(undefined);
    render(<OnlineCheckInInfo reservationId="r1" status="CONFIRMED" request={request as never} />);
    await waitFor(() => expect(screen.getByText("Check-in online: necompletat")).toBeInTheDocument());
  });
});
