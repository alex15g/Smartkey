# SmartKey – raport de performanță (CT15)

Măsurători din 21 noiembrie 2026, rulate local (**TESTED LOCALLY**), nu pe un server de producție. Toate cifrele de mai jos
sunt copiate din rezultatele brute (`perf/results/`, ignorate de Git) produse de scripturile din [`perf/`](../perf/README.md);
nimic nu este estimat. Reproducerea este descrisă în `perf/README.md`.

## 1. Rezumat

| # | Constatare | Dovadă |
|---|---|---|
| 1 | Paginarea keyset `(occurred_at, id)` **există** pe istoricul cutiei (`GET /api/key-boxes/{id}/events` și `/alerts`) și indexurile compuse există (V14). | `DeviceEventRepository`, `KeyBoxService.events`, V14 |
| 2 | Predicatul din cod, `occurred_at < :at or (occurred_at = :at and id < :id)`, **nu este folosit de PostgreSQL ca interval de index**: planul este un `Index Scan` cu `Filter`, care parcurge și respinge toate rândurile dinaintea cursorului. Costul crește liniar cu adâncimea, aproape ca la OFFSET (245 ms față de 277 ms la poziția 590 000). | §3, tabelul A |
| 3 | Aceeași paginare scrisă ca *row value* `(occurred_at, id) < (:at, :id)` folosește indexul ca `Index Cond` și rămâne **constantă**: 0,08–0,2 ms la orice adâncime, 53 de buffere. | §3, tabelul A |
| 4 | Prin API, pe 1 000 000 de evenimente (un singur utilizator, fără încărcare), pagina de la adâncimea 990 000 durează 389 ms (mediană) față de 2,1 ms pentru prima pagină. | §4.2, rularea C |
| 5 | Sub concurență (30 VU) paginile adânci blochează și paginile superficiale: pool-ul de conexiuni și cele 2 CPU ale bazei de date se ocupă cu interogările lente. Pragul p95 < 200 ms al istoricului **nu a fost atins** în nicio rulare cu 30 VU. | §4.2, rulările A și B |
| 6 | Citirile publice (listă, detaliu, calendar, căutare) și cotațiile de preț: p95 sub 100 ms la 1 174 req/s, 0 erori. | §4.1 |
| 7 | Rezervări publice concurente: niciun conflict nedetectat. După 1 295 de rezervări create și 10 947 de refuzuri 409, în baza de date nu există nicio pereche de rezervări active suprapuse, iar slotul "fierbinte" a fost creat o singură dată. | §4.3 |

Concluzia 2 contrazice formularea din `SMARTKEY_MASTER_PLAN.md` (liniile 72 și 197) și din `FEATURE_AUDIT.md` (C5), care descriu
paginarea keyset ca fiind validată prin `EXPLAIN ANALYZE`. **Corectată prin P-1 (aprobat de utilizator): cele două interogări folosesc acum comparația pe tuplu; cifrele "înainte" și "după" sunt în §7.** Constatările 2–5 de mai sus descriu starea *dinainte* de P-1.

## 2. Mediu și metodologie

| Element | Valoare |
|---|---|
| Gazdă | Intel Core Ultra 7 258V (8 nuclee, 8 fire), 31,5 GB RAM, Windows 11 Home 10.0.26200 |
| Docker | Docker Desktop 29.9.2, 8 CPU și 16 GB alocate mașinii virtuale |
| PostgreSQL | 16.15 (`postgres:16-alpine`), `shared_buffers` 128 MB, `work_mem` 4 MB (valorile implicite), datele în memorie (`tmpfs`) |
| Backend | jar construit din arborele de lucru, JRE `eclipse-temurin` 21.0.13, profil `demo`, MQTT oprit, pool Hikari implicit (10 conexiuni, nesetat explicit) |
| Limite container | bază de date: 2 CPU, 2 GB; backend: 2 CPU, 1 GB; k6 pe aceeași gazdă, fără limită |
| k6 | `grafana/k6:1.0.0` (go1.24.2), în rețeaua Docker a stack-ului, direct pe `smartkey-perf-backend:8080` |
| Date benchmark SQL | `device_events` cu 1 000 000 de rânduri pe 5 cutii (cutia 1: 599 858 de rânduri, din care 30 094 alerte), 24 de luni, seed determinist (`setseed(0.42)`) |
| Date stack k6 | 10 cabane într-o proprietate, 4 303 de rezervări (360 trecute și 70 viitoare pe cabană), o cutie cu 1 000 000 de evenimente (aprox. 5 % alerte) |

