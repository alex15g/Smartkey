"use client";

import { useEffect, useState } from "react";
import { StatusBadge } from "../../../components/ui/StatusBadge";

type CleaningTask = { id: string; cabinName: string; status: "TO_CLEAN" | "IN_PROGRESS" | "CLEAN"; scheduledAt: string };

export default function CleaningTaskPage({ params }: { params: Promise<{ token: string }> }) {
  const [token, setToken] = useState("");
  const [task, setTask] = useState<CleaningTask | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    void params.then(({ token: linkToken }) => {
      if (!active) return;
      setToken(linkToken);
      void fetch(`/api/public/cleaning-tasks/${encodeURIComponent(linkToken)}`, { cache: "no-store" })
        .then(async (response) => {
          if (!response.ok) throw new Error("Linkul nu este valid sau a expirat.");
          return response.json() as Promise<CleaningTask>;
        }).then((data) => { if (active) setTask(data); })
        .catch((reason: unknown) => { if (active) setError(reason instanceof Error ? reason.message : "Sarcina nu s-a putut încărca."); });
    });
    return () => { active = false; };
  }, [params]);

  async function update(status: CleaningTask["status"]) {
    setBusy(true); setError("");
    try {
      const response = await fetch(`/api/public/cleaning-tasks/${encodeURIComponent(token)}`, {
        method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ status }), cache: "no-store",
      });
      if (!response.ok) throw new Error("Starea nu s-a putut salva.");
      setTask(await response.json() as CleaningTask);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Starea nu s-a putut salva.");
    } finally {
      setBusy(false);
    }
  }

  return <main className="container mx-auto max-w-xl px-4 py-12"><section className="card p-6"><p className="eyebrow">SmartKey · curățenie</p><h1 className="mt-2 text-2xl font-bold text-emerald-950">Sarcină de curățenie</h1>{error && <p role="alert" className="mt-4 rounded-lg bg-red-50 p-3 text-sm text-red-800">{error}</p>}{task && <><p className="mt-4 text-lg font-semibold">{task.cabinName}</p><p className="mt-1 text-sm text-stone-600">Programată: {new Date(task.scheduledAt).toLocaleString("ro-RO")}</p><p className="mt-3 flex items-center gap-2 rounded-lg bg-stone-50 p-3 text-sm"><span>Stare:</span><StatusBadge kind="cleaning" status={task.status} /></p><div className="mt-5 flex flex-wrap gap-3">{task.status === "TO_CLEAN" && <button className="button" disabled={busy} onClick={() => void update("IN_PROGRESS")}>Încep curățenia</button>}{task.status !== "CLEAN" && <button className="button button-secondary" disabled={busy} onClick={() => void update("CLEAN")}>Cabana este curată</button>}</div></>}</section></main>;
}
