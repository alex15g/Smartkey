"use client";

import { useT } from "../../lib/i18n/context";

const FINISHED = ["CHECKED_OUT", "CANCELLED", "REJECTED", "NO_SHOW"];

//removes the guest data of a finished reservation after the owner confirms, dates and money stay
export function AnonymizeReservationButton({ reservationId, status, anonymized, request, onChanged, onError }: {
  reservationId: string; status: string; anonymized?: boolean;
  request: <T,>(path: string, init?: RequestInit) => Promise<T>;
  onChanged: () => Promise<void>; onError: (message: string) => void;
}) {
  const t = useT();
  if (!FINISHED.includes(status) || anonymized) return null;

  async function anonymize() {
    if (!window.confirm(t("owner.an.confirm"))) return;
    try {
      await request(`reservations/${reservationId}/anonymize`, { method: "POST" });
      await onChanged();
    } catch (error) {
      onError(error instanceof Error ? error.message : t("owner.an.failed"));
    }
  }

  return <div className="sm:col-span-2"><button type="button" className="button button-secondary" onClick={() => void anonymize()}>{t("owner.an.button")}</button></div>;
}
