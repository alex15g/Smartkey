# SMARTKEY -- MASTER PLAN (reminder de implementare)

Folosește acest document ca sursă de adevăr când implementezi. Lista completă de funcții, cu coduri și priorități, este în `SmartKey_Lista_functionalitati_v4.docx`. Când ceva intră în conflict, lista și acest plan au prioritate asupra amintirilor.

## 0. Ce construim, într-o frază

O platformă de administrare pentru cabane (apartamente, unități de cazare): site public de rezervări per proprietar, portal pentru proprietar (calendar, rezervări, tarife, mesaje, plăți, statistici), sincronizare de calendar iCal cu Airbnb, și self check-in printr-o cutie de chei cu ESP32 care verifică ridicarea și returnarea cheii, funcționează în mod degradat la pană de internet sau de curent și poate face poze la evenimente.

Statut: prototip educațional, nevalidat pe piață, un singur compartiment real, restul simulat.

## 1. Reguli care nu se negociază

1. Cutia rămâne încuiată în orice stare incertă. Singura excepție controlată este modul degradat (secțiunea 7).
2. Încuietoarea trebuie să fie **fail-secure** (rămâne încuiată fără curent). Tipul încuietorii se verifică înainte de montaj, prin măsurare.
3. Două rezervări active nu se suprapun niciodată (blocare + constrângere de excludere în PostgreSQL). Excepție: rezervările importate din iCal se marchează cu conflict, nu se resping.
4. Codurile de acces sunt două PIN-uri distincte, numerice, de 6 cifre, generate criptografic și stocate exclusiv ca HMAC-SHA256 cu secret din variabile de mediu; HMAC-ul include identificatorul canonic al dispozitivului. HMAC-ul care corespunde PIN-ului determină faza (`ARRIVAL` sau `DEPARTURE`), iar ferestrele temporale se pot suprapune. Pentru `CONFIRMED`, răspunsul API include `arrivalCode` și `departureCode`; este acceptat doar Arrival PIN. Pentru `CHECKED_IN`, răspunsul include `arrivalCode: null` și `departureCode`; este acceptat numai Departure PIN, imediat după confirmarea fizică prin `KEY_REMOVED`, inclusiv înainte de ora programată de checkout. Pentru `OVERDUE`, este acceptat numai Departure PIN până la `checkOut + departureGrace`. După `CHECKED_OUT` ambele coduri sunt invalide, iar la `CANCELLED` sunt revocate. Fiecare PIN este afișat o singură dată și consumat o singură dată.
5. Starea rezervării se schimbă doar după evenimentele fizice raportate de dispozitiv (KEY_REMOVED, KEY_RETURNED, DOOR_CLOSED).
6. Consumarea codului și crearea comenzii de deschidere se scriu în aceeași tranzacție (Transactional Outbox).
7. Fără secrete în cod. Fără stocarea codurilor în clar. Fără recunoaștere facială.
8. Camera face poze la evenimente, nu înregistrare continuă. Pozele se șterg automat.
9. Nu inventăm rezultate de test: capitolul de testare conține doar ce a rulat.
10. Explică fiecare modul în câteva rânduri (ce face, de ce, ce alternative erau), ca autorul să-l poată apăra la interviu.

## 2. Actori

Oaspete (fără cont, link unic și cod), Proprietar, Personal (roluri și permisiuni pe cabane), Administrator de platformă (P2), Dispozitiv (cutie, cameră), Sistem (joburi programate).

## 3. Fluxul complet

