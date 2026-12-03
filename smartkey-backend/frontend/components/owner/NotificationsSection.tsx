"use client";

import { useCallback, useEffect, useState } from "react";
import { intlLocale } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { SkeletonGroup } from "../ui/Skeleton";
import { notificationLabel, notificationTone } from "./notification-category";
import type { OwnerContext, OwnerNotificationPage } from "./owner-shared";

export function NotificationsSection({ ctx }: { ctx: OwnerContext }) {
  const { accessToken, request, setError } = ctx;
  const t = useT();
  const locale = useLocale();
  const [ownerNotifications, setOwnerNotifications] = useState<OwnerNotificationPage>({ items: [], unreadCount: 0 });
  const [loaded, setLoaded] = useState(false);
  const loadNotifications = useCallback(async () => {
    setOwnerNotifications(await request<OwnerNotificationPage>("owner/notifications?limit=100"));
  }, [request]);
  useEffect(() => {
    if (!accessToken) return;
    const timer = window.setTimeout(() => { void loadNotifications().catch((e) => setError(e.message)).finally(() => setLoaded(true)); }, 0);
    return () => window.clearTimeout(timer);
  }, [accessToken, loadNotifications, setError]);

  return <section className="mt-6 grid gap-5"><article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-xl font-bold">{t("owner.nt.title")}</h2><p className="text-sm text-stone-600">{t("owner.nt.hint")}</p></div><button className="button button-secondary" onClick={() => void loadNotifications().catch((e) => setError(e.message))}>{t("owner.ic.reload")}</button></div><p className="mt-4 text-sm font-semibold">{t("owner.nt.unread", { n: ownerNotifications.unreadCount })}</p><div className="mt-3 grid gap-3">{ownerNotifications.items.map((notification) => <article key={notification.id} className={`rounded-xl border p-4 ${notification.readAt ? "border-stone-200 bg-white" : "border-emerald-300 bg-emerald-50"}`}><div className="flex flex-wrap items-start justify-between gap-3"><div><span className={`badge badge-${notificationTone(notification.category)}`} data-category={notification.category}>{notificationLabel(notification.category, locale)}</span><h3 className="mt-2 font-bold">{notification.title}</h3><p className="mt-1 text-sm text-stone-700">{notification.body}</p><p className="mt-2 text-xs text-stone-500">{t("owner.nt.line", { date: new Date(notification.createdAt).toLocaleString(intlLocale(locale)), status: notification.emailStatus })}</p></div>{!notification.readAt && <button className="text-sm text-emerald-900 underline" onClick={async () => { await request(`owner/notifications/${notification.id}/read`, { method: "PATCH" }); await loadNotifications(); }}>{t("owner.nt.markRead")}</button>}</div></article>)}{!loaded && <SkeletonGroup rows={3} className="mt-3" />}{loaded && ownerNotifications.items.length === 0 && <p className="notice">{t("owner.nt.none")}</p>}</div></article></section>;
}
