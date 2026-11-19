"use client";

const FINISHED = ["CHECKED_OUT", "CANCELLED", "REJECTED"];

//removes the guest data of a finished reservation after the owner confirms, dates and money stay
export function AnonymizeReservationButton({ reservationId, status, anonymized, request, onChanged, onError }: {
  reservationId: string; status: string; anonymized?: boolean;
  request: <T,>(path: string, init?: RequestInit) => Promise<T>;
  onChanged: () => Promise<void>; onError: (message: string) => void;
}) {
  if (!FINISHED.includes(status) || anonymized) return null;

  async function anonymize() {
    if (!window.confirm("Datele oaspetelui (nume, email, observații) vor fi șterse definitiv. Datele financiare și datele sejurului rămân. Continuăm?")) return;
    try {
      await request(`reservations/${reservationId}/anonymize`, { method: "POST" });
      await onChanged();
    } catch (error) {
      onError(error instanceof Error ? error.message : "Anonimizarea nu a reușit.");
    }
  }

  return <div className="sm:col-span-2"><button type="button" className="button button-secondary" onClick={() => void anonymize()}>Anonimizează</button></div>;
}