1. **Configurare:** proprietarul adaugă cabane (conținut, poze, facilități), tarife (sezoane, weekend, ședere minimă, reducere de ședere lungă, taxe, extra-uri), cutia și compartimentul fiecărei cabane, șabloane de mesaje, linkurile iCal.
2. **Rezervare directă:** oaspetele caută după date și persoane, vede prețul calculat, completează formularul, acceptă politica de anulare, alege metoda de plată (numerar, transfer, Revolut) și primește email de confirmare. Rezervarea primește stare de plată (neplătit, avans, plătit); proprietarul confirmă plata manual.
3. **Airbnb:** cererile rămân în Airbnb. Proprietarul folosește **verificatorul de cerere** (liber sau conflict), acceptă în Airbnb și adaugă rezervarea la noi (blochează imediat). Importul iCal (aprox. la 3 ore pe partea Airbnb) se potrivește cu rezervarea existentă după sursă și date, fără duplicat. Calendarul propriu se exportă prin iCal cu token secret. Conflictele dau alertă. Opțional: hold temporar cu expirare.
4. **Comunicarea cu oaspetele:** backend-ul programează D2–D5 prin outbox-ul de mesaje la confirmare; D4 livrează împreună codurile active, iar D5 este reminderul de plecare cu 24 de ore înainte și face referire la Departure PIN emis anterior. D6 este programat după tranziția efectivă în `CHECKED_OUT`, cu întârziere implicită de o oră, și solicită o recenzie. SMTP-ul real rămâne configurabil și nu a fost validat cu un furnizor real.
5. **Sosire:** oaspetele folosește Arrival PIN pentru ridicarea inițială a cheii. Numai după evenimentul fizic `KEY_REMOVED` procesat de backend rezervarea devine `CHECKED_IN`; din acel moment Departure PIN poate fi folosit.
6. **Early check-in și late check-out:** cerere din pagina rezervării, aprobare de proprietar, ajustarea ferestrei codurilor.
7. **Sejur:** alerte (TAMPER, dispozitiv offline, pană de curent, baterie scăzută, încercări greșite repetate).
8. **Plecare:** după `CHECKED_IN`, oaspetele poate folosi Departure PIN pentru checkout anticipat sau la ora planificată. Returnarea cheii cu acest PIN încheie definitiv șederea; pentru o plecare temporară, oaspetele păstrează cheia. `KEY_RETURNED` confirmat duce la `CHECKED_OUT`, poză și sarcină de curățenie. Dacă cheia nu revine până la `checkOut + departureGrace`, rezervarea devine `OVERDUE`; PIN-ul de plecare rămâne utilizabil numai până la acea limită.
9. **După:** mesaj de mulțumire și cerere de recenzie, statistici, costuri, profit net.

Stări rezervare: PENDING (cerere) → CONFIRMED → CHECKED_IN → CHECKED_OUT; ramuri CANCELLED, OVERDUE (se poate încheia în CHECKED_OUT). Stări plată: UNPAID, DEPOSIT_PAID, PAID.

**Mesaje D4–D6:** D4 comunică împreună Arrival PIN și Departure PIN, explică ridicarea inițială a cheii, checkout-ul anticipat și faptul că returnarea cheii încheie definitiv șederea. D5 este reminderul cu instrucțiuni de plecare cu 24 de ore înainte; face referire la Departure PIN deja primit, nu generează sau regenerează PIN-uri și așteaptă ca D4 să fie acceptat de serverul SMTP. D6 mulțumește pentru ședere și solicită o recenzie după confirmarea fizică a checkout-ului; întârzierea implicită este o oră și se poate configura. Nu există momentan o setare de URL de recenzie per proprietar, deci D6 nu include un URL. Backend-ul păstrează temporar mesajul randat, criptat cu AES-256-GCM; PIN-urile nu sunt stocate în clar. Implementarea și limitele operaționale sunt descrise în `messaging.md`.

## 4. Stack tehnic

| Strat                              | Tehnologie                                                                                                                               |
| :--------------------------------- | :--------------------------------------------------------------------------------------------------------------------------------------- |
| Backend                            | Java 21, Spring Boot 3 (monolit modular), Spring Security (JWT cu refresh și rotație), Spring Data JPA/Hibernate, Flyway, Maven, OpenAPI |
| Bază de date                       | PostgreSQL 16, extensia btree_gist (EXCLUDE pe interval), timestamptz în UTC                                                             |
| Mesagerie dispozitive              | Eclipse Mosquitto (MQTT, QoS 1, ACL, Last Will, retained), TLS dacă timpul permite                                                       |
| Frontend                           | Next.js, TypeScript, Tailwind CSS, Zustand; site public și portal în aceeași aplicație, cu rute separate                                 |
| Serviciu de detecție persoane (P2) | Python, model deja antrenat (OpenCV sau ONNX)                                                                                            |
| Stocare imagini (P1\*)             | Sistem de fișiere sau stocare compatibilă S3, cu job de ștergere                                                                         |
| Firmware                           | C, ESP-IDF 5.x, FreeRTOS, NVS, drivere GPIO, SPI, I2C                                                                                    |
| Teste                              | JUnit 5, Mockito, Testcontainers, ExecutorService (concurență), Unity (firmware pe PC), pytest + paho-mqtt (HiL), k6 (încărcare)         |
| Infra                              | Docker, Docker Compose, GitHub Actions; opțional Prometheus și Grafana, Redis, RabbitMQ                                                  |
| Simulator                          | Aplicație Java, același protocol MQTT, defecte injectabile (latență, pierdere, duplicare, deconectare, ușă blocată)                      |

