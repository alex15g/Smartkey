"use client";

import { useCallback, useEffect, useState } from "react";
import { SkeletonGroup } from "../ui/Skeleton";
import { calendarRangeQuery } from "../../lib/calendar-dates";
import { ChecklistTemplateEditor } from "./ChecklistTemplateEditor";
import { CleaningTaskCard } from "./CleaningTaskCard";
import { TaskChecklistPanel } from "./TaskChecklistPanel";
import type { CleaningTask, OwnerContext } from "./owner-shared";

export function CleaningSection({ ctx }: { ctx: OwnerContext }) {
  const { accessToken, request, cabins, property, from, to, setError } = ctx;
  const [cleaningTasks, setCleaningTasks] = useState<CleaningTask[]>([]);
  const [loaded, setLoaded] = useState(false);
  const loadCleaning = useCallback(async () => {
    const query = calendarRangeQuery(from, to, property?.timezone ?? "Europe/Bucharest");
    if (!query) return;
    setCleaningTasks(await request<CleaningTask[]>(`cleaning/tasks?${query}`));
  }, [from, property?.timezone, request, to]);
  useEffect(() => {
    if (!accessToken) return;
    const timer = window.setTimeout(() => { void loadCleaning().catch((e) => setError(e.message)).finally(() => setLoaded(true)); }, 0);
    return () => window.clearTimeout(timer);
  }, [accessToken, loadCleaning, setError]);

  return <section className="mt-6 grid gap-5"><ChecklistTemplateEditor cabins={cabins} request={request} /><article className="card p-5"><h2 className="text-xl font-bold">Sarcini de curățenie</h2><p className="mt-1 text-sm text-stone-600">Sarcinile se creează automat după confirmarea fizică a checkout-ului. Linkul pentru personal permite doar actualizarea stării acestei sarcini.</p>{!loaded && <SkeletonGroup rows={3} className="mt-3" />}{loaded && cleaningTasks.length === 0 && <p className="notice mt-4">Nu există sarcini de curățenie în perioada aleasă.</p>}<div className="mt-4 grid gap-3">{cleaningTasks.map((task) => <div key={task.id}><CleaningTaskCard task={task} request={request} onChanged={loadCleaning} onError={setError} /><details className="mt-2 rounded-xl border border-stone-200 p-3"><summary className="cursor-pointer text-sm font-semibold">Listă de verificare și fotografii · {task.cabinName}</summary><div className="mt-3"><TaskChecklistPanel taskId={task.id} base="cleaning/tasks" request={request} canDeletePhotos onError={setError} /></div></details></div>)}</div></article></section>;
}