Metodă:

- fiecare interogare EXPLAIN rulează de trei ori, se raportează a treia (cache cald); `EXPLAIN (ANALYZE, BUFFERS)`, timpii sunt `Execution Time`;
- k6: 15 s de creștere, pauza principală, 10 s de scădere; "mediană" = p50; throughput = cereri totale / durata totală a rulării (inclusiv rampele);
- pragurile inițiale (D8) au fost păstrate neschimbate: p95 < 300 ms pentru citiri publice și rezervări, p95 < 200 ms pentru istoric, erori < 1 % (fără 429 intenționate);
- o primă rulare a scenariului 01, făcută prin portul publicat de Docker Desktop (`host.docker.internal`), a avut 38 de cereri cu status 0 (`dial: i/o timeout`) la începutul rampei. Cauza era proxy-ul de porturi, nu backendul, așa că rularea a fost **aruncată** și scenariile s-au mutat în rețeaua Docker a stack-ului. Cifrele de mai jos sunt cele din rularea curată.

## 3. Keyset față de OFFSET (`EXPLAIN (ANALYZE, BUFFERS)`)

Interogările sunt cele ale istoricului unei cutii, `limit 50`, ordonate `occurred_at desc, id desc`. Trei forme:

- **OFFSET**: `limit 50 offset N`;
- **keyset (OR)**: exact predicatul din `DeviceEventRepository.findPageBefore`;
- **keyset (row value)**: `(occurred_at, id) < (:at, :id)`.

### Tabelul A – toate evenimentele cutiei (599 858 de rânduri)

| Poziția paginii | OFFSET | keyset (OR, ca în cod) | keyset (row value) |
|---|---|---|---|
| 0 (prima pagină) | 0,035 ms, 53 buffere | – (același query) 0,057 ms | – |
| 1 000 | 0,390 ms, 1 063 buffere | 0,345 ms, 1 063 buffere | 0,199 ms, 53 buffere |
| 50 000 | 23,941 ms, 50 510 buffere | 20,302 ms, 50 510 buffere | 0,081 ms, 54 buffere |
| 300 000 | 136,665 ms, 302 755 buffere | 123,696 ms, 302 755 buffere | 0,108 ms, 53 buffere |
| 590 000 | 276,666 ms, 593 756 buffere (+1 645 citite) | 244,739 ms, 593 797 buffere | 0,092 ms, 53 buffere |

Planul formei OR: `Index Scan using device_events_box_cursor_idx`, `Index Cond: (key_box_id = ...)` și `Filter: (occurred_at < ... OR (occurred_at = ... AND id < ...))`,
`Rows Removed by Filter` = poziția paginii (de exemplu 300 000). Planul row value: `Index Cond: (key_box_id = ... AND ROW(occurred_at, id) < ROW(...))`.
Timpii de planificare sunt sub 0,2 ms în toate cazurile.

### Tabelul B – doar alertele (`type in (...)`, 30 094 de rânduri)

| Poziția paginii | OFFSET | keyset (OR, ca în `findAlertsBefore`) |
|---|---|---|
| 0 | 0,397 ms, 1 175 buffere | – |
| 1 000 | 11,328 ms, 20 708 buffere | 9,896 ms, 20 708 buffere |
| 10 000 | 19,044 ms, 11 205 buffere (`Bitmap Heap Scan` + `top-N heapsort`) | 83,816 ms, 199 715 buffere (`Index Scan` + `Incremental Sort`) |
| 25 000 | 22,019 ms, 11 205 buffere (sortare pe disc: `external merge`, 2 520 kB) | 199,233 ms, 499 075 buffere |

La alerte, planificatorul alege alt plan pentru OFFSET (bitmap + sortare), care la adâncime este mai rapid decât forma OR a keyset-ului. Forma row value nu era în prima rulare a
benchmark-ului; a fost adăugată pentru P-1 și măsurată în §7.

### Utilizarea indexurilor după benchmark

| Index | Scanări | Dimensiune |
|---|---|---|
| `device_events_alert_cursor_idx` | 117 | 96 MB |
| `device_events_box_cursor_idx` | 43 | 72 MB |
| `idx_device_events_box_time` | 19 | 50 MB |
| `device_events_pkey` | 0 | 37 MB |

