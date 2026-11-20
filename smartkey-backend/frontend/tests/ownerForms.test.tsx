import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CabinForm, CabinPhotoUpload } from "@/components/owner/CabinForms";
import { OwnerProperty, PropertyProfileForm } from "@/components/owner/PropertyProfileForm";

afterEach(cleanup);

const property: OwnerProperty = {
  slug: "pensiunea-codru", name: "Pensiunea Codru", description: "", location: "Brașov",
  publicEmail: "", publicPhone: "", publicVisible: false, checkInTime: "15:00:00", checkOutTime: "11:00:00",
  timezone: "Europe/Bucharest", currency: "EUR", termsVersion: "terms-1", termsText: "Termeni",
  cancellationPolicyVersion: "cancel-1", cancellationPolicy: "Politică", guestCancellationEnabled: true,
  cancellationDeadlineHours: 24,
  paymentMethods: [
    { method: "CASH", enabled: true, instructions: "Plată la proprietate" },
    { method: "BANK_TRANSFER", enabled: false, instructions: "" },
    { method: "REVOLUT", enabled: false, instructions: "" },
  ],
};

describe("owner property form time zone and hours", () => {
  it("shows the time zone as a list with the saved value selected and the check times as whole hours", () => {
    render(<PropertyProfileForm property={property} onSave={vi.fn()} />);
    const timezone = screen.getByLabelText(/Fus orar/) as HTMLSelectElement;
    expect(timezone.tagName).toBe("SELECT");
    expect(timezone).toHaveValue("Europe/Bucharest");
    expect(within(timezone).getByRole("option", { name: "UTC" })).toBeInTheDocument();
    const checkIn = screen.getByLabelText(/Ora check-in/) as HTMLSelectElement;
    const checkOut = screen.getByLabelText(/Ora check-out/) as HTMLSelectElement;
    expect(checkIn).toHaveValue("15:00");
    expect(checkOut).toHaveValue("11:00");
    const hours = within(checkIn).getAllByRole("option").map((option) => option.textContent);
    expect(hours).toHaveLength(24);
    expect(hours[0]).toBe("00:00");
    expect(hours[23]).toBe("23:00");
    expect(hours.some((hour) => hour?.endsWith(":30"))).toBe(false);
  });

  it("keeps a saved custom time zone and a saved half hour selectable until another value is picked", async () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    render(<PropertyProfileForm property={{ ...property, timezone: "Asia/Dubai", checkInTime: "14:30:00" }} onSave={onSave} />);
    const timezone = screen.getByLabelText(/Fus orar/) as HTMLSelectElement;
    const checkIn = screen.getByLabelText(/Ora check-in/) as HTMLSelectElement;
    expect(timezone).toHaveValue("Asia/Dubai");
    expect(within(timezone).getByRole("option", { name: "Asia/Dubai (valoare existentă)" })).toBeInTheDocument();
    expect(checkIn).toHaveValue("14:30");
    expect(within(checkIn).getByRole("option", { name: "14:30 (valoare existentă)" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Salvează profilul" }));
    await waitFor(() => expect(onSave).toHaveBeenCalledTimes(1));
    expect(onSave.mock.calls[0][0]).toMatchObject({ timezone: "Asia/Dubai", checkInTime: "14:30", checkOutTime: "11:00" });
  });

  it("saves the chosen zone and whole hours", async () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    render(<PropertyProfileForm property={property} onSave={onSave} />);
    fireEvent.change(screen.getByLabelText(/Fus orar/), { target: { value: "Europe/London" } });
    fireEvent.change(screen.getByLabelText(/Ora check-in/), { target: { value: "16:00" } });
    fireEvent.change(screen.getByLabelText(/Ora check-out/), { target: { value: "10:00" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează profilul" }));
    await waitFor(() => expect(onSave).toHaveBeenCalledTimes(1));
    expect(onSave.mock.calls[0][0]).toMatchObject({ timezone: "Europe/London", checkInTime: "16:00", checkOutTime: "10:00" });
  });
});

describe("owner property form", () => {
  it("marks required fields, leaves optional fields unmarked, blocks invalid submit, and clears corrected errors", async () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    render(<PropertyProfileForm property={property} onSave={onSave} />);
    expect(screen.getByText((_, element) => element?.tagName === "P"
      && element.textContent?.trim() === "* Câmp obligatoriu")).toBeInTheDocument();
    const email = screen.getByLabelText("Email public");
    expect(email.closest(".field")).not.toHaveTextContent("*");

    const name = screen.getByLabelText(/Numele proprietății/);
    fireEvent.change(name, { target: { value: "  " } });
    fireEvent.blur(name);
    expect(name).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByText("Acest câmp este obligatoriu.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Salvează profilul" })).toBeDisabled();
    expect(onSave).not.toHaveBeenCalled();

    fireEvent.change(name, { target: { value: "Pensiunea Nouă" } });
    expect(name).not.toHaveAttribute("aria-invalid");
    expect(screen.queryByText("Acest câmp este obligatoriu.")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Salvează profilul" })).toBeEnabled();
  });

  it("shows backend field errors and preserves values, then reports a successful save", async () => {
    const onSave = vi.fn()
      .mockRejectedValueOnce(Object.assign(new Error("Invalid request content."), {
        problem: { fieldErrors: { slug: "Adresa este deja folosită." } },
      }))
      .mockResolvedValueOnce(undefined);
    render(<PropertyProfileForm property={property} onSave={onSave} />);
    const slug = screen.getByLabelText(/Adresă publică \(slug\)/);
    fireEvent.change(slug, { target: { value: "slug-nou" } });
    fireEvent.click(screen.getByRole("button", { name: "Salvează profilul" }));

    expect(await screen.findByText("Adresa este deja folosită.")).toBeInTheDocument();
    expect(slug).toHaveValue("slug-nou");
    fireEvent.change(slug, { target: { value: "pensiunea-codru" } });
    expect(screen.queryByText("Adresa este deja folosită.")).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Salvează profilul" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Profilul proprietății a fost salvat.");
    expect(onSave).toHaveBeenCalledTimes(2);
  });

  it("shows a field message for an invalid optional email without marking it required", async () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    render(<PropertyProfileForm property={property} onSave={onSave} />);
    const email = screen.getByLabelText("Email public");
    fireEvent.change(email, { target: { value: "nu-este-email" } });
    fireEvent.blur(email);
    expect(screen.getByText("Introdu o adresă de email validă.")).toBeInTheDocument();
    expect(email).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByRole("button", { name: "Salvează profilul" })).toBeDisabled();
    expect(onSave).not.toHaveBeenCalled();
  });
});

