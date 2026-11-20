"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "../../lib/auth";
import { calendarRangeInstants, calendarRangeQuery, isValidCalendarRange, propertyInstant } from "../../lib/calendar-dates";
import { ownerFetch } from "../../lib/owner-api";
import { clearReservationIdempotencyKey, getReservationIdempotencyKey } from "../../lib/reservationIdempotency";
import { CalendarTimeline } from "../../components/owner/CalendarTimeline";
import { CabinForm, CabinPhotoUpload, OwnerCabin } from "../../components/owner/CabinForms";
import { AccessCodePanel } from "../../components/owner/AccessCodePanel";
import { ReservationDeviceState } from "../../components/owner/DeviceStateBadges";
import { IcalEventsPanel, IcalImportEvent } from "../../components/owner/IcalEventsPanel";
import { KeyBox, KeyBoxPanel } from "../../components/owner/KeyBoxPanel";
import { MessageTemplate, MessageTemplatesPanel } from "../../components/owner/MessageTemplatesPanel";
import { PaymentPanel } from "../../components/owner/PaymentPanel";
import { ReportPdfButton } from "../../components/owner/ReportPdfButton";
import { IncidentsPanel } from "../../components/owner/IncidentsPanel";
import { SecurityDepositPanel } from "../../components/owner/SecurityDepositPanel";
import { RecurringTasksPanel } from "../../components/owner/RecurringTasksPanel";
import { TradeContact, TradeContactsPanel } from "../../components/owner/TradeContactsPanel";
import { ChecklistTemplateEditor } from "../../components/owner/ChecklistTemplateEditor";
import { TaskChecklistPanel } from "../../components/owner/TaskChecklistPanel";
import { FaqPanel } from "../../components/owner/FaqPanel";
import { ExtrasPanel } from "../../components/owner/ExtrasPanel";
import { CouponsPanel } from "../../components/owner/CouponsPanel";
import { HouseGuidePanel } from "../../components/owner/HouseGuidePanel";
import { OnlineCheckInInfo } from "../../components/owner/OnlineCheckInInfo";
import { AnonymizeReservationButton } from "../../components/owner/AnonymizeReservationButton";
import { ReservationHistoryPanel } from "../../components/owner/ReservationHistoryPanel";
import { ReservationPricePanel } from "../../components/owner/ReservationPricePanel";
import { StayTimeRequest, StayTimeRequestsPanel } from "../../components/owner/StayTimeRequestsPanel";
import { OwnerPhoto } from "../../components/owner/OwnerPhoto";
import { OwnerProperty, PropertyProfileForm } from "../../components/owner/PropertyProfileForm";
import { OwnerCalendarReservation, useOwnerCalendarData } from "../../lib/use-owner-calendar-data";

type Cabin = OwnerCabin;
type Reservation = OwnerCalendarReservation;
type Property = OwnerProperty;
type Box = KeyBox;
type Block = { id: string; cabinId: string; startAt: string; endAt: string; reason: string };
type Hold = { id: string; cabinId: string; startAt: string; endAt: string; expiresAt: string; reason: string };
type Feed = { id: string; cabinId: string; enabled: boolean; lastSyncedAt?: string; nextSyncAt?: string; lastErrorCategory?: string };
type Photo = { id: string; url?: string; sortOrder: number; altText?: string };
type Season = { id: string; name: string; startDate: string; endDate: string; nightPrice: number; weekendNightPrice?: number; minNights?: number };
type Row = Record<string, unknown>;
type AvailabilityResult = { cabinName: string; checkIn: string; checkOut: string; reservations: Reservation[]; blocks: Block[]; holds: Hold[]; events: Row[] };
type Expense = { id: string; cabinId: string; cabinName?: string; category: string; description?: string; amount: number; currency: string; spentAt: string };
type CleaningTask = { id: string; cabinId: string; cabinName: string; guestName: string; status: string; scheduledAt: string; ownerNote?: string };
type MaintenanceTicket = { id: string; cabinId: string; cabinName: string; title: string; category: string; description?: string; status: string; cost?: number; currency: string; openedAt: string; contactId?: string | null };
type OwnerNotification = { id: string; category: string; title: string; body: string; entityType: string; entityId: string; createdAt: string; readAt?: string; emailStatus: string };
type OwnerNotificationPage = { items: OwnerNotification[]; unreadCount: number };

const today = new Date().toISOString().slice(0, 10);
const nextMonth = new Date(Date.now() + 31 * 86400000).toISOString().slice(0, 10);

const sections = [
  ["overview", "Panou de control"], ["reservations", "Calendar & rezervări"], ["property", "Proprietate"],
  ["availability-check", "Verificator extern"],
  ["cabins", "Cabane & fotografii"], ["pricing", "Tarife"], ["payments", "Plăți"], ["expenses", "Cheltuieli & profit"],
  ["devices", "Dispozitive & mesaje"], ["cleaning", "Curățenie"], ["incidents", "Incidente"], ["deposits", "Garanții"], ["maintenance", "Mentenanță"], ["recurring", "Sarcini recurente"], ["contacts", "Meseriași"], ["house-guide", "Ghidul casei"], ["faq", "FAQ & contact"],
  ["ical", "Sincronizare iCal"], ["reports", "Rapoarte"], ["notifications", "Notificări"], ["audit", "Jurnal audit"],
  ["team", "Echipă"],
] as const;

