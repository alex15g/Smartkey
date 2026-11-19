import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ownerDownload } from "@/lib/owner-api";
import { ReportPdfButton } from "@/components/owner/ReportPdfButton";

vi.mock("@/lib/owner-api", () => ({ ownerDownload: vi.fn(async () => new Blob(["%PDF-"])) }));

afterEach(() => { cleanup(); vi.clearAllMocks(); });

describe("ReportPdfButton", () => {
  it("downloads the pdf for the selected range", async () => {
    URL.createObjectURL = vi.fn(() => "blob:report");
    URL.revokeObjectURL = vi.fn();
    render(<ReportPdfButton query="from=a&to=b" onError={vi.fn()} />);
    fireEvent.click(screen.getByRole("button", { name: "Descarcă PDF" }));
    await waitFor(() => expect(ownerDownload).toHaveBeenCalledWith("reports/summary.pdf?from=a&to=b", null));
    await waitFor(() => expect(URL.revokeObjectURL).toHaveBeenCalledWith("blob:report"));
  });

  it("does nothing without a valid range", () => {
    render(<ReportPdfButton query={null} onError={vi.fn()} />);
    fireEvent.click(screen.getByRole("button", { name: "Descarcă PDF" }));
    expect(ownerDownload).not.toHaveBeenCalled();
  });

  it("reports an error when the download fails", async () => {
    vi.mocked(ownerDownload).mockRejectedValueOnce(new Error("boom"));
    const onError = vi.fn();
    render(<ReportPdfButton query="from=a&to=b" onError={onError} />);
    fireEvent.click(screen.getByRole("button", { name: "Descarcă PDF" }));
    await waitFor(() => expect(onError).toHaveBeenCalledWith("Exportul PDF nu a reușit."));
  });
});
