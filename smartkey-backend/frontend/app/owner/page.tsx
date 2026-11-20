"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "../../lib/auth";
import { useT } from "../../lib/i18n/context";
import { SkeletonGroup } from "../../components/ui/Skeleton";
import { useToast } from "../../components/ui/Toast";
import { calendarRangeQuery } from "../../lib/calendar-dates";
import { ownerFetch } from "../../lib/owner-api";
import { useOwnerCalendarData } from "../../lib/use-owner-calendar-data";
import { AuditSection } from "../../components/owner/AuditSection";
import { AvailabilityCheckSection } from "../../components/owner/AvailabilityCheckSection";
import { CabinsSection } from "../../components/owner/CabinsSection";
import { CleaningSection } from "../../components/owner/CleaningSection";
import { DevicesSection } from "../../components/owner/DevicesSection";
import { ExpensesSection } from "../../components/owner/ExpensesSection";
import { FaqPanel } from "../../components/owner/FaqPanel";
import { HouseGuidePanel } from "../../components/owner/HouseGuidePanel";
import { IcalSection } from "../../components/owner/IcalSection";
import { IncidentsPanel } from "../../components/owner/IncidentsPanel";
import { MaintenanceSection } from "../../components/owner/MaintenanceSection";
import { MessageTemplate } from "../../components/owner/MessageTemplatesPanel";
import { NotificationsSection } from "../../components/owner/NotificationsSection";
import { OverviewSection } from "../../components/owner/OverviewSection";
import { OwnerSidebar } from "../../components/owner/OwnerSidebar";
import { PaymentsSection } from "../../components/owner/PaymentsSection";
import { PricingSection } from "../../components/owner/PricingSection";
import { PropertyProfileForm } from "../../components/owner/PropertyProfileForm";
import { RecurringTasksPanel } from "../../components/owner/RecurringTasksPanel";
import { ReportsSection } from "../../components/owner/ReportsSection";
import { ReservationsSection } from "../../components/owner/ReservationsSection";
import { SecurityDepositPanel } from "../../components/owner/SecurityDepositPanel";
import { StayTimeRequest } from "../../components/owner/StayTimeRequestsPanel";
import { TeamSection } from "../../components/owner/TeamSection";
import { TradeContact, TradeContactsPanel } from "../../components/owner/TradeContactsPanel";
import type { OwnerSectionId } from "../../components/owner/owner-sections";
import { nextMonth, today } from "../../components/owner/owner-shared";
import type { Box, Cabin, OwnerContext, Photo, Property, Row, Season } from "../../components/owner/owner-shared";