## 5. Backend: module și mecanisme

**Module:** auth, property (proprietari, cabane, conținut), pricing (tarife și reguli), reservation (rezervări, hold, conflicte), payment, expense, access (coduri), device (cutii, comenzi, MQTT gateway), event (access_events), capture (poze), messaging (șabloane, programare, jurnal), ical (import/export), cleaning și maintenance, reporting, scheduler, audit, monitoring.

**Mecanisme cheie:**

- Rezervare: `SELECT ... FOR UPDATE` pe cabană (ordine consistentă a blocărilor) + `EXCLUDE USING gist (cabin_id WITH =, stay_period WITH &&)` pentru rezervările active.
- Idempotență: header `Idempotency-Key` pe creare rezervare, generare cod și acțiuni critice; răspunsul se salvează.
- Coduri: două valori one-time generate criptografic, stocate numai ca HMAC; HMAC-ul găsit determină explicit faza. În tranzacția care blochează cabana, rezervarea este blocată și verificată înainte de blocarea și consumarea fazei codului. Arrival PIN respectă fereastra de sosire; Departure PIN este permis numai după `CHECKED_IN`, până la `checkOut + departureGrace`. Marcajul fazei consumate se scrie atomic cu comanda `UNLOCK`; contorul de încercări și blocarea temporară rămân active.
- Outbox: tabel `outbox_events`; publisher îl citește și livrează (comenzi către MqttGateway, mesaje către canalul de email); reîncercări cu backoff; consumatori idempotenți.
- Joburi (sigure pe mai multe instanțe, `FOR UPDATE SKIP LOCKED` sau ShedLock): OVERDUE, mesaje programate, sincronizare iCal, expirare hold, ștergere poze, reîncărcare comenzi neconfirmate.
- iCal: import periodic, idempotent după UID extern, potrivire cu rezervări manuale, conflict marcat; export cu token secret per cabană.
- Pricing engine: calcul pe noapte din sezoane, weekend, ședere minimă, reducere de ședere lungă, taxe de curățenie și persoană în plus, extra-uri, cupoane, zile izolate, reducere de ultimă oră; răspunsul detaliat se afișează oaspetelui.
- Paginare keyset pe `access_events` (index pe `(occurred_at, id)`), validată prin EXPLAIN ANALYZE pe peste 1 milion de rânduri.
- Erori în format RFC 9457 (Problem Details). Rate limiting pe autentificare și pe acțiuni publice.
- Audit: jurnal pentru rezervări, tarife, plăți, deschideri manuale și de la distanță, coduri de rezervă.

## 6. Date (tabele principale)

users, refresh_tokens, properties, cabins, cabin_photos, seasons și pricing_rules, extras, coupons, reservations (sursă: DIRECT, MANUAL, AIRBNB_ICAL; external_uid; stay_period; status; payment_status; defalcarea prețului; conflict_flag), reservation_guests, holds, payments, expenses, access_codes (inclusiv coduri de rezervă), key_boxes, slots, device_commands, access_events, device_captures, rfid_cards, outbox_events, message_templates, message_log, ical_feeds, cleaning_tasks, checklists, maintenance_tickets, incidents, audit_log, idempotency_keys.

Constrângeri: EXCLUDE pe rezervări active, UNIQUE parțial pe `code_hmac` pentru coduri neconsumate, UNIQUE `(key_box_id, slot_number)`, UNIQUE `command_id`, UNIQUE `(source, external_uid)`.

### 6.1 Stage 3 progress

Stage 3 Batch 1 (3A + 3B) adds public property profiles, public cabin listing/detail and availability/search APIs, property-timezone quotes and booking input, explicit policy/payment snapshots, owner-scoped local image management, and the Next.js public guest website. The guest reservation page uses the existing opaque guest-link flow and never returns PINs. Public booking remains `PENDING` until owner confirmation, preserving D2 scheduling. Setup and current boundaries are documented in `docs/public-website.md`.

