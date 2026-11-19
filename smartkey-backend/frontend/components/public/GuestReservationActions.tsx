"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { cancelGuestReservation } from "@/lib/api/client";
import { useT } from "@/lib/i18n/context";

export function GuestReservationActions({ token, allowed }: { token: string; allowed: boolean }) {
  const router = useRouter();
  const t = useT();
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  async function cancel() {
    if (!window.confirm(t("cancel.confirm"))) return;
    setLoading(true);
    setError("");
    try {
      await cancelGuestReservation(token);
      setMessage(t("cancel.done"));
      router.refresh();
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : t("cancel.failed"));
    } finally {
      setLoading(false);
    }
  }
  return <div className="mt-6">
    {message && <p role="status" className="notice">{message}</p>}
    {error && <p role="alert" className="error">{error}</p>}
    {allowed && !message && <button className="button button-secondary" onClick={cancel} disabled={loading}>{loading ? t("cancel.loading") : t("cancel.button")}</button>}
  </div>;
}