export default function OwnerPage() {
  const auth = useAuth();
  const router = useRouter();
  const t = useT();
  const [section, setSection] = useState<OwnerSectionId>("overview");
  const [cabins, setCabins] = useState<Cabin[]>([]);
  const [property, setProperty] = useState<Property | null>(null);
  const [boxes, setBoxes] = useState<Box[]>([]);
  const [templates, setTemplates] = useState<MessageTemplate[]>([]);
  const [messages, setMessages] = useState<Row[]>([]);
  const [stayRequests, setStayRequests] = useState<StayTimeRequest[]>([]);
  const [dashboard, setDashboard] = useState<Row | null>(null);
  const [report, setReport] = useState<Row | null>(null);
  const [contacts, setContacts] = useState<TradeContact[]>([]);
  const [selectedCabin, setSelectedCabin] = useState("");
  const [photos, setPhotos] = useState<Photo[]>([]);
  const [pricing, setPricing] = useState<Record<string, string>>({});
  const [seasons, setSeasons] = useState<Season[]>([]);
  const [from, setFrom] = useState(today);
  const [to, setTo] = useState(nextMonth);
  const [loading, setLoading] = useState(false);
  const { notify } = useToast();
  //messages go to the toast area, an empty message only meant clearing the old banner
  const setError = useCallback((message: string) => { if (message) notify(message, "danger"); }, [notify]);
  const setNotice = useCallback((message: string) => { if (message) notify(message, "ok"); }, [notify]);

  const request = useCallback(<T,>(path: string, init?: RequestInit) => ownerFetch<T>(path, auth.accessToken, init), [auth.accessToken]);
  const { reservations, icalEvents: calendarIcalEvents, refresh: refreshReservations } = useOwnerCalendarData({
    cabins, from, to, timezone: property?.timezone ?? "", request, onError: setError,
  });
  const loadContacts = useCallback(async () => {
    setContacts(await request<TradeContact[]>("trade-contacts"));
  }, [request]);
  const loadStayRequests = useCallback(async () => {
    setStayRequests(await request<StayTimeRequest[]>("stay-time-requests?status=PENDING"));
  }, [request]);
  const refreshOverview = useCallback(async () => {
    const timezone = property?.timezone ?? "Europe/Bucharest";
    const query = calendarRangeQuery(today, nextMonth, timezone);
    if (!query) return;
    const [overview, reportData] = await Promise.all([
      request<Row>(`owner/dashboard?${query}`), request<Row>(`reports/summary?${query}`),
    ]);
    setDashboard(overview); setReport(reportData);
  }, [property?.timezone, request]);

  const load = useCallback(async () => {
    if (!auth.accessToken) return;
    setLoading(true);
    try {
      const [ownedCabins, profile, keyBoxes, messageTemplates, messageRows] = await Promise.all([
        request<Cabin[]>("cabins"), request<Property>("properties/me/public-profile"), request<Box[]>("key-boxes"),
        request<MessageTemplate[]>("message-templates"), request<Row[]>("messages?limit=50"),
      ]);
      setCabins(ownedCabins); setProperty(profile); setBoxes(keyBoxes); setTemplates(messageTemplates); setMessages(messageRows);
      setSelectedCabin((current) => current || ownedCabins[0]?.id || "");
      await Promise.all([refreshOverview(), loadStayRequests()]);
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.loadError")); }
    finally { setLoading(false); }
  }, [auth.accessToken, loadStayRequests, refreshOverview, request, setError, t]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (auth.ready && auth.accessToken && auth.role === "STAFF") router.replace("/staff");
      else if (auth.ready && auth.accessToken) void load();
      else if (auth.ready && !auth.accessToken) router.replace("/login");
    }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.ready, auth.accessToken, auth.role, load, router]);
  useEffect(() => {
    if (!auth.accessToken || !cabins.length) return;
    const timer = window.setTimeout(() => { void refreshReservations().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, cabins, from, refreshReservations, setError, to]);
  useEffect(() => {
    if (!auth.accessToken || !selectedCabin) return;
    void Promise.all([
      request<Photo[]>(`cabins/${selectedCabin}/images`),
      request<Record<string, string | number | null>>(`cabins/${selectedCabin}/pricing`).catch(() => null),
      request<Season[]>(`cabins/${selectedCabin}/seasons`),
    ]).then(([imageRows, rates, seasonRows]) => {
      setPhotos(imageRows);
      if (rates) setPricing(Object.fromEntries(Object.entries(rates).map(([key, value]) => [key, String(value ?? "")])));
      setSeasons(seasonRows);
    }).catch((e) => setError(e.message));
  }, [auth.accessToken, request, selectedCabin, setError]);
  useEffect(() => {
    if (!auth.accessToken || !["incidents", "contacts", "maintenance", "recurring"].includes(section)) return;
    const timer = window.setTimeout(() => { void loadContacts().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, loadContacts, section, setError]);

  async function act(event: FormEvent<HTMLFormElement>, path: string, method: string, read: (data: FormData) => unknown) {
    event.preventDefault();
    try {
      const data = new FormData(event.currentTarget);
      await request(path, { method, body: JSON.stringify(read(data)) });
      setNotice(t("owner.saved")); await load(); await refreshReservations();
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.failed")); }
  }

  async function run<T = unknown>(path: string, method = "GET", body?: unknown): Promise<T | undefined> {
    try { const result = await request<T>(path, { method, body: body === undefined ? undefined : JSON.stringify(body) }); setNotice(t("owner.done")); return result; }
    catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.failed")); return undefined; }
  }

  //the selected dates as instants in the property time zone, null while the range is invalid
  function selectedRangeQuery(extra: Record<string, string> = {}) {
    return calendarRangeQuery(from, to, property?.timezone ?? "Europe/Bucharest", extra);
  }

  async function saveProperty(body: Property) {
    const saved = await request<Property>("properties/me/public-profile", { method: "PUT", body: JSON.stringify(body) });
    setProperty(saved);
  }

  //after the mobile drawer picks a section the page starts at the top of the new content
  function showContent() {
    window.scrollTo({ top: 0 });
    document.getElementById("owner-content")?.focus({ preventScroll: true });
  }

  if (!auth.ready || !auth.accessToken) return <main className="container py-16"><SkeletonGroup rows={4} className="max-w-2xl" /></main>;
  const ctx: OwnerContext = {
    accessToken: auth.accessToken, request, cabins, property, selectedCabin, from, to, setFrom, setTo, setError, setNotice,
    run, act, selectedRangeQuery, load, refreshReservations, refreshOverview,
  };

  const pendingCount = Number((dashboard?.counts as Row | undefined)?.pending) || 0;

  return <main className="owner-shell">
    <div className="owner-header">
      <div><h1 className="font-display text-3xl font-semibold text-emerald-950">{property?.name ?? t("owner.title.fallback")}</h1><p className="mt-1 text-sm text-stone-600">{t("owner.subtitle")}</p></div>
      <div className="owner-header-actions"><a className="button button-secondary" href={property?.slug ? `/p/${property.slug}` : "/"} target="_blank" rel="noreferrer">{t("owner.preview")} <span className="sr-only">{t("owner.newTab")}</span></a><button type="button" className="button button-secondary" onClick={async () => { await auth.signOut(); router.replace("/login"); }}>{t("owner.signOut")}</button></div>
    </div>
    <div className="owner-layout mt-6">
      <OwnerSidebar active={section} onSelect={setSection} onNavigated={showContent} pendingCount={pendingCount} />
      <div id="owner-content" tabIndex={-1} className="min-w-0 outline-none" aria-busy={loading}>
        {loading && !property && <SkeletonGroup rows={5} className="mt-6" />}
        {section === "overview" && <OverviewSection dashboard={dashboard} property={property} cabins={cabins} pricing={pricing} setSection={setSection} />}
        {section === "reservations" && <ReservationsSection ctx={ctx} reservations={reservations} calendarIcalEvents={calendarIcalEvents} boxes={boxes} messages={messages} stayRequests={stayRequests} loadStayRequests={loadStayRequests} />}
        {section === "availability-check" && <AvailabilityCheckSection ctx={ctx} />}
        {section === "property" && property && <PropertyProfileForm property={property} onSave={saveProperty} />}
        {section === "cabins" && <CabinsSection ctx={ctx} photos={photos} setPhotos={setPhotos} setCabins={setCabins} setSelectedCabin={setSelectedCabin} />}
        {section === "pricing" && <PricingSection ctx={ctx} pricing={pricing} seasons={seasons} setSeasons={setSeasons} setSelectedCabin={setSelectedCabin} />}
        {section === "payments" && <PaymentsSection ctx={ctx} reservations={reservations} />}
        {section === "expenses" && <ExpensesSection ctx={ctx} />}
        {section === "devices" && <DevicesSection ctx={ctx} boxes={boxes} setBoxes={setBoxes} templates={templates} setTemplates={setTemplates} messages={messages} />}
        {section === "cleaning" && <CleaningSection ctx={ctx} />}
        {section === "maintenance" && <MaintenanceSection ctx={ctx} contacts={contacts} />}
        {section === "incidents" && <IncidentsPanel cabins={cabins} contacts={contacts} request={request} />}
        {section === "deposits" && <SecurityDepositPanel reservations={reservations.map((item) => ({ ...item, cabinName: item.cabinName ?? cabins.find((cabin) => cabin.id === item.cabinId)?.name }))} request={request} />}
        {section === "recurring" && <RecurringTasksPanel cabins={cabins} contacts={contacts} currency={property?.currency ?? "EUR"} request={request} />}
        {section === "house-guide" && <HouseGuidePanel cabins={cabins} request={request} />}
        {section === "faq" && <FaqPanel request={request} />}
        {section === "contacts" && <TradeContactsPanel contacts={contacts} request={request} onChanged={loadContacts} />}
        {section === "team" && <TeamSection ctx={ctx} />}
        {section === "audit" && <AuditSection ctx={ctx} />}
        {section === "ical" && <IcalSection ctx={ctx} setSelectedCabin={setSelectedCabin} />}
        {section === "reports" && <ReportsSection ctx={ctx} report={report} setReport={setReport} />}
        {section === "notifications" && <NotificationsSection ctx={ctx} />}
      </div>
    </div>
  </main>;
}