Batch 2 (3C + 3D: owner portal and end-to-end owner integration) is implemented and automated checks pass. The owner portal includes reservation/pricing/payment/device/iCal flows, an external availability checker, monthly and timeline calendars, reservation filters and event/message details, owner reports with occupancy/source/monthly metrics and CSV export, expenses, maintenance tickets, cleaning tasks and private cleaner links, staff invitations with cabin grants, staff-scoped views, an owner audit log, a dashboard with cabin states and recent alerts, and persistent in-app owner notifications. New booking requests and device alerts enter the owner notification email outbox transactionally; the portal supports read state and the dispatcher retries transient SMTP failures. Migration V27 and integration tests cover this extension; the email tests mock the sender. Manual acceptance against the owner portal remains for the user. Remaining Stage 3 work includes unimplemented public-site functions and broader P0 items outside this owner-portal batch. This progress note does not mark Stage 3 or the complete original P0 list finished.

## 7. Embedded

**Dispozitive**

| Dispozitiv                | Piese                                                                                                                                                                                                                                                                                                      | Rol                                                      |
| :------------------------ | :--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | :------------------------------------------------------- |
| Cutia (ESP32, 38 de pini) | Tastatură 3x4, încuietoare fail-secure comandată prin releu de 5 V (sau MOSFET verificat la 3,3 V), MC-38 (ușă), micro-switch cu rolă (cheie), RC522 (card personal), OLED SSD1306, senzor de vibrații sau contact pe capac (TAMPER), divizor pentru măsurarea tensiunii de rețea, buzzer sau LED opțional | Validare de coduri, deschidere, evenimente, mod degradat |
| Cameră (ESP32-CAM, P1\*)  | Modul de cameră, eventual IR, programator FTDI                                                                                                                                                                                                                                                             | Poză la semnal local sau la comandă                      |
| Alimentare                | Adaptor 19 V, XL4015 (12 V), LM2596 (5 V), siguranță, diodă flyback 1N5408, baterie de rezervă și încărcător, comutare automată                                                                                                                                                                            | Funcționare pe baterie la pană                           |

**Firmware (FreeRTOS):** sarcini separate pentru rețea (Wi-Fi și MQTT cu reconectare), tastatură (scanare și debouncing), senzori (întreruperi și debouncing), încuietoare (puls controlat, timeout), afișaj, monitorizarea alimentării, jurnal local. Comunicare prin cozi, resurse partajate cu mutex.

**Mașina de stări:** LOCKED → INPUT → VALIDATING → UNLOCKING → WAITING_DOOR_OPEN → WAITING_KEY_EVENT → WAITING_DOOR_CLOSE → LOCKED; plus ERROR, LOCKOUT, DEGRADED. După reboot: LOCKED. Logica FSM e separată de drivere și se testează pe PC cu Unity.

**Comunicare:** comenzi cu `command_id` și `expires_at`; dispozitivul ignoră duplicatele (id-uri recente în NVS) și comenzile expirate; confirmă cu ack.

**Mod degradat (P1):**

- Intră când pierde brokerul sau internetul; iese la reconectare.
- Validează local coduri pre-încărcate (rezervările următoarelor zile + coduri de rezervă), cu limitare de încercări, fereastră de timp și consumare locală.
- Datele de verificare ale codurilor sunt trimise de backend (hash cu sare, PBKDF2-HMAC-SHA256); dispozitivul nu deține secretul backend-ului. Protecția memoriei (flash encryption) este opțională; compromisul se documentează.
- Jurnal local în NVS; la reconectare se trimit evenimentele idempotent, iar backend-ul reconciliază.
- Codurile de rezervă: nelegate de rezervări, vizibile proprietarului, folosibile o dată, marcate „de verificat".
- Pană de curent: detectată prin măsurarea tensiunii; mesaj POWER_LOST dacă există conexiune; baterie scăzută; dacă routerul pică odată cu curentul, backend-ul vede doar offline cu cauză necunoscută (Last Will sau expirarea semnalului de prezență).

**Camera (P1\*):** declanșare locală de la cutie (semnal GPIO sau ESP-NOW) la DOOR_OPENED, KEY_REMOVED, KEY_RETURNED, TAMPER; poza se încarcă prin HTTP (POST multipart, cu token de dispozitiv, cu `event_id`), nu prin MQTT. Limite: vede doar persoanele din cadru la acel moment, imagine modestă noaptea, test doar pe persoane care știu și își dau acordul.