describe("owner cabin and photo forms", () => {
  it("validates required cabin fields and capacity, then clears errors after correction", () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    render(<CabinForm onSave={onSave} />);
    const form = screen.getByRole("heading", { name: "Adaugă o cabană" }).closest("form");
    expect(form).not.toBeNull();
    fireEvent.submit(form!);
    expect(screen.getByText("Acest câmp este obligatoriu.")).toBeInTheDocument();
    expect(screen.getByText("Introdu un număr întreg de persoane mai mare decât 0.")).toBeInTheDocument();
    expect(onSave).not.toHaveBeenCalled();

    const name = screen.getByLabelText(/^Nume/);
    const capacity = screen.getByLabelText(/^Capacitate/);
    fireEvent.change(name, { target: { value: "Cabana Stejar" } });
    fireEvent.change(capacity, { target: { value: "0" } });
    expect(screen.getByText("Introdu un număr întreg de persoane mai mare decât 0.")).toBeInTheDocument();
    fireEvent.change(capacity, { target: { value: "4" } });
    expect(screen.queryByText("Introdu un număr întreg de persoane mai mare decât 0.")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Creează cabana" })).toBeEnabled();
  });

  it("maps backend errors to the field, preserves the form, and shows save success", async () => {
    const onSave = vi.fn()
      .mockRejectedValueOnce(Object.assign(new Error("Invalid request content."), {
        problem: { fieldErrors: { capacity: "Capacitate invalidă." } },
      }))
      .mockResolvedValueOnce(undefined);
    render(<CabinForm onSave={onSave} />);
    const name = screen.getByLabelText(/^Nume/);
    const capacity = screen.getByLabelText(/^Capacitate/);
    fireEvent.change(name, { target: { value: "Cabana Stejar" } });
    fireEvent.change(capacity, { target: { value: "4" } });
    fireEvent.click(screen.getByRole("button", { name: "Creează cabana" }));
    expect(await screen.findByText("Capacitate invalidă.")).toBeInTheDocument();
    expect(name).toHaveValue("Cabana Stejar");
    fireEvent.change(capacity, { target: { value: "5" } });
    fireEvent.click(screen.getByRole("button", { name: "Creează cabana" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Cabana a fost creată.");
    expect(onSave).toHaveBeenCalledTimes(2);
  });

  it("rejects unsupported and oversized photos before upload and reports upload success", async () => {
    const onUpload = vi.fn().mockResolvedValue(undefined);
    render(<CabinPhotoUpload onUpload={onUpload} />);
    const input = screen.getByLabelText(/Imagine JPEG sau PNG/);
    const button = screen.getByRole("button", { name: "Încarcă fotografia" });
    fireEvent.change(input, { target: { files: [new File(["bad"], "readme.txt", { type: "text/plain" })] } });
    expect(screen.getByText("Alege o imagine JPEG sau PNG.")).toBeInTheDocument();
    expect(button).toBeDisabled();
    expect(onUpload).not.toHaveBeenCalled();

    fireEvent.change(input, { target: { files: [new File([new Uint8Array(5 * 1024 * 1024 + 1)], "large.png", { type: "image/png" })] } });
    expect(screen.getByText("Imaginea trebuie să aibă cel mult 5 MiB.")).toBeInTheDocument();
    fireEvent.change(input, { target: { files: [new File(["png"], "photo.png", { type: "image/png" })] } });
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    fireEvent.click(button);
    await waitFor(() => expect(onUpload).toHaveBeenCalledOnce());
    expect(await screen.findByRole("status")).toHaveTextContent("Fotografia a fost încărcată.");
  });

  it("does not report upload success when the upload or reload fails", async () => {
    const onUpload = vi.fn().mockRejectedValue(new Error("image not found"));
    render(<CabinPhotoUpload onUpload={onUpload} />);
    const input = screen.getByLabelText(/Imagine JPEG sau PNG/);
    fireEvent.change(input, { target: { files: [new File(["png"], "photo.png", { type: "image/png" })] } });
    fireEvent.click(screen.getByRole("button", { name: "Încarcă fotografia" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Fotografia nu a putut fi încărcată: image not found");
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });
});