Tabelul are 91 MB. `idx_device_events_box_time` (V8) este prefix al lui `device_events_box_cursor_idx`, dar **nu este neutilizat**: planificatorul îl alege pentru interogările pe alerte
(`type in (...)` nu permite ordonarea direct din `device_events_alert_cursor_idx`) și pentru o parte din măsurătorile OFFSET/OR. Ștergerea lui nu este justificată de aceste date (decizia D6 rămâne: nu se șterge).

## 4. Teste de încărcare (k6)

### 4.1 Citiri publice – `01-public-availability.js` (50 VU, 2 min)

Mix: 15 % listă de cabane, 10 % detaliu, 35 % calendar de disponibilitate (31 de zile), 40 % căutare.

| Metrică | Valoare |
|---|---|
| Cereri | 170 154 |
| Throughput | 1 173,6 req/s |
| Erori (status neașteptat) | 0,00 % |
| Latență totală (mediană / p95 / p99 / max) | 23,7 / 96,3 / 123,1 / 287,2 ms |

| Endpoint | mediană | p95 | p99 | prag p95 < 300 ms |
|---|---|---|---|---|
| `GET .../cabins` | 36,4 ms | 101,5 ms | 152,4 ms | OK |
| `GET .../cabins/{id}` | 20,2 ms | 92,5 ms | 116,0 ms | OK |
| `GET .../cabins/{id}/availability` | 21,1 ms | 93,0 ms | 114,1 ms | OK |
| `GET .../search` | 23,9 ms | 97,0 ms | 127,6 ms | OK |

### 4.2 Istoric evenimente – `02-event-history.js`

O cutie cu 1 000 000 de evenimente. Cursorii sunt citiți din baza de date de `stack.ps1`; fiecare iterație cere o pagină (50 de rânduri) la o adâncime aleasă aleatoriu,
75 % `/events` și 25 % `/alerts`. Prag: p95 < 200 ms.

**Rularea C – 1 VU, toate adâncimile (2 min): latența fără concurență**, 1 470 de cereri, 10,1 req/s, 0 erori.

| Adâncime | `/events` mediană | `/events` p95 | `/events` p99 |
|---|---|---|---|
| 0 | 2,1 ms | 2,9 ms | 3,8 ms |
| 1 000 | 2,8 ms | 3,7 ms | 4,2 ms |
| 10 000 | 6,6 ms | 7,9 ms | 8,3 ms |
| 50 000 | 22,0 ms | 28,9 ms | 32,1 ms |
| 250 000 | 99,2 ms | 114,7 ms | 127,9 ms |
| 500 000 | 196,4 ms | 236,8 ms | 246,4 ms |
| 990 000 | 388,6 ms | 435,1 ms | 459,6 ms |

| Adâncime | `/alerts` mediană | `/alerts` p95 | `/alerts` p99 |
|---|---|---|---|
| 0 | 2,8 ms | 3,6 ms | 4,3 ms |
| 1 000 | 11,6 ms | 15,4 ms | 17,9 ms |
| 10 000 | 83,3 ms | 105,4 ms | 111,1 ms |
| 25 000 | 205,5 ms | 241,7 ms | 246,3 ms |
| 49 000 | 3,8 ms | 4,6 ms | 5,0 ms |

(la 49 000 din aproximativ 50 000 de alerte, în urma cursorului rămân puțin peste o pagină de rânduri, de aceea interogarea este rapidă.)
Creșterea este liniară cu adâncimea, în concordanță cu tabelul A. Pragul de 200 ms este depășit de `/events` de la aproximativ 500 000 de rânduri și de `/alerts` la 25 000.

**Rularea B – 30 VU, adâncime maximă 10 000 (1 min)**: 11 612 cereri, 136,2 req/s, 0 erori; mediană 118,8 ms, p95 617,7 ms, p99 897,4 ms.
Pe `/events`: adâncimea 0: 105,4 / 309,3 / 491,3 ms; 1 000: 107,1 / 314,0 / 487,4 ms; 10 000: 163,9 / 376,4 / 507,4 ms (mediană / p95 / p99).
Pe `/alerts`: adâncimea 0: 107,0 / 301,8 / 466,4 ms; 1 000: 192,8 / 405,0 / 594,8 ms; 10 000: 693,9 / 1 004,4 / 1 200,5 ms.
Prima pagină durează 2 ms singură, dar 105 ms mediană sub 30 VU: cererile așteaptă în coadă după cele cu pagini adânci. **Pragul nu a fost atins.**