## 8. Contract MQTT

Prefix: `smartkey/devices/{deviceId}/`

| Topic    | Sens                         | Conținut                                                                                                                                             |
| :------- | :--------------------------- | :--------------------------------------------------------------------------------------------------------------------------------------------------- |
| scan     | dispozitiv → backend         | tip (CODE, RFID), valoare, timestamp                                                                                                                 |
| commands | backend → dispozitiv (QoS 1) | UNLOCK, DENY, SYNC_CODES, CAPTURE; `command_id`, `expires_at`, compartiment                                                                          |
| acks     | dispozitiv → backend         | `command_id`, rezultat (ACKED, FAILED)                                                                                                               |
| events   | dispozitiv → backend         | DOOR_OPENED, DOOR_CLOSED, KEY_REMOVED, KEY_RETURNED, SCAN_REJECTED, TAMPER, POWER_LOST, POWER_RESTORED, BATTERY_LOW, MODE_CHANGED, OFFLINE_CODE_USED |
| status   | dispozitiv → broker          | heartbeat, Last Will, retained (online sau offline), versiune firmware                                                                               |

Autentificare pe broker cu utilizator și parolă, ACL per dispozitiv. Comenzile și mesajele critice sunt idempotente.

> Actualizare 21 noiembrie 2026: contractul implementat diferă de tabelul de mai sus și este descris în `docs/mqtt-protocol.md` (sursa de adevăr pentru cod): ack `OK`/`REJECTED` (nu `ACKED`/`FAILED`), scanare `CODE` și `RFID` (RFID din CF28), `OFFLINE_CODE_USED` și `SYNC_CODES` cu verificatori PBKDF2 (H-3a), câmpul opțional `source` pe `UNLOCK` (OWNER/STAFF) și `slots` opțional în status (FN-22).

## 9. Frontend

**Site public:** pagina principală, pagina unei cabane (galerie, facilități, reguli, hartă), căutare, formular de rezervare, pagina rezervării (link unic: detalii, plată, anulare, instrucțiuni de sosire, cod, early și late), contact, ghid digital. Responsive, RO și EN (P1), SEO de bază.

**Portal:** tablou de bord „azi", calendar lunar și cronologie, rezervări, detaliul rezervării (plăți, coduri, mesaje, evenimente, poze, istoric), rezervare manuală, verificator Airbnb, conflicte, cabane (conținut), tarife și reguli, mesaje (șabloane și jurnal), plăți și rapoarte, cheltuieli și profit, chei și dispozitive (stare, istoric, coduri de rezervă), curățenie, mentenanță, echipă și audit, setări.

## 10. Testare și rezultate de măsurat

- Concurență: 20 de cereri simultane pentru aceleași date; două introduceri simultane ale aceluiași cod.
- Fiabilitate: comandă duplicată, ack pierdut, comandă expirată, dispozitiv deconectat și reconciliere (simulator și placă).
- Mod degradat: oprirea alimentării principale, pierderea conexiunii, cod pre-încărcat, cod de rezervă, sincronizare fără duplicate.
- Securitate: codul nu apare în clar, HMAC diferit cu alt dispozitiv, rotația refresh token, rate limiting.
- Performanță: keyset versus OFFSET pe peste 1 milion de rânduri; latența de la cod la deschidere.
- Firmware: FSM și debouncing pe PC (Unity); HiL cu pytest; măsurători electrice (resetări la comutarea bobinei).
- Camera (dacă se face): precizie și omisiuni pe un set de poze etichetate.
- Rezultatele merg în capitolul 5; cazurile planificate sunt în 4.6 și se extind cu cele noi.

## 11. Etape și criterii de ieșire