export default function OwnerPage() {
  const auth = useAuth();
  const router = useRouter();
  const [section, setSection] = useState<(typeof sections)[number][0]>("overview");
  const [cabins, setCabins] = useState<Cabin[]>([]);
  const [property, setProperty] = useState<Property | null>(null);
  const [boxes, setBoxes] = useState<Box[]>([]);
  const [templates, setTemplates] = useState<MessageTemplate[]>([]);
  const [messages, setMessages] = useState<Row[]>([]);
  const [stayRequests, setStayRequests] = useState<StayTimeRequest[]>([]);
  const [blocks, setBlocks] = useState<Block[]>([]);
  const [holds, setHolds] = useState<Hold[]>([]);
  const [feeds, setFeeds] = useState<Feed[]>([]);
  const [events, setEvents] = useState<Row[]>([]);
  const [importedEvents, setImportedEvents] = useState<IcalImportEvent[]>([]);
  const [dashboard, setDashboard] = useState<Row | null>(null);
  const [report, setReport] = useState<Row | null>(null);
  const [availabilityResult, setAvailabilityResult] = useState<AvailabilityResult | null>(null);
  const [expenses, setExpenses] = useState<Expense[]>([]);
  const [cleaningTasks, setCleaningTasks] = useState<CleaningTask[]>([]);
  const [maintenanceTickets, setMaintenanceTickets] = useState<MaintenanceTicket[]>([]);
  const [contacts, setContacts] = useState<TradeContact[]>([]);
  const [auditRows, setAuditRows] = useState<Row[]>([]);
  const [ownerNotifications, setOwnerNotifications] = useState<OwnerNotificationPage>({ items: [], unreadCount: 0 });
  const [team, setTeam] = useState<{ grants: Row[]; invitations: Row[] }>({ grants: [], invitations: [] });
  const [staffInviteLink, setStaffInviteLink] = useState("");
  const [reservationSearch, setReservationSearch] = useState("");
  const [reservationStatus, setReservationStatus] = useState("");
  const [reservationSource, setReservationSource] = useState("");
  const [reservationCabin, setReservationCabin] = useState("");
  const [calendarMode, setCalendarMode] = useState<"month" | "timeline">("timeline");
  const [checkingAvailability, setCheckingAvailability] = useState(false);
  const [selectedCabin, setSelectedCabin] = useState("");
  const [photos, setPhotos] = useState<Photo[]>([]);
  const [pricing, setPricing] = useState<Record<string, string>>({});
  const [seasons, setSeasons] = useState<Season[]>([]);
  const [from, setFrom] = useState(today);
  const [to, setTo] = useState(nextMonth);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const request = useCallback(<T,>(path: string, init?: RequestInit) => ownerFetch<T>(path, auth.accessToken, init), [auth.accessToken]);
  const { reservations, icalEvents: calendarIcalEvents, refresh: refreshReservations } = useOwnerCalendarData({
    cabins, from, to, timezone: property?.timezone ?? "", request, onError: setError,
  });
  const loadExpenses = useCallback(async () => {
    if (!isValidCalendarRange(from, to)) return;
    const query = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}${selectedCabin ? `&cabinId=${selectedCabin}` : ""}`;
    setExpenses(await request<Expense[]>(`expenses?${query}`));
  }, [from, request, selectedCabin, to]);
  const loadCleaning = useCallback(async () => {
    const query = calendarRangeQuery(from, to, property?.timezone ?? "Europe/Bucharest");
    if (!query) return;
    setCleaningTasks(await request<CleaningTask[]>(`cleaning/tasks?${query}`));
  }, [from, property?.timezone, request, to]);
  const loadContacts = useCallback(async () => {
    setContacts(await request<TradeContact[]>("trade-contacts"));
  }, [request]);
  const loadMaintenance = useCallback(async () => {
    setMaintenanceTickets(await request<MaintenanceTicket[]>("maintenance/tickets"));
  }, [request]);
  const loadAudit = useCallback(async () => {
    const range = calendarRangeInstants(from, to, property?.timezone ?? "Europe/Bucharest");
    if (!range) return;
    const query = new URLSearchParams({ ...range, limit: "200" }).toString();
    setAuditRows(await request<Row[]>(`owner/audit?${query}`));
  }, [from, property?.timezone, request, to]);
  const loadTeam = useCallback(async () => {
    setTeam(await request<{ grants: Row[]; invitations: Row[] }>("owner/team"));
  }, [request]);
  const loadNotifications = useCallback(async () => {
    setOwnerNotifications(await request<OwnerNotificationPage>("owner/notifications?limit=100"));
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
    setLoading(true); setError("");
    try {
      const [ownedCabins, profile, keyBoxes, messageTemplates, messageRows] = await Promise.all([
        request<Cabin[]>("cabins"), request<Property>("properties/me/public-profile"), request<Box[]>("key-boxes"),
        request<MessageTemplate[]>("message-templates"), request<Row[]>("messages?limit=50"),
      ]);
      setCabins(ownedCabins); setProperty(profile); setBoxes(keyBoxes); setTemplates(messageTemplates); setMessages(messageRows);
      setSelectedCabin((current) => current || ownedCabins[0]?.id || "");
      await Promise.all([refreshOverview(), loadStayRequests()]);
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Datele nu au putut fi încărcate."); }
    finally { setLoading(false); }
  }, [auth.accessToken, loadStayRequests, refreshOverview, request]);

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
  }, [auth.accessToken, cabins, from, refreshReservations, to]);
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
  }, [auth.accessToken, request, selectedCabin]);
  useEffect(() => {
    if (section !== "expenses" || !auth.accessToken) return;
    const timer = window.setTimeout(() => { void loadExpenses().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, loadExpenses, section]);
  useEffect(() => {
    if (!auth.accessToken || section !== "cleaning") return;
    const timer = window.setTimeout(() => { void loadCleaning().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, loadCleaning, section]);
  useEffect(() => {
    if (!auth.accessToken || section !== "maintenance") return;
    const timer = window.setTimeout(() => { void loadMaintenance().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, loadMaintenance, section]);
  useEffect(() => {
    if (!auth.accessToken || !["incidents", "contacts", "maintenance", "recurring"].includes(section)) return;
    const timer = window.setTimeout(() => { void loadContacts().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, loadContacts, section]);
  useEffect(() => {
    if (!auth.accessToken || section !== "audit") return;
    const timer = window.setTimeout(() => { void loadAudit().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, loadAudit, section]);
  useEffect(() => {
    if (!auth.accessToken || section !== "team") return;
    const timer = window.setTimeout(() => { void loadTeam().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, loadTeam, section]);
  useEffect(() => {
    if (!auth.accessToken || section !== "notifications") return;
    const timer = window.setTimeout(() => { void loadNotifications().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [auth.accessToken, loadNotifications, section]);

  async function act(event: FormEvent<HTMLFormElement>, path: string, method: string, read: (data: FormData) => unknown) {
    event.preventDefault(); setError(""); setNotice("");
    try {
      const data = new FormData(event.currentTarget);
      await request(path, { method, body: JSON.stringify(read(data)) });
      setNotice("Modificările au fost salvate."); await load(); await refreshReservations();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Operațiunea nu a reușit."); }
  }

  async function run<T = unknown>(path: string, method = "GET", body?: unknown): Promise<T | undefined> {
    setError(""); setNotice("");
    try { const result = await request<T>(path, { method, body: body === undefined ? undefined : JSON.stringify(body) }); setNotice("Operațiunea a fost finalizată."); return result; }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Operațiunea nu a reușit."); return undefined; }
  }

  //the selected dates as instants in the property time zone, null while the range is invalid
  function selectedRangeQuery(extra: Record<string, string> = {}) {
    return calendarRangeQuery(from, to, property?.timezone ?? "Europe/Bucharest", extra);
  }

  async function loadBlocks() {
    const query = selectedRangeQuery();
    if (query) setBlocks(await request<Block[]>(`calendar/blocks?${query}`));
  }
  async function loadHolds() {
    const query = selectedRangeQuery();
    if (query) setHolds(await request<Hold[]>(`calendar/holds?${query}`));
  }
  async function loadIcal() {
    const query = selectedRangeQuery({ ...(selectedCabin ? { cabinId: selectedCabin } : {}), includeRemoved: "true" });
    if (!query) return;
    const [feedRows, eventRows] = await Promise.all([
      request<Feed[]>(`ical/import-feeds${selectedCabin ? `?cabinId=${selectedCabin}` : ""}`),
      request<IcalImportEvent[]>(`ical/events?${query}`),
    ]); setFeeds(feedRows); setImportedEvents(eventRows);
  }

  async function downloadReport() {
    const query = selectedRangeQuery();
    if (!query) return;
    const response = await fetch(`/api/reports/summary.csv?${query}`, { headers: { Authorization: `Bearer ${auth.accessToken}` } });
    if (!response.ok) { setError("Exportul raportului nu a reușit."); return; }
    const file = await response.blob(); const url = URL.createObjectURL(file); const link = document.createElement("a");
    link.href = url; link.download = "smartkey-report.csv"; link.click(); URL.revokeObjectURL(url);
  }

  async function checkExternalAvailability(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setError(""); setAvailabilityResult(null);
    const data = new FormData(event.currentTarget);
    const cabinId = String(data.get("externalCabinId"));
    const checkIn = String(data.get("externalCheckIn"));
    const checkOut = String(data.get("externalCheckOut"));
    if (!property || !cabinId || !checkIn || !checkOut || checkOut <= checkIn) {
      setError("Alege cabana și o perioadă validă.");
      return;
    }
    setCheckingAvailability(true);
    try {
      const from = propertyInstant(checkIn, property.checkInTime, property.timezone);
      const to = propertyInstant(checkOut, property.checkOutTime, property.timezone);
      const query = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}&cabinId=${encodeURIComponent(cabinId)}`;
      const [reservationRows, blockRows, holdRows, eventRows] = await Promise.all([
        request<Reservation[]>(`reservations?${query}`),
        request<Block[]>(`calendar/blocks?${query}`),
        request<Hold[]>(`calendar/holds?${query}`),
        request<Row[]>(`ical/events?${query}`),
      ]);
      setAvailabilityResult({
        cabinName: cabins.find((cabin) => cabin.id === cabinId)?.name ?? "Cabană",
        checkIn, checkOut, reservations: reservationRows, blocks: blockRows, holds: holdRows, events: eventRows,
      });
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Verificarea disponibilității nu a reușit.");
    } finally {
      setCheckingAvailability(false);
    }
  }

  async function uploadPhoto(file: File) {
    if (!selectedCabin) throw new Error("Selectează mai întâi o cabană.");
    const body = new FormData(); body.set("file", file);
    await request(`cabins/${selectedCabin}/images`, { method: "POST", body });
    setPhotos(await request<Photo[]>(`cabins/${selectedCabin}/images`));
  }

  async function saveProperty(body: Property) {
    const saved = await request<Property>("properties/me/public-profile", { method: "PUT", body: JSON.stringify(body) });
    setProperty(saved);
  }

  async function createCabin(body: Omit<Cabin, "id" | "active">) {
    const created = await request<Cabin>("cabins", { method: "POST", body: JSON.stringify(body) });
    setCabins(await request<Cabin[]>("cabins"));
    setSelectedCabin(created.id);
    await refreshOverview();
  }

  async function updateCabin(cabinId: string, body: Omit<Cabin, "id" | "active">) {
    const saved = await request<Cabin>(`cabins/${cabinId}`, { method: "PUT", body: JSON.stringify(body) });
    setCabins((current) => current.map((item) => item.id === saved.id ? saved : item));
  }

  async function savePhotosOrder() {
    await run(`cabins/${selectedCabin}/images/order`, "PUT", { photoIds: photos.map((photo) => photo.id) });
  }

  if (!auth.ready || !auth.accessToken) return <main className="container py-16">Se verifică sesiunea…</main>;
  const counts = dashboard?.counts as Row | undefined;
  const overviewRows = dashboard?.upcoming as Row[] | undefined;
  const visibleReservations = reservations.filter((reservation) =>
    (!reservationStatus || reservation.status === reservationStatus)
    && (!reservationSource || reservation.source === reservationSource)
    && (!reservationCabin || reservation.cabinId === reservationCabin)
    && (!reservationSearch || `${reservation.guestName} ${reservation.guestEmail} ${reservation.cabinName ?? ""}`.toLocaleLowerCase().includes(reservationSearch.toLocaleLowerCase())));

  return <main className="container mx-auto px-4 py-6 sm:px-6 lg:px-8">
    <div className="flex flex-wrap items-end justify-between gap-4">
      <div><p className="eyebrow">Spațiu proprietar</p><h1 className="mt-1 text-3xl font-bold text-emerald-950">{property?.name ?? "Portal SmartKey"}</h1><p className="mt-1 text-sm text-stone-600">Administrare rezervări, proprietate și operațiuni.</p></div>
      <div className="flex items-center gap-3"><a className="button button-secondary" href={property?.slug ? `/p/${property.slug}` : "/"} target="_blank" rel="noreferrer">Previzualizare publică</a><button className="button button-secondary" onClick={async () => { await auth.signOut(); router.replace("/login"); }}>Deconectare</button></div>
    </div>
    <nav aria-label="Meniu proprietar" className="mt-6 flex gap-2 overflow-x-auto border-b border-stone-300 pb-2">{sections.map(([id, title]) => <button key={id} onClick={() => setSection(id)} className={`whitespace-nowrap rounded-full px-4 py-2 text-sm font-bold ${section === id ? "bg-emerald-950 text-white" : "bg-white text-stone-700"}`}>{title}</button>)}</nav>
    {error && <div role="alert" className="mt-4 rounded-xl bg-red-50 p-4 text-sm text-red-800">{error}</div>}
    {notice && <div role="status" className="mt-4 notice text-sm">{notice}</div>}
    {loading && <p className="py-4 text-sm text-stone-500">Se încarcă datele…</p>}

    {section === "overview" && <section className="mt-6 grid gap-5">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">{[["Cereri în așteptare", counts?.pending], ["Sosiri în perioada selectată", counts?.arrivals], ["Oaspeți cazați", counts?.checked_in], ["Cabane active", dashboard?.activeCabins], ["Plecari", counts?.departures], ["Plăți scadente în 7 zile", counts?.payments_due], ["Plăți restante", counts?.payments_overdue], ["Alerte (24 h)", counts?.alerts_24h]].map(([label, value]) => <article key={String(label)} className="card p-5"><p className="text-sm text-stone-500">{String(label)}</p><p className="mt-2 text-3xl font-bold text-emerald-950">{formatValue(value)}</p></article>)}</div>
      <div className="grid gap-5 lg:grid-cols-[1.2fr_.8fr]"><article className="card p-5"><div className="flex flex-wrap justify-between gap-3"><div><h2 className="text-xl font-bold">Următoarele sejururi</h2><p className="text-sm text-stone-500">Date reale din calendarul rezervărilor.</p></div><button className="button button-secondary" onClick={() => setSection("reservations")}>Deschide calendar</button></div><Rows rows={overviewRows ?? []} empty="Nu există rezervări în perioada următoare." fields={["guestName", "cabinName", "checkIn", "checkOut", "status"]} /></article>
        <article className="card p-5"><h2 className="text-xl font-bold">Configurare inițială</h2><Checklist items={[["Profilul proprietății", !!property?.name && !!property?.location], ["Cel puțin o cabană", cabins.length > 0], ["Tarif configurat", Object.keys(pricing).length > 0], ["Pagina publică activă", !!property?.publicVisible]]} onSelect={(key) => setSection(key)} /></article></div>
      <article className="card p-5"><h2 className="text-lg font-bold">Starea cabanelor</h2><Rows rows={(dashboard?.cabinStates as Row[]) ?? []} empty="Nu există cabane active." fields={["cabinName", "status"]} /></article>
      <article className="card p-5"><h2 className="text-lg font-bold">Plăți restante și scadente</h2>{((dashboard?.paymentsDue as Row[]) ?? []).length ? <ul className="mt-3 grid gap-2 text-sm">{((dashboard?.paymentsDue as Row[]) ?? []).map((item, index) => <li key={`${item.reservationId}-${item.kind}-${index}`} className="flex flex-wrap items-center gap-2"><strong>{String(item.guestName)}</strong><span className="text-stone-500">{String(item.cabinName)} · {item.kind === "DEPOSIT" ? "Avans" : "Sold"} · {new Date(String(item.dueAt)).toLocaleDateString("ro-RO")}</span>{item.overdue ? <span className="rounded-full bg-red-100 px-2 py-0.5 text-xs font-bold text-red-800">Plată restantă</span> : <span className="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-bold text-amber-900">Scadentă în curând</span>}</li>)}</ul> : <p className="notice mt-3 text-sm">Nu există plăți restante sau scadente în următoarele 7 zile.</p>}</article>
      <article className="card p-5"><h2 className="text-lg font-bold">Alerte recente ale dispozitivelor</h2><p className="text-sm text-stone-500">Evenimente de securitate și funcționare din ultimele 24 de ore.</p><Rows rows={(dashboard?.alerts as Row[]) ?? []} empty="Nu există alerte recente." fields={["occurredAt", "cabinName", "type", "slotNumber"]} /></article>
    </section>}

    {section === "reservations" && <section className="mt-6 grid gap-5">
      <div className="card grid gap-4 p-5 md:grid-cols-[1fr_1fr_auto_auto]"><div className="field"><label htmlFor="from">De la</label><input id="from" type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></div><div className="field"><label htmlFor="to">Până la</label><input id="to" type="date" value={to} onChange={(e) => setTo(e.target.value)} /></div><button className="button self-end" onClick={() => void refreshReservations()}>Actualizează</button><button className="button button-secondary self-end" onClick={() => void Promise.all([loadBlocks(), loadHolds()])}>Încarcă blocări</button></div>
      {stayRequests.length > 0 && <article className="card p-5"><h2 className="text-xl font-bold">Cereri de check-in / check-out</h2><p className="mb-3 text-sm text-stone-500">Oaspeții au cerut un check-in mai devreme sau un check-out mai târziu. Aprobarea mută ora rezervării și valabilitatea codurilor.</p><StayTimeRequestsPanel requests={stayRequests} request={request} onChanged={async () => { await refreshReservations(); await loadStayRequests(); }} onError={setError} /></article>}
      <article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-xl font-bold">Calendar și listă</h2><p className="text-sm text-stone-500">Calendar lunar sau cronologie pentru toate cabanele, cu rezervări colorate după stare și sursă.</p></div><div className="flex gap-2"><button className={`button ${calendarMode === "month" ? "" : "button-secondary"}`} onClick={() => setCalendarMode("month")}>Lunar</button><button className={`button ${calendarMode === "timeline" ? "" : "button-secondary"}`} onClick={() => setCalendarMode("timeline")}>Cronologie</button></div></div><CalendarTimeline cabins={cabins} reservations={reservations} icalEvents={calendarIcalEvents} from={from} timezone={property?.timezone ?? "Europe/Bucharest"} mode={calendarMode} /><div className="mt-5 grid gap-3 sm:grid-cols-2 lg:grid-cols-4"><Field name="reservationSearch" label="Caută oaspete sau cabană" value={reservationSearch} onChange={setReservationSearch} /><SelectField name="reservationCabinFilter" label="Cabană" value={reservationCabin} options={[["", "Toate cabanele"], ...cabins.map((c) => [c.id, c.name] as [string, string])]} onChange={setReservationCabin} /><SelectField name="reservationStatusFilter" label="Stare" value={reservationStatus} options={[["", "Toate stările"], ...["PENDING", "CONFIRMED", "CHECKED_IN", "CHECKED_OUT", "OVERDUE", "CANCELLED", "REJECTED"].map((v) => [v, v] as [string, string])]} onChange={setReservationStatus} /><SelectField name="reservationSourceFilter" label="Sursă" value={reservationSource} options={[["", "Toate sursele"], ...["DIRECT", "MANUAL", "AIRBNB_ICAL"].map((v) => [v, v] as [string, string])]} onChange={setReservationSource} /></div><div className="mt-4 grid gap-3">{visibleReservations.map((reservation) => <ReservationCard key={reservation.id} row={reservation} boxes={boxes} messages={messages} stayRequests={stayRequests.filter((item) => item.reservationId === reservation.id)} request={request} onChanged={async () => { await refreshReservations(); await refreshOverview(); await loadStayRequests(); }} onError={setError} />)}{visibleReservations.length === 0 && <p className="notice">Nu există rezervări care să corespundă filtrelor și intervalului ales.</p>}</div></article>
      <div className="grid gap-5 lg:grid-cols-2"><article className="card p-5"><h2 className="text-lg font-bold">Adaugă rezervare manuală</h2><p className="text-sm text-stone-500">Rezervările manuale sunt confirmate imediat și verifică automat conflictele.</p><form className="mt-4 grid gap-3 sm:grid-cols-2" onSubmit={async (event) => {
        event.preventDefault(); setError(""); setNotice("");
        const data = new FormData(event.currentTarget);
        const payload = { cabinId: String(data.get("cabinId")), guestName: String(data.get("guestName")), guestEmail: String(data.get("guestEmail")), guestCount: Number(data.get("guestCount")), checkIn: new Date(String(data.get("checkIn"))).toISOString(), checkOut: new Date(String(data.get("checkOut"))).toISOString() };
        try {
          const idempotencyKey = await getReservationIdempotencyKey(payload.cabinId, payload);
          await request("reservations/manual", { method: "POST", headers: { "Idempotency-Key": idempotencyKey }, body: JSON.stringify(payload) });
          clearReservationIdempotencyKey(payload.cabinId, idempotencyKey);
          setNotice("Rezervarea manuală a fost creată.");
        } catch (reason) { setError(reason instanceof Error ? reason.message : "Rezervarea nu a putut fi creată."); return; }
        try { await load(); await refreshReservations(); }
        catch (reason) { setError(reason instanceof Error ? `Rezervarea a fost creată, dar calendarul nu s-a actualizat: ${reason.message}` : "Rezervarea a fost creată, dar calendarul nu s-a actualizat."); }
      }}><SelectField name="cabinId" label="Cabană" options={cabins.filter((c) => c.active).map((c) => [c.id, c.name])} /><Field name="guestName" label="Nume oaspete" /><Field name="guestEmail" label="Email oaspete" type="email" /><Field name="guestCount" label="Număr oaspeți" type="number" min="1" /><Field name="checkIn" label="Check-in" type="datetime-local" /><Field name="checkOut" label="Check-out" type="datetime-local" /><button className="button sm:col-span-2">Creează rezervarea</button></form></article>
        <article className="card p-5"><h2 className="text-lg font-bold">Blochează perioada</h2><form className="mt-4 grid gap-3" onSubmit={(e) => act(e, `calendar/blocks/cabins/${String(new FormData(e.currentTarget).get("cabinId"))}`, "POST", (d) => ({ startAt: new Date(String(d.get("startAt"))).toISOString(), endAt: new Date(String(d.get("endAt"))).toISOString(), reason: String(d.get("reason")) }))}><SelectField name="cabinId" label="Cabană" options={cabins.map((c) => [c.id, c.name])} /><div className="grid gap-3 sm:grid-cols-2"><Field name="startAt" label="Început" type="datetime-local" /><Field name="endAt" label="Sfârșit" type="datetime-local" /></div><Field name="reason" label="Motiv" /><button className="button">Salvează blocarea</button></form><div className="mt-4 grid gap-2">{blocks.map((block) => <div className="flex items-center justify-between rounded-lg bg-stone-50 p-3 text-sm" key={block.id}><span>{block.reason} · {new Date(block.startAt).toLocaleDateString("ro-RO")} – {new Date(block.endAt).toLocaleDateString("ro-RO")}</span><button className="text-red-700 underline" onClick={() => void run(`calendar/blocks/${block.id}/cabins/${block.cabinId}`, "DELETE").then(loadBlocks)}>Șterge</button></div>)}</div></article></div>
      <article className="card grid gap-4 p-5"><div><h2 className="text-lg font-bold">Hold temporar pentru cerere externă</h2><p className="text-sm text-stone-600">Ține perioada rezervată până la 24 de ore. Expirarea eliberează automat calendarul.</p></div><form className="grid gap-3 sm:grid-cols-2" onSubmit={async (event) => { event.preventDefault(); const form = event.currentTarget; const data = new FormData(form); try { await request("calendar/holds", { method: "POST", body: JSON.stringify({ cabinId: String(data.get("cabinId")), startAt: new Date(String(data.get("startAt"))).toISOString(), endAt: new Date(String(data.get("endAt"))).toISOString(), reason: String(data.get("reason")) }) }); form.reset(); await loadHolds(); await refreshReservations(); setNotice("Holdul temporar a fost creat."); } catch (error) { setError(error instanceof Error ? error.message : "Holdul nu a putut fi creat."); } }}><SelectField name="cabinId" label="Cabană" options={cabins.map((cabin) => [cabin.id, cabin.name])} /><Field name="reason" label="Motiv / referință cerere" /><Field name="startAt" label="Început" type="datetime-local" /><Field name="endAt" label="Sfârșit" type="datetime-local" /><button className="button sm:col-span-2">Creează hold (24 h)</button></form><div className="grid gap-2">{holds.map((hold) => <div key={hold.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg bg-stone-50 p-3 text-sm"><span>{cabins.find((cabin) => cabin.id === hold.cabinId)?.name} · {hold.reason} · expiră {new Date(hold.expiresAt).toLocaleString("ro-RO")}</span><button className="text-red-700 underline" onClick={() => void request(`calendar/holds/${hold.id}`, { method: "DELETE" }).then(loadHolds)}>Eliberează</button></div>)}{holds.length === 0 && <p className="notice">Nu există holduri active în perioada aleasă.</p>}</div></article>    </section>}

    {section === "availability-check" && property && <section className="mt-6 grid gap-5"><form className="card grid gap-4 p-5 sm:grid-cols-3" onSubmit={checkExternalAvailability}><SelectField name="externalCabinId" label="Cabană" options={cabins.filter((cabin) => cabin.active).map((cabin) => [cabin.id, cabin.name])} /><Field name="externalCheckIn" label="Check-in" type="date" /><Field name="externalCheckOut" label="Check-out" type="date" /><p className="text-sm text-stone-600 sm:col-span-2">Verifică rezervările, blocările interne și evenimentele iCal importate pentru fusul orar al proprietății.</p><button className="button self-end" disabled={checkingAvailability || cabins.length === 0}>{checkingAvailability ? "Se verifică…" : "Verifică disponibilitatea"}</button></form>{availabilityResult && <article className="card p-5"><h2 className="text-xl font-bold">{availabilityResult.cabinName}: {availabilityResult.reservations.length + availabilityResult.blocks.length + availabilityResult.holds.length + availabilityResult.events.length === 0 ? "Perioada pare liberă" : "Au fost găsite suprapuneri"}</h2><p className="mt-1 text-sm text-stone-600">{availabilityResult.checkIn} – {availabilityResult.checkOut}. Confirmă disponibilitatea cu sursa externă înainte de a promite rezervarea.</p><Rows rows={[...availabilityResult.reservations.map((row) => ({ ...row, source: "Rezervare" })), ...availabilityResult.blocks.map((row) => ({ ...row, source: "Blocare" })), ...availabilityResult.holds.map((row) => ({ ...row, source: "Hold" })), ...availabilityResult.events.map((row) => ({ ...row, source: "iCal" }))] as unknown as Row[]} empty="Nicio suprapunere găsită." fields={["source", "guestName", "reason", "summary", "checkIn", "checkOut", "startAt", "endAt", "status"]} /></article>}</section>}

        {section === "property" && property && <PropertyProfileForm property={property} onSave={saveProperty} />}

    {section === "cabins" && <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-2"><CabinForm onSave={createCabin} /><article className="card p-5"><h2 className="text-lg font-bold">Cabanele tale</h2><label className="field mt-3"><span>Selectează cabana pentru fotografii și tarife</span><select value={selectedCabin} onChange={(e) => setSelectedCabin(e.target.value)}>{cabins.map((c) => <option key={c.id} value={c.id}>{c.name}{c.active ? "" : " (inactivă)"}</option>)}</select></label><div className="mt-4 grid gap-2">{cabins.map((cabin) => <div key={cabin.id} className="flex items-center justify-between rounded-xl bg-stone-50 p-3"><div><strong>{cabin.name}</strong><p className="text-sm text-stone-500">Capacitate {cabin.capacity} · {cabin.active ? "Activă" : "Inactivă"}</p></div><div className="flex gap-3 text-sm"><button className="text-emerald-800 underline" onClick={() => setSelectedCabin(cabin.id)}>Gestionează</button>{cabin.active && <button className="text-red-700 underline" onClick={() => void run(`cabins/${cabin.id}/deactivate`, "POST").then(load)}>Dezactivează</button>}</div></div>)}</div></article></div>
      {selectedCabin && <><CabinForm key={selectedCabin} cabin={cabins.find((cabin) => cabin.id === selectedCabin)} onSave={(body) => updateCabin(selectedCabin, body)} /><article className="card p-5"><h2 className="text-lg font-bold">Fotografii pentru {cabins.find((c) => c.id === selectedCabin)?.name}</h2><CabinPhotoUpload onUpload={uploadPhoto} /><p className="mt-2 text-xs text-stone-500">Prima fotografie din ordine este imaginea principală. Poți reordona sau elimina imaginile.</p><div className="mt-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">{photos.map((photo, index) => <div key={photo.id} className="overflow-hidden rounded-xl border border-stone-200"><OwnerPhoto src={photo.url ?? `/api/cabins/${selectedCabin}/images/${photo.id}`} alt={photo.altText ?? `Fotografia ${index + 1}`} /><div className="flex items-center justify-between p-2 text-sm"><span>#{index + 1}</span><span className="flex gap-2"><button aria-label="Mută fotografia mai sus" disabled={index === 0} onClick={() => setPhotos((all) => { const next = [...all]; [next[index - 1], next[index]] = [next[index], next[index - 1]]; return next; })}>↑</button><button aria-label="Mută fotografia mai jos" disabled={index === photos.length - 1} onClick={() => setPhotos((all) => { const next = [...all]; [next[index + 1], next[index]] = [next[index], next[index + 1]]; return next; })}>↓</button><button className="text-red-700" onClick={() => void run(`cabins/${selectedCabin}/images/${photo.id}`, "DELETE").then(() => setPhotos((all) => all.filter((entry) => entry.id !== photo.id)))}>Șterge</button></span></div></div>)}</div>{photos.length > 0 && <button className="button button-secondary mt-4" onClick={() => void savePhotosOrder()}>Salvează ordinea</button>}</article></>}
    </section>}

    {section === "pricing" && <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-[360px_1fr]"><article className="card p-5"><h2 className="text-lg font-bold">Tarife pe cabană</h2><SelectField name="pricingCabin" label="Cabană" value={selectedCabin} options={cabins.map((c) => [c.id, c.name])} onChange={setSelectedCabin} /></article><form className="card grid gap-4 p-5 sm:grid-cols-2" onSubmit={(e) => act(e, `cabins/${selectedCabin}/pricing`, "PUT", (d) => ({ currency: String(d.get("currency")), baseNightPrice: Number(d.get("baseNightPrice")), weekendNightPrice: Number(d.get("weekendNightPrice")), cleaningFee: Number(d.get("cleaningFee")), extraGuestFee: Number(d.get("extraGuestFee")), includedGuests: Number(d.get("includedGuests")), minNights: Number(d.get("minNights")), longStayNights: d.get("longStayNights") ? Number(d.get("longStayNights")) : null, longStayDiscountPercent: Number(d.get("longStayDiscountPercent")), lastMinuteDays: d.get("lastMinuteDays") ? Number(d.get("lastMinuteDays")) : null, lastMinuteDiscountPercent: Number(d.get("lastMinuteDiscountPercent") || 0), gapMaxNights: d.get("gapMaxNights") ? Number(d.get("gapMaxNights")) : null, gapDiscountPercent: Number(d.get("gapDiscountPercent") || 0) }))}><h2 className="text-lg font-bold sm:col-span-2">Politica de preț</h2><Field name="currency" label="Monedă" defaultValue={pricing.currency ?? property?.currency ?? "EUR"} /><Field name="baseNightPrice" label="Tarif/noapte" type="number" min="0" step="0.01" defaultValue={pricing.baseNightPrice ?? "0"} /><Field name="weekendNightPrice" label="Tarif weekend" type="number" min="0" step="0.01" defaultValue={pricing.weekendNightPrice ?? "0"} /><Field name="cleaningFee" label="Taxă curățenie" type="number" min="0" step="0.01" defaultValue={pricing.cleaningFee ?? "0"} /><Field name="extraGuestFee" label="Taxă oaspete suplimentar" type="number" min="0" step="0.01" defaultValue={pricing.extraGuestFee ?? "0"} /><Field name="includedGuests" label="Oaspeți incluși" type="number" min="1" defaultValue={pricing.includedGuests ?? "2"} /><Field name="minNights" label="Minim nopți" type="number" min="1" defaultValue={pricing.minNights ?? "1"} /><Field name="longStayNights" label="Prag sejur lung" type="number" min="2" defaultValue={pricing.longStayNights ?? ""} /><Field name="longStayDiscountPercent" label="Discount sejur lung %" type="number" min="0" max="100" step="0.01" defaultValue={pricing.longStayDiscountPercent ?? "0"} /><Field name="lastMinuteDays" label="Ultim moment: cu cel mult X zile înainte" type="number" min="0" max="365" defaultValue={pricing.lastMinuteDays ?? ""} /><Field name="lastMinuteDiscountPercent" label="Discount ultim moment %" type="number" min="0" max="100" step="0.01" defaultValue={pricing.lastMinuteDiscountPercent ?? "0"} /><Field name="gapMaxNights" label="Perioadă liberă scurtă: cel mult X nopți" type="number" min="1" max="30" defaultValue={pricing.gapMaxNights ?? ""} /><Field name="gapDiscountPercent" label="Discount perioadă liberă %" type="number" min="0" max="100" step="0.01" defaultValue={pricing.gapDiscountPercent ?? "0"} /><p className="text-xs text-stone-500 sm:col-span-2">Se aplică doar cea mai mare reducere automată dintre sejur lung, ultim moment și perioadă liberă. O perioadă liberă este intervalul dintre două rezervări sau blocări; sejurul care o umple ignoră minimul de nopți.</p><button className="button sm:col-span-2" disabled={!selectedCabin}>Salvează tarifele</button></form></div><div className="grid gap-5 lg:grid-cols-2"><form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={async (e) => { e.preventDefault(); const d = new FormData(e.currentTarget); await run(`cabins/${selectedCabin}/seasons`, "POST", { name: String(d.get("name")), startDate: String(d.get("startDate")), endDate: String(d.get("endDate")), nightPrice: Number(d.get("nightPrice")), weekendNightPrice: d.get("weekendNightPrice") ? Number(d.get("weekendNightPrice")) : null, minNights: d.get("minNights") ? Number(d.get("minNights")) : null }); setSeasons(await request<Season[]>(`cabins/${selectedCabin}/seasons`)); }}><h2 className="text-lg font-bold sm:col-span-2">Adaugă sezon</h2><Field name="name" label="Nume" /><Field name="startDate" label="Început" type="date" /><Field name="endDate" label="Sfârșit" type="date" /><Field name="nightPrice" label="Tarif/noapte" type="number" min="0" step="0.01" /><Field name="weekendNightPrice" label="Tarif weekend" type="number" min="0" step="0.01" /><Field name="minNights" label="Minim nopți" type="number" min="1" /><button className="button sm:col-span-2">Adaugă sezon</button></form><article className="card p-5"><h2 className="text-lg font-bold">Sezoane active</h2><Rows rows={seasons} empty="Nu sunt definite perioade sezoniere." fields={["name", "startDate", "endDate", "nightPrice", "weekendNightPrice", "minNights"]} />{seasons.map((season) => <button key={season.id} className="mr-3 mt-3 text-sm text-red-700 underline" onClick={() => void run(`cabins/${selectedCabin}/seasons/${season.id}`, "DELETE").then(() => setSeasons((all) => all.filter((item) => item.id !== season.id)))}>Șterge {season.name}</button>)}</article></div></section>}

    {section === "payments" && <section className="mt-6 grid gap-5"><article className="card p-5"><h2 className="text-xl font-bold">Încasări înregistrate</h2><p className="text-sm text-stone-500">Înregistrare manuală pentru plăți offline. SmartKey nu procesează plăți online.</p><Rows rows={reservations} empty="Alege un interval care include rezervări." fields={["guestName", "cabinName", "totalPrice", "currency", "paymentStatus", "status"]} /></article><div className="grid gap-4">{reservations.filter((r) => r.status !== "REJECTED").map((reservation) => <PaymentPanel key={reservation.id} reservation={reservation} request={request} onChanged={refreshReservations} />)}</div></section>}

    {section === "expenses" && <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-[340px_1fr]"><form className="card grid gap-3 p-5" onSubmit={async (event) => { event.preventDefault(); const form = event.currentTarget; const data = new FormData(form); const result = await run("expenses", "POST", { cabinId: String(data.get("cabinId")), category: String(data.get("category")), description: String(data.get("description")), amount: Number(data.get("amount")), currency: String(data.get("currency")), spentAt: String(data.get("spentAt")) }); if (result) { form.reset(); await loadExpenses(); await refreshOverview(); } }}><h2 className="text-lg font-bold">Inregistreaza o cheltuiala</h2><SelectField name="cabinId" label="Cabana" options={cabins.map((cabin) => [cabin.id, cabin.name])} /><Field name="category" label="Categorie" placeholder="Curatenie, reparatii, utilitati" /><Field name="description" label="Detalii" /><Field name="amount" label="Suma" type="number" min="0.01" step="0.01" /><Field name="currency" label="Moneda" defaultValue={property?.currency ?? "EUR"} /><Field name="spentAt" label="Data cheltuielii" type="date" defaultValue={today} /><button className="button">Salveaza cheltuiala</button></form><article className="card p-5"><div className="flex flex-wrap justify-between gap-3"><div><h2 className="text-xl font-bold">Cheltuieli inregistrate</h2><p className="text-sm text-stone-500">Alege perioada si cabana din filtrele calendarului. Profitul net foloseste incasarile inregistrate minus cheltuieli in aceeasi moneda.</p></div><div className="flex gap-2"><button className="button button-secondary h-fit" onClick={() => void downloadReport()}>Exporta CSV</button><ReportPdfButton query={selectedRangeQuery()} onError={setError} /></div></div><Rows rows={expenses as unknown as Row[]} empty="Nu exista cheltuieli in perioada aleasa." fields={["spentAt", "cabinName", "category", "description", "amount", "currency"]} />{expenses.map((expense) => <button key={expense.id} className="mr-3 mt-3 text-sm text-red-700 underline" onClick={() => void run(`expenses/${expense.id}`, "DELETE").then(loadExpenses)}>Sterge {expense.category} - {expense.amount} {expense.currency}</button>)}</article></div></section>}

    {section === "devices" && <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-2"><KeyBoxPanel boxes={boxes} cabins={cabins} request={request} onBoxesChange={setBoxes} onShowHistory={async (boxId, kind) => setEvents(await request<Row[]>(`key-boxes/${boxId}/${kind}?limit=50`))} /><article className="card p-5"><h2 className="text-xl font-bold">Mesaje către oaspeți</h2><p className="mt-1 text-sm text-stone-500">Jurnalul expune status și metadate, fără corpul criptat sau PIN-uri.</p><Rows rows={messages} empty="Nu există mesaje în jurnal." fields={["type", "status", "scheduledAt", "sentAt", "attempts", "lastError"]} /><MessageTemplatesPanel templates={templates} request={request} onTemplatesChange={setTemplates} /></article></div><article className="card p-5"><h2 className="text-lg font-bold">Istoric selectat</h2><Rows rows={events} empty="Selectează evenimente, alerte sau comenzi de la un dispozitiv." fields={["eventType", "occurredAt", "status", "detail", "createdAt"]} /></article></section>}

    {section === "cleaning" && <section className="mt-6 grid gap-5"><ChecklistTemplateEditor cabins={cabins} request={request} /><article className="card p-5"><h2 className="text-xl font-bold">Sarcini de curatenie</h2><p className="mt-1 text-sm text-stone-600">Sarcinile se creeaza automat dupa confirmarea fizica a checkout-ului. Linkul pentru personal permite doar actualizarea starii acestei sarcini.</p>{cleaningTasks.length === 0 && <p className="notice mt-4">Nu exista sarcini de curatenie in perioada aleasa.</p>}<div className="mt-4 grid gap-3">{cleaningTasks.map((task) => <div key={task.id}><CleaningTaskCard task={task} request={request} onChanged={loadCleaning} onError={setError} /><details className="mt-2 rounded-xl border border-stone-200 p-3"><summary className="cursor-pointer text-sm font-semibold">Listă de verificare și fotografii · {task.cabinName}</summary><div className="mt-3"><TaskChecklistPanel taskId={task.id} base="cleaning/tasks" request={request} canDeletePhotos onError={setError} /></div></details></div>)}</div></article></section>}

    {section === "maintenance" && <section className="mt-6 grid gap-5"><form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={async (event) => { event.preventDefault(); const data = new FormData(event.currentTarget); const result = await run("maintenance/tickets", "POST", { cabinId: String(data.get("cabinId")), title: String(data.get("title")), category: String(data.get("category")), description: String(data.get("description")), cost: data.get("cost") ? Number(data.get("cost")) : null, currency: String(data.get("currency")), openedAt: String(data.get("openedAt")), contactId: data.get("contactId") ? String(data.get("contactId")) : null }); if (result) await loadMaintenance(); }}><h2 className="text-lg font-bold sm:col-span-2">Deschide tichet de mentenanta</h2><SelectField name="cabinId" label="Cabana" options={cabins.map((cabin) => [cabin.id, cabin.name])} /><Field name="title" label="Titlu" /><Field name="category" label="Categorie" placeholder="Instalatii, electric, mobilier" /><Field name="openedAt" label="Data" type="date" defaultValue={today} /><Field name="cost" label="Cost" type="number" min="0" step="0.01" /><Field name="currency" label="Moneda" defaultValue={property?.currency ?? "EUR"} /><label className="field"><span>Meseriaș (opțional)</span><select name="contactId" defaultValue=""><option value="">Fără meseriaș</option>{contacts.filter((contact) => contact.active).map((contact) => <option key={contact.id} value={contact.id}>{contact.name} ({contact.trade})</option>)}</select></label><TextField name="description" label="Descriere" /><button className="button sm:col-span-2">Salveaza tichetul</button></form><article className="card p-5"><h2 className="text-xl font-bold">Tichete si istoric</h2>{maintenanceTickets.length === 0 && <p className="notice mt-4">Nu exista tichete de mentenanta.</p>}{maintenanceTickets.map((ticket) => <details key={ticket.id} className="mt-3 rounded-xl border border-stone-200 p-4"><summary className="cursor-pointer font-bold">{ticket.cabinName} � {ticket.title} � {ticket.status}</summary><p className="mt-2 text-sm text-stone-600">{ticket.category} � {ticket.cost ?? 0} {ticket.currency} � {ticket.description}</p><form className="mt-3 grid gap-3 sm:grid-cols-3" onSubmit={async (event) => { event.preventDefault(); const data = new FormData(event.currentTarget); const result = await run(`maintenance/tickets/${ticket.id}`, "PATCH", { status: String(data.get("status")), description: String(data.get("description")), cost: data.get("cost") ? Number(data.get("cost")) : null, contactId: data.get("contactId") ? String(data.get("contactId")) : null }); if (result) await loadMaintenance(); }}><SelectField name="status" label="Stare" value={ticket.status} options={[["OPEN", "Deschis"], ["IN_PROGRESS", "In lucru"], ["RESOLVED", "Rezolvat"]]} /><Field name="cost" label="Cost" type="number" min="0" step="0.01" defaultValue={String(ticket.cost ?? "")} /><Field name="description" label="Descriere" defaultValue={ticket.description ?? ""} /><label className="field"><span>Meseriaș</span><select name="contactId" defaultValue={ticket.contactId ?? ""}><option value="">Fără meseriaș</option>{contacts.filter((contact) => contact.active || contact.id === ticket.contactId).map((contact) => <option key={contact.id} value={contact.id}>{contact.name} ({contact.trade})</option>)}</select></label><button className="button sm:col-span-3">Salveaza modificarea</button></form><button className="mt-3 text-sm text-emerald-800 underline" onClick={async () => setEvents(await request<Row[]>(`maintenance/tickets/${ticket.id}/history`))}>Afiseaza istoricul</button><Rows rows={events} empty="Selecteaza istoricul tichetului." fields={["action", "detail", "createdAt"]} /></details>)}</article></section>}

    {section === "pricing" && <div className="mt-6 grid gap-5"><ExtrasPanel cabins={cabins} request={request} /><CouponsPanel cabins={cabins} request={request} /></div>}
    {section === "incidents" && <IncidentsPanel cabins={cabins} contacts={contacts} request={request} />}
    {section === "deposits" && <SecurityDepositPanel reservations={reservations.map((item) => ({ ...item, cabinName: item.cabinName ?? cabins.find((cabin) => cabin.id === item.cabinId)?.name }))} request={request} />}
    {section === "recurring" && <RecurringTasksPanel cabins={cabins} contacts={contacts} currency={property?.currency ?? "EUR"} request={request} />}
    {section === "house-guide" && <HouseGuidePanel cabins={cabins} request={request} />}
    {section === "faq" && <FaqPanel request={request} />}
    {section === "contacts" && <TradeContactsPanel contacts={contacts} request={request} onChanged={loadContacts} />}
    {section === "team" && <section className="mt-6 grid gap-5"><form className="card grid gap-3 p-5 sm:grid-cols-3" onSubmit={async (event) => { event.preventDefault(); const data = new FormData(event.currentTarget); try { const invitation = await request<{ path: string }>("owner/team/invitations", { method: "POST", body: JSON.stringify({ email: String(data.get("email")), cabinId: String(data.get("cabinId")), permission: String(data.get("permission")) }) }); setStaffInviteLink(`${window.location.origin}${invitation.path}`); await loadTeam(); setNotice("Invitatia a fost creata. Trimite manual linkul persoanei."); } catch (error) { setError(error instanceof Error ? error.message : "Invitatia nu a putut fi creata."); } }}><h2 className="text-lg font-bold sm:col-span-3">Invita personal</h2><Field name="email" label="Email" type="email" /><SelectField name="cabinId" label="Cabana" options={cabins.map((cabin) => [cabin.id, cabin.name])} /><SelectField name="permission" label="Permisiune" options={[["CLEANING", "Curatenie"], ["RESERVATIONS", "Citire rezervari"]]} /><p className="text-sm text-stone-600 sm:col-span-2">SmartKey nu trimite invitatii prin email. Linkul apare o singura data si expira in 7 zile.</p><button className="button">Creeaza invitatia</button>{staffInviteLink && <label className="field sm:col-span-3"><span>Link privat de invitatie</span><input readOnly value={staffInviteLink} onFocus={(event) => event.currentTarget.select()} /></label>}</form><article className="card p-5"><h2 className="text-xl font-bold">Permisiuni active</h2>{team.grants.length === 0 && <p className="notice mt-3">Nu exista conturi de personal active.</p>}{team.grants.map((grant) => <div key={String(grant.id)} className="mt-3 flex flex-wrap items-center justify-between gap-3 rounded-lg bg-stone-50 p-3"><span>{String(grant.email)} � {String(grant.cabinName)} � {String(grant.permission)}</span><button className="text-sm text-red-700 underline" onClick={async () => { await request(`owner/team/grants/${String(grant.id)}`, { method: "DELETE" }); await loadTeam(); }}>Revoca accesul</button></div>)}</article><article className="card p-5"><h2 className="text-xl font-bold">Invitatii in asteptare</h2><Rows rows={team.invitations} empty="Nu exista invitatii active." fields={["email", "cabinName", "permission", "expiresAt"]} />{team.invitations.map((invitation) => <button key={String(invitation.id)} className="mr-3 mt-3 text-sm text-red-700 underline" onClick={async () => { await request(`owner/team/invitations/${String(invitation.id)}`, { method: "DELETE" }); await loadTeam(); }}>Revoca invitatia pentru {String(invitation.email)}</button>)}</article></section>}

    {section === "audit" && <section className="mt-6 grid gap-5"><article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-xl font-bold">Jurnal de audit</h2><p className="text-sm text-stone-600">Actiunile sensibile ale proprietarului, fara PIN-uri, parole sau corpuri de mesaje. Intervalul urmeaza filtrele calendarului.</p></div><button className="button button-secondary" onClick={() => void loadAudit()}>Reincarca</button></div><Rows rows={auditRows} empty="Nu exista actiuni in perioada selectata." fields={["createdAt", "action", "entityType", "entityId", "detail"]} /></article></section>}

    {section === "ical" && <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-2"><form className="card grid gap-3 p-5" onSubmit={async (e) => { e.preventDefault(); const d = new FormData(e.currentTarget); await run(`ical/import-feeds/cabins/${String(d.get("cabinId"))}`, "POST", { url: String(d.get("url")) }); await loadIcal(); }}><h2 className="text-lg font-bold">Importă calendar extern</h2><p className="text-sm text-stone-500">Feed-ul iCal este sincronizat automat; URL-ul nu este afișat ulterior.</p><SelectField name="cabinId" label="Cabană" options={cabins.map((c) => [c.id, c.name])} /><Field name="url" label="URL HTTPS iCal" type="url" placeholder="https://…" /><button className="button">Adaugă feed</button></form><article className="card p-5"><h2 className="text-lg font-bold">Export disponibilități</h2><SelectField name="exportCabin" label="Cabană" value={selectedCabin} options={cabins.map((c) => [c.id, c.name])} onChange={setSelectedCabin} /><p className="mt-3 text-sm text-stone-500">Linkul de export este un secret bearer. Este afișat doar la creare sau rotire.</p><button className="button mt-3" onClick={async () => { const result = await run<{ url?: string }>(`ical/export-feeds/cabins/${selectedCabin}`, "POST"); if (result?.url) setNotice(`Copiază acum linkul iCal: ${result.url}`); }}>Creează / rotește linkul</button><button className="button button-secondary ml-2 mt-3" onClick={() => void run(`ical/export-feeds/cabins/${selectedCabin}`, "DELETE")}>Revocă linkul</button></article></div><article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><h2 className="text-xl font-bold">Feed-uri de import</h2><button className="button button-secondary" onClick={() => void loadIcal()}>Reîncarcă</button></div><div className="mt-3 grid gap-2">{feeds.map((feed) => <div key={feed.id} className="flex flex-wrap items-center justify-between gap-3 rounded-xl bg-stone-50 p-3"><span>{cabins.find((c) => c.id === feed.cabinId)?.name} · {feed.enabled ? "Activ" : "Inactiv"} · ultima sincronizare: {feed.lastSyncedAt ?? "niciodată"}{feed.lastErrorCategory && ` · eroare: ${feed.lastErrorCategory}`}</span><span className="flex gap-3"><button className="text-emerald-800 underline" onClick={async () => { await run(`ical/import-feeds/${feed.id}/sync`, "POST"); await loadIcal(); }}>Sincronizează acum</button><button className="text-red-700 underline" onClick={() => void run(`ical/import-feeds/${feed.id}`, "DELETE").then(loadIcal)}>Elimină</button></span></div>)}</div><IcalEventsPanel events={importedEvents} cabins={cabins} request={request}
          stayRules={{ timezone: property?.timezone ?? "Europe/Bucharest", checkInTime: property?.checkInTime ?? "15:00", checkOutTime: property?.checkOutTime ?? "11:00" }}
          onChanged={async () => { setNotice("Modificările au fost salvate."); await loadIcal(); await refreshReservations(); }} /></article></section>}

    {section === "reports" && <section className="mt-6 grid gap-5"><div className="card grid gap-3 p-5 sm:grid-cols-[1fr_1fr_auto_auto]"><Field name="reportFrom" label="De la" type="date" value={from} onChange={setFrom} /><Field name="reportTo" label="Până la" type="date" value={to} onChange={setTo} /><button className="button self-end" onClick={async () => { await refreshOverview(); const query = selectedRangeQuery(); if (query) setReport(await request<Row>(`reports/summary?${query}`)); }}>Actualizeaza</button><button className="button button-secondary self-end" onClick={() => window.print()}>Save PDF</button></div><article id="owner-report-document" className="card p-5"><h2 className="text-xl font-bold">Valoare rezervări și încasări</h2><p className="mt-1 text-sm text-stone-500">Agregări din rezervările și încasările înregistrate. Fără estimări sintetice.</p><Rows rows={(report?.byCurrency as Row[]) ?? []} empty="Nu există activitate financiară în perioada aleasă." fields={["currency", "reservations", "booking_value", "collected"]} /><h3 className="mt-5 font-bold">Rezervări după status</h3><Rows rows={(report?.statuses as Row[]) ?? []} empty="Nu există rezervări în perioada aleasă." fields={["status", "count"]} /><h3 className="mt-5 font-bold">Indicatori pe cabana</h3><Rows rows={(report?.byCabin as Row[]) ?? []} empty="Nu exista date pentru cabane in perioada aleasa." fields={["cabinName", "currency", "reservations", "bookingValue", "collected", "expenses", "netProfit", "occupiedNights", "occupancyPercent", "averageNightlyRate", "averageStayNights"]} /><h3 className="mt-5 font-bold">Rezervari dupa sursa</h3><Rows rows={(report?.bySource as Row[]) ?? []} empty="Nu exista rezervari in perioada aleasa." fields={["source", "count"]} /><h3 className="mt-5 font-bold">Tendinta lunara</h3><Rows rows={(report?.monthly as Row[]) ?? []} empty="Nu exista rezervari in perioada aleasa." fields={["month", "currency", "reservations", "booking_value"]} /></article></section>}

    {section === "notifications" && <section className="mt-6 grid gap-5"><article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-xl font-bold">Notificări proprietar</h2><p className="text-sm text-stone-600">Cereri noi și alerte importante ale dispozitivelor. Emailul este livrat separat prin coada persistentă.</p></div><button className="button button-secondary" onClick={() => void loadNotifications().catch((e) => setError(e.message))}>Reîncarcă</button></div><p className="mt-4 text-sm font-semibold">Necitite: {ownerNotifications.unreadCount}</p><div className="mt-3 grid gap-3">{ownerNotifications.items.map((notification) => <article key={notification.id} className={`rounded-xl border p-4 ${notification.readAt ? "border-stone-200 bg-white" : "border-emerald-300 bg-emerald-50"}`}><div className="flex flex-wrap items-start justify-between gap-3"><div><h3 className="font-bold">{notification.title}</h3><p className="mt-1 text-sm text-stone-700">{notification.body}</p><p className="mt-2 text-xs text-stone-500">{new Date(notification.createdAt).toLocaleString("ro-RO")} · email: {notification.emailStatus}</p></div>{!notification.readAt && <button className="text-sm text-emerald-900 underline" onClick={async () => { await request(`owner/notifications/${notification.id}/read`, { method: "PATCH" }); await loadNotifications(); }}>Marchează ca citită</button>}</div></article>)}{ownerNotifications.items.length === 0 && <p className="notice">Nu există notificări.</p>}</div></article></section>}
  </main>;
}

function Field({ name, label, type = "text", min, max, step, defaultValue, value, onChange, placeholder }: { name: string; label: string; type?: string; min?: string; max?: string; step?: string; defaultValue?: string; value?: string; onChange?: (value: string) => void; placeholder?: string }) {
  return <div className="field"><label htmlFor={name}>{label}</label><input id={name} name={name} type={type} min={min} max={max} step={step} defaultValue={defaultValue} value={value} onChange={onChange ? (e) => onChange(e.target.value) : undefined} placeholder={placeholder} required={type !== "time" && type !== "number"} /></div>;
}

function TextField({ name, label, defaultValue = "" }: { name: string; label: string; defaultValue?: string }) {
  return <div className="field sm:col-span-2"><label htmlFor={name}>{label}</label><textarea id={name} name={name} rows={3} defaultValue={defaultValue} /></div>;
}

function SelectField({ name, label, options, value, onChange }: { name: string; label: string; options: [string, string][]; value?: string; onChange?: (value: string) => void }) {
  return <div className="field"><label htmlFor={name}>{label}</label><select id={name} name={name} value={value} onChange={onChange ? (e) => onChange(e.target.value) : undefined} required><option value="" disabled>Alege…</option>{options.map(([key, title]) => <option key={key} value={key}>{title}</option>)}</select></div>;
}

function Rows({ rows, empty, fields }: { rows: Row[]; empty: string; fields: string[] }) {
  if (!rows.length) return <p className="notice mt-3 text-sm">{empty}</p>;
  return <div className="mt-4 overflow-x-auto"><table className="w-full min-w-[600px] text-left text-sm"><thead><tr>{fields.map((field) => <th key={field} className="border-b border-stone-200 px-3 py-2 font-semibold">{field}</th>)}</tr></thead><tbody>{rows.map((row, index) => <tr key={String(row.id ?? index)}>{fields.map((field) => <td key={field} className="border-b border-stone-100 px-3 py-2">{formatValue(row[field])}</td>)}</tr>)}</tbody></table></div>;
}

function formatValue(value: unknown) {
  if (value == null || value === "") return "—";
  if (typeof value === "boolean") return value ? "Da" : "Nu";
  const stringValue = String(value);
  if (/\d{4}-\d\d-\d\dT/.test(stringValue)) return new Date(stringValue).toLocaleString("ro-RO");
  return stringValue;
}

function Checklist({ items, onSelect }: { items: [string, boolean][]; onSelect: (section: (typeof sections)[number][0]) => void }) {
  const keys: (typeof sections)[number][0][] = ["property", "cabins", "pricing", "property"];
  return <ul className="mt-4 grid gap-3">{items.map(([label, done], index) => <li key={label} className="flex items-center justify-between gap-2 text-sm"><span><span aria-hidden="true" className={done ? "text-emerald-700" : "text-amber-700"}>{done ? "✓" : "○"}</span> {label}</span>{!done && <button className="text-emerald-800 underline" onClick={() => onSelect(keys[index])}>Configurează</button>}</li>)}</ul>;
}

function ReservationCard({ row, boxes, messages, stayRequests, request, onChanged, onError }: { row: Reservation; boxes: Box[]; messages: Row[]; stayRequests: StayTimeRequest[]; request: <T,>(path: string, init?: RequestInit) => Promise<T>; onChanged: () => Promise<void>; onError: (message: string) => void }) {
  const [reason, setReason] = useState("");
  const [note, setNote] = useState(row.ownerNote ?? "");
  const [editing, setEditing] = useState(false);
  const [guestName, setGuestName] = useState(row.guestName);
  const [guestEmail, setGuestEmail] = useState(row.guestEmail);
  const [guestCount, setGuestCount] = useState(String(row.guestCount));
  const [checkIn, setCheckIn] = useState(new Date(row.checkIn).toISOString().slice(0, 16));
  const [checkOut, setCheckOut] = useState(new Date(row.checkOut).toISOString().slice(0, 16));
  const [deviceEvents, setDeviceEvents] = useState<Row[]>([]);
  const reservationBox = boxes.find((box) => box.slots.some((slot) => slot.cabinId === row.cabinId));
  const reservationSlot = reservationBox?.slots.find((slot) => slot.cabinId === row.cabinId);
  const reservationMessages = messages.filter((message) => message.reservationId === row.id);
  async function post(path: string, body?: unknown) {
    try { await request(path, { method: path.endsWith("/note") ? "PUT" : "POST", body: body === undefined ? undefined : JSON.stringify(body) }); await onChanged(); }
    catch (e) { onError(e instanceof Error ? e.message : "Operațiunea nu a reușit."); }
  }
  async function loadReservationEvents() {
    if (!reservationBox) return;
    try {
      const rows = await request<Row[]>(`key-boxes/${reservationBox.id}/events?limit=100`);
      const slotNumber = reservationBox.slots.find((slot) => slot.cabinId === row.cabinId)?.slotNumber;
      setDeviceEvents(rows.filter((event) => Number(event.slotNumber) === slotNumber));
    } catch (error) { onError(error instanceof Error ? error.message : "Evenimentele nu s-au putut încărca."); }
  }
  return <details className="rounded-xl border border-stone-200 p-4"><summary className="cursor-pointer"><span className="font-bold">{row.guestName}</span><span className="ml-2 text-sm text-stone-500">{row.cabinName} · {new Date(row.checkIn).toLocaleDateString("ro-RO")} – {new Date(row.checkOut).toLocaleDateString("ro-RO")} · {row.status}</span></summary><div className="mt-3 grid gap-3 text-sm sm:grid-cols-2"><p>Email: {row.guestEmail} · Oaspeți: {row.guestCount}</p><p>Plată: {row.paymentStatus} · {row.totalPrice ?? "Preț necalculat"} {row.currency ?? ""}</p>{["PENDING", "CONFIRMED"].includes(row.status) && <div className="sm:col-span-2"><button className="text-emerald-800 underline" onClick={() => setEditing(!editing)}>{editing ? "Închide editarea" : "Editează rezervarea"}</button>{editing && <form className="mt-3 grid gap-3 sm:grid-cols-2" onSubmit={async (event) => { event.preventDefault(); try { await request(`reservations/${row.id}`, { method: "PUT", body: JSON.stringify({ guestName, guestEmail, guestCount: Number(guestCount), checkIn: new Date(checkIn).toISOString(), checkOut: new Date(checkOut).toISOString() }) }); setEditing(false); await onChanged(); } catch (e) { onError(e instanceof Error ? e.message : "Modificarea nu a reușit."); } }}><Field name={`guest-${row.id}`} label="Nume" value={guestName} onChange={setGuestName} /><Field name={`email-${row.id}`} label="Email" type="email" value={guestEmail} onChange={setGuestEmail} /><Field name={`count-${row.id}`} label="Oaspeți" type="number" min="1" value={guestCount} onChange={setGuestCount} /><Field name={`in-${row.id}`} label="Check-in" type="datetime-local" value={checkIn} onChange={setCheckIn} /><Field name={`out-${row.id}`} label="Check-out" type="datetime-local" value={checkOut} onChange={setCheckOut} /><button className="button sm:col-span-2">Salvează modificările</button></form>}</div>}<div className="sm:col-span-2"><label className="field"><span>Notă internă</span><textarea value={note} onChange={(e) => setNote(e.target.value)} maxLength={2000} /></label><button className="button button-secondary mt-2" onClick={() => void post(`reservations/${row.id}/note`, { note })}>Salvează nota</button></div>{row.status === "PENDING" && <><button className="button" onClick={() => void post(`reservations/${row.id}/confirm`)}>Confirmă</button><div className="flex gap-2"><input aria-label="Motivul refuzului" className="min-w-0 flex-1 rounded-lg border p-2" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Motiv refuz" /><button className="button" disabled={!reason.trim()} onClick={() => void post(`reservations/${row.id}/reject`, { reason })}>Refuză</button></div></>}{["CONFIRMED", "CHECKED_IN", "OVERDUE", "PENDING"].includes(row.status) && <div className="flex gap-2 sm:col-span-2"><input aria-label="Motivul anulării" className="min-w-0 flex-1 rounded-lg border p-2" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Motiv anulare" /><button className="button button-secondary" disabled={!reason.trim()} onClick={() => void post(`reservations/${row.id}/cancel`, { reason })}>Anulează rezervarea</button></div>}<div className="sm:col-span-2"><h3 className="font-bold">Jurnal mesaje trimise</h3><Rows rows={reservationMessages as unknown as Row[]} empty="Nu exista mesaje programate sau trimise pentru rezervarea aceasta." fields={["type", "status", "scheduledAt", "sentAt", "attempts", "lastError"]} /></div>{reservationBox && <ReservationDeviceState online={reservationBox.online} firmwareVersion={reservationBox.firmwareVersion} keyState={reservationSlot?.keyState} doorState={reservationSlot?.doorState} />}{reservationBox && <div className="sm:col-span-2"><h3 className="font-bold">Istoricul cheii si al usii</h3><button className="mt-2 text-sm text-emerald-800 underline" onClick={() => void loadReservationEvents()}>Incarca evenimentele dispozitivului</button><Rows rows={deviceEvents} empty="Nu au fost incarcate evenimente pentru compartimentul rezervarii." fields={["type", "occurredAt", "slotNumber", "detail"]} /></div>}{["CONFIRMED", "CHECKED_IN", "OVERDUE"].includes(row.status) && <AccessCodePanel reservationId={row.id} status={row.status} request={request} />}{stayRequests.length > 0 && <div className="sm:col-span-2"><h3 className="font-bold">Cereri de check-in / check-out</h3><StayTimeRequestsPanel requests={stayRequests} request={request} onChanged={onChanged} onError={onError} /></div>}<div className="sm:col-span-2"><ReservationPricePanel reservation={row} request={request} onChanged={onChanged} /></div><PaymentPanel reservation={row} request={request} onChanged={onChanged} /><ReservationHistoryPanel reservationId={row.id} request={request} /><OnlineCheckInInfo reservationId={row.id} status={row.status} anonymized={row.anonymized} request={request} /><AnonymizeReservationButton reservationId={row.id} status={row.status} anonymized={row.anonymized} request={request} onChanged={onChanged} onError={onError} /></div></details>;
}

function CleaningTaskCard({ task, request, onChanged, onError }: { task: CleaningTask; request: <T,>(path: string, init?: RequestInit) => Promise<T>; onChanged: () => Promise<void>; onError: (message: string) => void }) {
  const [status, setStatus] = useState(task.status);
  const [note, setNote] = useState(task.ownerNote ?? "");
  const [shareLink, setShareLink] = useState("");
  async function save() {
    try { await request(`cleaning/tasks/${task.id}`, { method: "PATCH", body: JSON.stringify({ status, ownerNote: note }) }); await onChanged(); }
    catch (error) { onError(error instanceof Error ? error.message : "Salvarea nu a reușit."); }
  }
  async function share() {
    try {
      const result = await request<{ path: string }>(`cleaning/tasks/${task.id}/share-link`, { method: "POST" });
      setShareLink(`${window.location.origin}${result.path}`);
    } catch (error) { onError(error instanceof Error ? error.message : "Linkul nu s-a putut crea."); }
  }
  return <div className="grid gap-3 rounded-xl border border-stone-200 p-4 sm:grid-cols-[1fr_1fr_auto]"><div><strong>{task.cabinName} · {task.guestName}</strong><p className="text-sm text-stone-600">{new Date(task.scheduledAt).toLocaleString("ro-RO")}</p></div><label className="field"><span>Stare</span><select value={status} onChange={(event) => setStatus(event.target.value)}><option value="TO_CLEAN">De curățat</option><option value="IN_PROGRESS">În curs</option><option value="CLEAN">Curată</option></select></label><div className="flex flex-wrap items-end gap-3"><button className="button button-secondary" onClick={() => void share()}>Link pentru personal</button><button className="button" onClick={() => void save()}>Salvează</button></div><label className="field sm:col-span-3"><span>Notă internă</span><input value={note} maxLength={1000} onChange={(event) => setNote(event.target.value)} /></label>{shareLink && <label className="field sm:col-span-3"><span>Link privat, valabil 30 de zile</span><input readOnly value={shareLink} onFocus={(event) => event.currentTarget.select()} /></label>}</div>;
}