**Rularea A – 30 VU, toate adâncimile (2 min)**: 1 942 de cereri, 13,3 req/s, 0 erori; mediană 1 817,9 ms, p95 4 707,7 ms, p99 5 812,1 ms, maxim 7 918,9 ms.
La adâncimea 990 000, `/events`: 4 502,4 / 6 196,0 / 7 298,2 ms; la adâncimea 0: 1 311,0 / 2 903,0 / 3 759,4 ms. **Pragul nu a fost atins.**
Throughput-ul scade de 10 ori față de rularea B, pentru că interogările adânci ocupă cele 2 CPU ale bazei de date și cele 10 conexiuni ale pool-ului.

Rulările k6 nu izolează singure cauza: legătura cu predicatul OR rezultă din tabelul A (aceeași interogare, același plan, același cost la aceeași adâncime). Rulările de mai sus sunt cele *dinainte* de P-1; rulările "după" sunt în §7.

### 4.3 Rezervări concurente – `03-booking-stress.js` (40 VU, 1 min)

Două scenarii în paralel: cotații de preț (`GET /api/public/cabins/{id}/quote`) și rezervări publice (`POST /api/public/properties/{slug}/reservations`).
20 % din încercările de rezervare vizează același sejur (aceeași cabană, aceleași date); cel mult unul poate reuși.

| | (a) limite implicite (10 pe IP/min, 5 pe cabană/min) | (b) limite ridicate (1 000 000) |
|---|---|---|
| Cereri | 104 695 | 30 181 |
| Throughput | 1 231,9 req/s | 355,1 req/s |
| Latență totală (mediană / p95 / p99) | 15,5 / 77,3 / 94,3 ms | 91,9 / 214,8 / 309,9 ms |
| Cotații (mediană / p95 / p99) | 16,6 / 80,1 / 97,3 ms | 84,6 / 197,4 / 288,5 ms |
| Rezervări (mediană / p95 / p99) | 14,5 / 74,5 / 89,5 ms | 101,5 / 284,5 / 376,0 ms |
| 201 create | 18 | 1 277 |
| 409 conflict | 2 | 10 945 |
| 429 limitate | 55 465 | 0 |
| Status neașteptat | 0 | 0 |
| Sejur fierbinte: 201 / 409 | 1 / 2 | 0 / 2 506 |
| Praguri | toate OK | toate OK (rezervări p95 284,5 ms față de pragul 300 ms) |

Observații:

- (a) demonstrează protecția: din 55 485 de încercări de rezervare, 55 465 au primit 429; latența rezervărilor din (a) este cea a unui refuz de rate limit, nu a unei rezervări;
- (b) măsoară baza de date și blocarea cabanei. Sejurul fierbinte fusese deja creat în (a), de aceea în (b) toate cele 2 506 încercări au primit 409; în total, în cele două rulări, sejurul a fost creat exact o dată;
- cele 10 945 de conflicte din (b) includ 2 506 încercări pe sejurul fierbinte; restul (aproximativ 8 400) vin din calendarul care se umple (1 277 de sejururi de 2–3 nopți pe 10 cabane și 365 de zile), nu din erori;
- verificare directă în baza de date după ambele rulări: 0 perechi de rezervări active suprapuse pe aceeași cabană; 1 295 de rezervări `Perf Guest` (18 + 1 277) cu 1 295 de sejururi distincte; exact un rând pe sejurul fierbinte.

## 5. Limite ale măsurătorilor

- o singură mașină, k6 și stack-ul pe aceeași gazdă; cifrele sunt relative, nu o garanție pentru un server;
- datele sunt sintetice: o singură proprietate cu 10 cabane și o cutie cu 1 000 000 de evenimente, distribuție uniformă în timp;
- pool-ul Hikari (10 conexiuni) și limita de 2 CPU pentru baza de date influențează pragul de saturare; nu s-au variat;
- un singur set de rulări pe scenariu, fără repetări și fără intervale de încredere; diferențele de câteva procente nu sunt semnificative;
- latența de la cod la deschidere (firmware) și rularea a două instanțe de backend nu fac parte din CT15 (rămân în T-4/H-2);
- tabelul B nu include forma row value (măsurată doar în §7); rulările §4.2 sunt cele dinainte de P-1;
- în §7 stack-ul a fost reconstruit și reîncărcat cu date (aceleași scripturi și volum, dar o instanță nouă, cu alte identificatoare și alte valori aleatorii), iar portul gazdei a fost 18080 în loc de 8080 (8080 nu era disponibil pe gazdă); k6 rulează tot în rețeaua stack-ului, deci portul nu influențează cifrele.