| Etapă            | Conținut                                                                  | Gata când                                             |
| :--------------- | :------------------------------------------------------------------------ | :---------------------------------------------------- |
| 1 (săpt. 1-2)    | Schemă, migrări, auth, cabane, tarife, rezervări, testele de concurență   | Testele de suprapunere trec, inclusiv cele concurente |
| 2 (3-4)          | Coduri, comenzi, outbox, simulator, flux complet de check-in și check-out | Demonstrația rulează cu simulatorul                   |
| 3 (5-6)          | Portal proprietar și site public                                          | Rezervare de la site până la cod, vizibilă în portal  |
| 4 (7)            | iCal, conflicte, verificator, mesaje programate, plăți, rapoarte          | Import și export funcționale, fără duplicate          |
| 5 (8-9)          | Firmware și hardware real (în paralel dacă piesele sosesc devreme)        | Cod valid pe tastatura fizică deschide încuietoarea   |
| 6 (10)           | Reziliență: curent, internet, mod degradat, coduri de rezervă             | Testele de întrerupere trec                           |
| punct de decizie | Nucleul P0 complet? Dacă da, urmează camera                               |                                                       |
| 7 (11)           | Cameră și detecție (dacă s-a decis), teste, măsurători, capitolele 5 și 6 | Rezultatele sunt scrise                               |
| 8 (12)           | Demonstrație, video, finisaje, README, eventual demo online               |                                                       |

## 12. Dezvoltări ulterioare

QR, agent WhatsApp, plăți cu card, API oficiale Airbnb și Booking.com, multi-tenant complet cu domenii proprii, încălzire programată, senzor de greutate, senzori de mediu, 4G, OTA, prețuri dinamice.

## 13. De verificat (lista „nu uita")

- Tipul încuietorii (fail-secure sau fail-safe, curent, timp de menținere). Fișa produsului nu a putut fi citită automat; trebuie verificată manual și prin măsurare.
- Curentul real al încuietorii, ca să se aleagă bateria și releul.
- Releul sau MOSFET-ul la comandă de 3,3 V.
- Priza adaptorului, tipul cablului USB, carcasa, balamalele, gheara de închidere, firele groase pentru alimentare.
- Suportul iCal al Booking.com (neverificat).
- Reguli legale: evidența oaspeților, taxe, facturare, camere video și protecția datelor.
- Un pilot real cu un proprietar sau o cabană, când prototipul e gata.
- Bibliografia: verifică linkurile și adaugă data accesării.

## 14. Reguli pentru asistentul AI la implementare

1. Lucrează pe etape; la finalul fiecărei etape: compilează, rulează testele, scrie o notă scurtă cu ce s-a făcut și cum se rulează.
2. Scrie testele pentru logica critică înainte sau odată cu codul.
3. Nu schimba contractul MQTT sau schema fără să actualizezi acest document și documentația.
4. Nu folosi secrete în cod; folosește variabile de mediu.
5. Nu declara că ceva funcționează dacă nu a fost rulat; spune ce nu s-a putut verifica.
6. Explică deciziile de proiectare pe scurt, ca autorul să le poată apăra.

## 15. Starea curentă a backend-ului de securitate și fiabilitate

