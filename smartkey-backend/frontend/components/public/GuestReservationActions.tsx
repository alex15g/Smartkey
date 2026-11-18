"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { cancelGuestReservation } from "@/lib/api/client";

export function GuestReservationActions({ token, allowed }: { token: string; allowed: boolean }) {
  const router = useRouter();
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  async function cancel() {
    if (!window.confirm("Sigur vrei să trimiți cererea de anulare?")) return;
    setLoading(true);
    setError("");
    try {
      await cancelGuestReservation(token);
      setMessage("Rezervarea a fost anulată.");
      router.refresh();
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Anularea nu a putut fi efectuată.");
    } finally {
      setLoading(false);
    }
  }
  return <div className="mt-6">
    {message && <p role="status" className="notice">{message}</p>}
    {error && <p role="alert" className="error">{error}</p>}
    {allowed && !message && <button className="button button-secondary" onClick={cancel} disabled={loading}>{loading ? "Se anulează…" : "Anulează rezervarea"}</button>}
  </div>;
}
