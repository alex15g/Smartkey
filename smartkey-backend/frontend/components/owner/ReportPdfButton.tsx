"use client";

import { useT } from "../../lib/i18n/context";
import { ownerDownload } from "../../lib/owner-api";

//downloads the report pdf for the range query built by the owner page
export function ReportPdfButton({ query, onError }: { query: string | null; onError: (message: string) => void }) {
  const t = useT();
  async function download() {
    if (!query) return;
    try {
      const url = URL.createObjectURL(await ownerDownload(`reports/summary.pdf?${query}`, null));
      const link = document.createElement("a");
      link.href = url; link.download = "smartkey-report.pdf"; link.click();
      URL.revokeObjectURL(url);
    } catch {
      onError(t("owner.rpt.pdfFailed"));
    }
  }

  return <button type="button" className="button button-secondary h-fit" onClick={() => void download()}>{t("owner.rpt.pdf")}</button>;
}