## 6. Decizii deschise pentru utilizator

1. **Interogările keyset din `DeviceEventRepository`** (`findPageBefore`, `findAlertsBefore`): **rezolvat prin P-1** (comparație pe tuplu, HQL 6, fără schimbarea contractului REST); vezi §7.
2. **Denumirea `access_events`** din Master Plan nu există în schemă: istoricul de acces este `device_events` (V8). `access_attempts` (V6) are doar indexul `(cabin_id, attempted_at)` și nicio paginare.
3. **Pragurile D8** au fost lăsate neschimbate; decizia utilizatorului: pragul de 200 ms pentru istoric rămâne. După P-1 este atins în toate rulările (§7).

## 7. Înainte vs. După optimizarea P-1

**Modificarea** ([`DeviceEventRepository`](../src/main/java/com/smartkey/device/domain/DeviceEventRepository.java)): în `findPageBefore` și `findAlertsBefore`, predicatul
`e.occurredAt < :beforeAt or (e.occurredAt = :beforeAt and e.id < :beforeId)` a devenit `(e.occurredAt, e.id) < (:beforeAt, :beforeId)`. Rămâne HQL (Hibernate 6.6 traduce comparația pe tuplu în `ROW(occurred_at, id) < ROW(...)` pentru PostgreSQL); nu a fost nevoie de `nativeQuery`, care ar fi cerut legarea manuală a enum-ului `EventType`.
Semnăturile metodelor, `KeyBoxService`, controllerul și contractul REST sunt neschimbate. Ordinea (`order by occurred_at desc, id desc`) este aceeași.

**Teste** (**TESTED LOCALLY**): `mvn test -Dtest=KeyBoxControllerIntegrationTest,SimulatedKeyBoxTest` — 11 + 14 teste, 0 eșecuri. Am adăugat testul
`alertCursorWalksEveryAlertOnceEvenWhenTimestampsAreEqual` (3 alerte cu același `occurred_at` + una mai veche, parcurse pagină cu pagină, `limit=1`, prin cursor): fiecare alertă apare exact o dată, în total 4. Testul existent acoperea doar o pagină pe `/events`.
Suita completă nu a fost rulată în această etapă.

### 7.1 EXPLAIN (ANALYZE) – aceeași rulare de benchmark, 1 000 000 de rânduri

Execution Time, a treia rulare (cache cald). "OR" = forma dinainte de P-1; "tuplu" = forma de acum.

| Interogare | Poziție | OR (înainte) | Tuplu (după) |
|---|---|---|---|
| Toate evenimentele | 1 000 | 0,443 ms | 0,072 ms |
| Toate evenimentele | 50 000 | 23,868 ms | 0,067 ms |
| Toate evenimentele | 300 000 | 134,818 ms | 0,097 ms |
| Toate evenimentele | 590 000 | 251,860 ms | 0,084 ms |
| Doar alertele | 1 000 | 9,388 ms | 0,402 ms |
| Doar alertele | 10 000 | 83,411 ms | 0,393 ms |
| Doar alertele | 25 000 | 204,711 ms | 0,546 ms |

- evenimente: forma tuplu are `Index Cond: (key_box_id = ... AND ROW(occurred_at, id) < ROW(...))` pe `device_events_box_cursor_idx`, fără `Rows Removed by Filter`;
- alerte: forma tuplu folosește `device_events_box_cursor_idx` cu aceeași `Index Cond` pe tuplu (la poziția 1 000, `idx_device_events_box_time` cu `occurred_at <= ...`), iar `type in (...)` rămâne `Filter` care respinge între 920 și 1 100 de rânduri, față de 20 519–495 856 în forma OR (buffere: 982–1 161, față de aproximativ 20 000–499 000);
- alerte: forma tuplu a fost măsurată pentru prima dată aici (nu exista în CT15); la alerte filtrul pe tip rămâne, dar nu mai crește cu adâncimea;
- valorile OR diferă cu câteva procente de cele din §3 (de exemplu 251,9 ms față de 244,7 ms la 590 000): variație între rulări (două rulări ale benchmark-ului).

