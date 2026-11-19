"use client";

import { useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "../../lib/auth";
import { ownerFetch } from "../../lib/owner-api";
import { TaskChecklistPanel } from "../../components/owner/TaskChecklistPanel";
import { StaffIncidentForm } from "../../components/owner/StaffIncidentForm";

type Task = { id: string; cabinId: string; cabinName: string; status: string; scheduledAt: string };
type Reservation = { id: string; cabinName: string; guestName: string; guestCount: number; checkIn: string; checkOut: string; status: string; source: string };
const from = new Date(Date.now() - 86400000).toISOString();
const to = new Date(Date.now() + 45 * 86400000).toISOString();

export default function StaffPage() {
  const auth = useAuth();
  const router = useRouter();
  const [tasks, setTasks] = useState<Task[]>([]);
  const [reservations, setReservations] = useState<Reservation[]>([]);
  const [error, setError] = useState("");
  const request = useCallback(<T,>(path: string, init?: RequestInit) => ownerFetch<T>(path, auth.accessToken, init), [auth.accessToken]);

  const load = useCallback(async () => {
    if (!auth.accessToken || auth.role !== "STAFF") return;
    try {
      const query = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`;
      const [cleaning, bookings] = await Promise.all([
        request<Task[]>(`staff/cleaning/tasks?${query}`), request<Reservation[]>(`staff/reservations?${query}`),
      ]);
      setTasks(cleaning); setReservations(bookings);
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Datele nu s-au putut incarca."); }
  }, [auth.accessToken, auth.role, request]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (auth.ready && auth.role !== "STAFF") router.replace(auth.accessToken ? "/owner" : "/login");
      else if (auth.ready) void load();
    }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, auth.ready, auth.role, load, router]);

  async function updateTask(task: Task, status: string) {
    try {
      await request(`staff/cleaning/tasks/${task.id}`, { method: "PATCH", body: JSON.stringify({ status }) });
      await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Starea nu s-a putut salva."); }
  }

  const cleaningCabins = Array.from(new Map(tasks.map((task) => [task.cabinId, { id: task.cabinId, name: task.cabinName }])).values());

  if (!auth.ready || !auth.accessToken || auth.role !== "STAFF") return <main className="container py-16">Se verifica sesiunea...</main>;
  return <main className="container mx-auto max-w-4xl px-4 py-8"><div className="flex items-center justify-between gap-3"><div><p className="eyebrow">SmartKey · personal</p><h1 className="text-3xl font-bold text-emerald-950">Spatiul meu de lucru</h1></div><button className="button button-secondary" onClick={async () => { await auth.signOut(); router.replace("/login"); }}>Deconectare</button></div>{error && <p role="alert" className="mt-4 rounded-lg bg-red-50 p-3 text-sm text-red-800">{error}</p>}<section className="card mt-6 p-5"><h2 className="text-xl font-bold">Curatenie</h2>{tasks.length === 0 && <p className="notice mt-3">Nu ai sarcini de curatenie atribuite in perioada aceasta.</p>}{tasks.map((task) => <div key={task.id} className="mt-3 rounded-lg bg-stone-50 p-3"><div className="flex flex-wrap items-center justify-between gap-3"><span>{task.cabinName} · {new Date(task.scheduledAt).toLocaleString("ro-RO")} · {task.status}</span><div className="flex gap-2">{task.status === "TO_CLEAN" && <button className="button button-secondary" onClick={() => void updateTask(task, "IN_PROGRESS")}>Incep</button>}{task.status !== "CLEAN" && <button className="button" onClick={() => void updateTask(task, "CLEAN")}>Curat</button>}</div></div><details className="mt-3"><summary className="cursor-pointer text-sm font-semibold">Listă de verificare și fotografii</summary><div className="mt-3"><TaskChecklistPanel taskId={task.id} base="staff/cleaning/tasks" request={request} onError={setError} /></div></details></div>)}</section><StaffIncidentForm cabins={cleaningCabins} request={request} /><section className="card mt-6 p-5"><h2 className="text-xl font-bold">Rezervari alocate pentru citire</h2>{reservations.length === 0 && <p className="notice mt-3">Nu ai cabane cu permisiune de citire a rezervarilor.</p>}{reservations.map((reservation) => <div key={reservation.id} className="mt-3 rounded-lg bg-stone-50 p-3"><strong>{reservation.guestName} · {reservation.cabinName}</strong><p className="text-sm text-stone-600">{reservation.guestCount} oaspeti · {new Date(reservation.checkIn).toLocaleString("ro-RO")} – {new Date(reservation.checkOut).toLocaleString("ro-RO")} · {reservation.status} · {reservation.source}</p></div>)}</section></main>;
}