| Funcționalitate | Stare în cod | Observații |
|:--|:--|:--|
| H2 | implementată | Ferestre fixe atomice în PostgreSQL, pentru mai multe instanțe. Login și refresh sunt limitate după IP și cont/token; register după IP; rezervările publice după IP și cabină; scanările după device și cabină. HTTP 429 include Problem Details și `Retry-After`. `X-Forwarded-For` este ignorat până când peer-ul TCP aparține unui CIDR configurat în `SMARTKEY_TRUSTED_PROXIES`. |
| H3 | parțial implementată | Rezervările publice și manuale acceptă `Idempotency-Key`; payload diferit produce 409, duplicate simultane returnează aceeași rezervare. Rezervările au și blocare pe cabină plus constrângere PostgreSQL EXCLUDE; PIN-urile sunt consumate atomic. Emiterea PIN-ului nu replay-uiește răspunsuri, deoarece ar afișa din nou secrete one-time; livrarea recuperabilă necesită proiectare separată. |
| H4 | implementată în backend, testare incompletă pe restart | Outbox persistent, commandId, expiresAt, 5 încercări cu ACK timeout de 15 secunde, deduplicare, heartbeat, Last Will, reconectare și ACK protejat cu lock. Categoria erorii de publish este persistată fără textul excepției. Testele verifică TTL, retry, ACK-uri duplicate și redelivery MQTT; nu există încă un test dedicat care oprește și repornește containerul Mosquitto. |
| H5 | implementată pentru comenzi și mesaje | `device_commands` rămâne outbox-ul comenzilor MQTT. `guest_messages` păstrează atomic programarea, jurnalul și payload-ul temporar criptat pentru email; dispatcher-ul folosește `FOR UPDATE SKIP LOCKED`, retry și lease de recuperare. PIN-urile nu sunt stocate în clar. |
| H6 | implementată pentru joburile existente | Overdue, offline watchdog, dispatch, retry și cleanup folosesc tranzacții și blocări/claim-uri de rând. Operațiile de update și ștergere sunt idempotente. Importul iCal (G1), digestul de plăți, anonimizarea, retenția dead-letter, ștergerea hold-urilor și sarcinile recurente rulează acum ca joburi planificate cu aceleași garanții (actualizat 21 noiembrie 2026). |
| H7 | implementată (S-3, 19 noiembrie 2026) | Consimțământ la rezervarea publică, anonimizare zilnică după perioada de retenție (365 de zile, valoare provizorie DEC-11) și endpoint pentru proprietar. Textul notei de confidențialitate necesită verificare juridică. |
| H8 | parțial implementată (verificare externă lipsă: CI nerulat pe GitHub, M-1) | GitHub Actions rulează testele și validarea Docker Compose; OpenAPI/Swagger este generat din Spring MVC. Testele validează migrările pe PostgreSQL 16 Testcontainers și MQTT pe Mosquitto izolat. Workflow-ul nu a fost executat de GitHub în acest workspace. |
| C3 | implementată anterior | Reemiterea revocă PIN-urile active și salvează noua pereche tranzacțional; testele Access acoperă ciclul de emitere și revocare. Idempotency-Key nu este activat pentru această rută din motivul H3. |
| C4 | implementată | Evenimentele fizice sincronizează cheia/ușa și rezervarea; evenimentele invalide sau întârziate sunt păstrate fără tranziții incorecte. |
| C5 | implementată | Istoricul include scanări acceptate fără PIN, respingeri și evenimente fizice; endpoint-ul proprietar suportă keyset pagination cu `(occurredAt, eventId)` și indexuri compuse. |
| C6 | parțial implementată | Alertele pentru TAMPER, offline, comandă eșuată, acces blocat și cheie nereturnată sunt evenimente de istoric vizibile proprietarului. Email/SMS/push și mesaje D1–D6 sunt în afara pachetului funcționalităților de alertare. |
| C7 | implementată | Statusul include online/offline, `lastSeenAt`, firmware și mode; heartbeat, Last Will și watchdog actualizează starea. |

Rate limiting folosește baza existentă pentru consistență între instanțe și nu adaugă Redis. Identificatorii de IP, cont, token, cabină, chei idempotente și fingerprints folosesc HMAC-SHA256 cu purpose separat, derivat din pepper-ul de acces existent. Curățarea ferestrelor expirate rulează la cinci minute; înregistrările de idempotency sunt păstrate 24 de ore.

H2–H8 și C3–C7 sunt priorități din lista originală, nu declarații că fiecare flux extern/hardware este deja verificat. Înainte de hardware real, configurează utilizatori/ACL per dispozitiv și TLS pe broker; brokerul anonim din Compose rămâne exclusiv pentru development.

### Pasul 7 — Messaging & Automated Guest Communication

D1–D6 și D8–D9 sunt implementate în backend. D1 oferă șabloane implicite și editabile per proprietar, cu substituție allowlist și escaping HTML. D2–D5 sunt salvate împreună cu confirmarea sau modificarea rezervării; D6 este creat la evenimentul de checkout confirmat. Mesajele folosesc deduplicare pe rezervare, tip și revizie. D5 are programare implicită cu 24 de ore înainte, iar D6 la o oră după checkout. D8 folosește intervale și timezone configurabile. D9 expune statusul, numărul de încercări, ora programată și categoria de eroare sanitizată. Un job periodic revendică mesajele cu `SKIP LOCKED`, aplică retry cu backoff și limită configurabilă și recuperează rândurile `PROCESSING` după lease.

Mesajul randat este protejat cu AES-256-GCM; cheia dedicată vine din `SMARTKEY_MESSAGE_ENCRYPTION_KEY`. Ciphertext-ul este eliminat după acceptarea SMTP de către server, anulare sau expirare. SMS și WhatsApp nu sunt implementate. D10 are un adaptor SMTP configurabil, însă testele folosesc sender mock; autentificarea și livrarea printr-un furnizor real nu au fost validate. `SENT` înseamnă acceptat de serverul SMTP, nu livrat în inbox. D11 (previzualizarea mesajului) rămâne în afara scope-ului acestui pas.