### 7.2 k6 – `02-event-history.js` prin API (1 000 000 de evenimente, aceeași configurație, pragul p95 < 200 ms)

**1 VU, toate adâncimile (2 min)** – 57 291 de cereri, 0 erori, toate pragurile OK. Mediană / p95 ms:

| Adâncime | `/events` înainte | `/events` după | `/alerts` înainte | `/alerts` după |
|---|---|---|---|---|
| 0 | 2,1 / 2,9 | 1,8 / 3,6 | 2,8 / 3,6 | 2,7 / 4,5 |
| 1 000 | 2,8 / 3,7 | 1,9 / 3,6 | 11,6 / 15,4 | 3,0 / 4,7 |
| 10 000 | 6,6 / 7,9 | 1,9 / 3,5 | 83,3 / 105,4 | 2,9 / 4,9 |
| 25 000 | – | – | 205,5 / 241,7 | 2,9 / 4,6 |
| 50 000 | 22,0 / 28,9 | 1,9 / 3,5 | – | – |
| 250 000 | 99,2 / 114,7 | 1,9 / 3,6 | – | – |
| 500 000 | 196,4 / 236,8 | 1,9 / 3,6 | – | – |
| 990 000 | 388,6 / 435,1 | 1,9 / 3,5 | – | – |

Înainte: 1 470 de cereri în 2 min (10,1 req/s, latența creștea cu adâncimea, deci iterațiile erau mai lente); după: 394,5 req/s. Latența nu mai depinde de adâncime.

**30 VU**, `limit=50`, 75 % `/events` și 25 % `/alerts`:

| Rulare | Cereri | Throughput | Erori | Mediană / p95 / p99 (total) | Prag 200 ms |
|---|---|---|---|---|---|
| înainte – toate adâncimile, 2 min | 1 942 | 13,3 req/s | 0 % | 1 817,9 / 4 707,7 / 5 812,1 ms | **nu a fost atins** |
| după – toate adâncimile, 2 min | 170 837 | 1 176,5 req/s | 0 % | 13,2 / 66,5 / 79,5 ms | **atins** (toate adâncimile; `/events` 12,7 / 65,8 / 78,7; `/alerts` 14,9 / 68,3 / 81,4 ms) |
| înainte – adâncime maximă 10 000, 1 min | 11 612 | 136,2 req/s | 0 % | 118,8 / 617,7 / 897,4 ms | **nu a fost atins** |
| după – adâncime maximă 10 000, 1 min | 104 546 | 1 227,0 req/s | 0 % | 11,9 / 63,7 / 74,9 ms | **atins** (`/events` 11,4 / 63,0 / 73,8; `/alerts` 13,4 / 65,7 / 77,0 ms) |

La 30 VU, la adâncimea 990 000, `/events` durează acum 12,6 / 65,6 / 78,2 ms (mediană / p95 / p99), față de 4 502,4 / 6 196,0 / 7 298,2 ms înainte; la alerte, adâncimea 25 000: 15,3 / 68,2 / 80,3 ms, față de mediana de 205,5 ms cu 1 VU.
Latența de aproximativ 65 ms p95 la 30 VU este acum cea a cozii de cereri pe un backend cu 2 CPU (k6 pe aceeași gazdă), identică la toate adâncimile; nu mai este legată de paginare.

### 7.3 Ce nu s-a verificat

- o singură rulare pe scenariu, fără repetări sau intervale de încredere; stack-ul "după" este o instanță nouă, cu date generate din aceleași scripturi, deci cursoarele nu sunt aceleași rânduri ca "înainte";
- scenariile 01 și 03 nu au fost rulate din nou (interogările lor nu au fost modificate);
- `idx_device_events_box_time`: neschimbat (D6); planificatorul îl mai alege la alerte pentru poziții mici;
- nu s-a rulat suita completă de teste, doar `KeyBoxControllerIntegrationTest` și `SimulatedKeyBoxTest`;
- nu s-a testat pe un server real și nu s-a variat pool-ul Hikari.
