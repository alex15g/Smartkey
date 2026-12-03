# protocolul mqtt smartkey

contractul dintre backend si cutie (esp32 sau simulator). orice schimbare aici se face intai in document.

## topicuri
`{id}` este `deviceId`-ul cutiei, doar litere, cifre, `-` si `_`.

| topic | cine publica | cine asculta | qos | retained |
|:--|:--|:--|:--|:--|
| `smartkey/devices/{id}/scan` | cutia | backend | 1 | nu |
| `smartkey/devices/{id}/commands` | backend | cutia | 1 | nu |
| `smartkey/devices/{id}/acks` | cutia | backend | 1 | nu |
| `smartkey/devices/{id}/events` | cutia | backend | 1 | nu |
| `smartkey/devices/{id}/status` | cutia (si broker-ul prin last will) | backend | 1 | da |

cutia se aboneaza doar la propriul topic `commands`. backend-ul se aboneaza la `smartkey/devices/+/{scan|acks|events|status}`.
ambele parti folosesc sesiune persistenta (`cleanSession=false`) cu `clientId` stabil, ca mesajele qos 1 sa astepte la broker cat timp un capat e cazut.

## reguli generale
- json utf-8, campuri in camelCase, timpuri in iso 8601 UTC (`2026-11-12T10:00:00Z`)
- campurile necunoscute sunt ignorate (compatibilitate in viitor)
- orice mesaj de la cutie are `messageId` (uuid nou la fiecare mesaj). backend-ul il retine si ignora duplicatele
- orice comanda de la backend are `commandId` (uuid). cutia retine id-urile primite: la o comanda repetata nu face actiunea a doua oara, doar trimite din nou ack-ul
- orice comanda are `expiresAt`. cutia refuza (`REJECTED`, motiv `expired`) o comanda expirata. un unlock intarziat nu se executa niciodata. Singura exceptie este `TIME` (vezi "ora cutiei"), care nu este o actiune si nu primeste ack

## cutie spre backend

### scan: cineva a introdus un cod
```json
{ "messageId": "6f1c...", "slot": 1, "code": "123456", "scannedAt": "2026-11-12T10:00:00Z" }
```
cutia nu stie cabana, doar compartimentul. backend-ul gaseste cabana din compartiment.

codul de scanare este unul dintre cele doua coduri numerice de 6 cifre emise separat pentru sosire si plecare; fiecare este one-time si legat criptografic de cabana si device-ul asociat.

#### scan cu card rfid de personal (CF28, C9)
```json
{ "messageId": "6f1c...", "type": "RFID", "slot": 1, "uid": "04A1B2C3", "scannedAt": "2026-11-12T10:00:00Z" }
```
- `type` este optional: lipsa lui sau `CODE` inseamna scanarea unui cod, exact ca inainte (compatibil cu un firmware care nu il trimite). `RFID` cere `uid` si nu foloseste `code`; o valoare necunoscuta face mesajul ilizibil
- `uid` este uid-ul cardului in hexazecimal, 8 pana la 20 de caractere (4 pana la 10 octeti), litere mari sau mici
- cardul se verifica numai cand cutia este conectata; un card nu se verifica local si nu face parte din lista `SYNC_CODES`, deci in modul degradat deschiderea se face cu coduri de rezerva
- uid-ul este tratat ca un secret: backend-ul il compara numai prin HMAC cu o cheie secreta, nu il stocheaza, nu il logheaza si nu il pastreaza in `device_dead_letters`


### ack: raspuns la o comanda
```json
{ "messageId": "a02b...", "commandId": "94d6...", "status": "OK", "reason": null, "at": "2026-11-12T10:00:01Z" }
```
`status`: `OK` sau `REJECTED` (cu `reason`).

### event: s-a intamplat ceva fizic
```json
{ "messageId": "c3d4...", "type": "KEY_REMOVED", "slot": 1, "occurredAt": "2026-11-12T10:00:05Z", "detail": null }
```
`slot` lipseste la evenimentele cutiei intregi.

| type | slot | efect in backend |
|:--|:--|:--|
| `DOOR_OPENED` | da | usa devine OPEN. Daca la momentul `occurredAt` cutia era `ONLINE`: fara un unlock recent (2 minute) apare imediat `UNAUTHORIZED_DOOR_OPEN`. Daca era `DEGRADED`: deschiderea trebuie sa urmeze unui `OFFLINE_CODE_USED` al aceluiasi compartiment (vezi "deschideri in modul degradat") |
| `DOOR_CLOSED` | da | usa devine CLOSED; daca cheia este deja IN_BOX, o rezervare CHECKED_IN sau OVERDUE trece in CHECKED_OUT |
| `KEY_REMOVED` | da | cheia WITH_GUEST, rezervarea confirmata care ruleaza trece in CHECKED_IN. Acceptat doar cu usa OPEN (sau UNKNOWN, cutie fara raport de usa); cu usa CLOSED starea nu se schimba si apare alerta `KEY_STATE_CONFLICT`. Un KEY_REMOVED repetat cand cheia este deja WITH_GUEST ramane doar in istoric |
| `KEY_RETURNED` | da | se aplica doar daca starea anterioara a cheii este WITH_GUEST (apoi cheia este IN_BOX); altfel evenimentul ramane in istoric si nu schimba starea. Rezervarea trece in CHECKED_OUT numai cand cheia este IN_BOX si usa este CLOSED, indiferent de ordinea KEY_RETURNED / DOOR_CLOSED; cu usa OPEN sau UNKNOWN ramane CHECKED_IN (sau OVERDUE) pana la DOOR_CLOSED |
| `SCAN_REJECTED` | da | doar istoric |
| `TAMPER` | nu | istoric + alerta |
| `POWER_LOST` | nu | istoric + alerta |
| `POWER_RESTORED` | nu | istoric |
| `BATTERY_LOW` | nu | istoric + alerta |
| `MODE_CHANGED` | nu | `detail` = `ONLINE` sau `DEGRADED`, schimba modul cutiei daca nu exista o informatie mai noua (vezi "modul cutiei"); optional `previousMode` = modul de dinainte (vezi mai jos). `ONLINE` inchide jurnalul offline si decide deschiderile din modul degradat ramase fara cod |
| `OFFLINE_CODE_USED` | da | cutia raporteaza ca un cod offline a deschis compartimentul cat timp era fara legatura (vezi sectiunea de mai jos) |

#### campuri optionale `late` si `previousMode` (etapa 7b, aprobate de utilizator la 2 decembrie 2026)
```json
{ "messageId": "c3d4...", "type": "MODE_CHANGED", "occurredAt": "2026-11-12T10:00:05Z",
  "detail": "DEGRADED", "previousMode": "ONLINE", "late": true }
```
- `late` (`true`/`false`, la orice eveniment al cutiei): `true` inseamna ca evenimentul a fost inregistrat cat timp cutia nu era `ONLINE` si este trimis dupa ce s-a intamplat. `occurredAt` ramane momentul real al evenimentului, niciodata momentul trimiterii
- `previousMode` (`ONLINE`/`DEGRADED`, doar la `MODE_CHANGED`): modul de dinainte; `detail` ramane modul nou, exact ca inainte
- ambele sunt optionale si raman compatibile in ambele sensuri: lipsa lor inseamna `late` = `false` si `previousMode` necunoscut; un camp necunoscut in plus este ignorat
- backend (migrarea V44): `late` se salveaza la fiecare eveniment trimis de cutie (`device_events.late`, implicit `false`, deci si randurile vechi apar `false`); `previousMode` se salveaza doar la `MODE_CHANGED` si doar daca este exact `ONLINE` sau `DEGRADED`, altfel ramane `null` fara sa respinga evenimentul. Ambele apar in `GET /api/key-boxes/{id}/events` si `/alerts` (`late`, `previousMode`). Evenimentele create de server au `late` = `false`. Copia din `device_dead_letters` le pastreaza. Backend: IMPLEMENTED, TESTED LOCALLY
- firmware esp32 (etapa 7b): le trimite pe ambele, IMPLEMENTED, TESTED ON THE BOARD (2 decembrie 2026)
- `late` este informativ: backend-ul nu decide nimic dupa el; modul de la un moment dat se afla din intervalele `MODE_CHANGED`, dupa `occurredAt`

`detail` este păstrat numai pentru `MODE_CHANGED` când valoarea este exact `ONLINE` sau `DEGRADED`. Singura altă valoare este `OFFLINE`, pusă de server (nu de cutie) pe `UNAUTHORIZED_DOOR_OPEN` pentru o deschidere din modul degradat (V44). Pentru orice alt tip de eveniment sau valoare, istoricul păstrează tipul și identificatorii evenimentului, iar `detail` este `null`. Valorile istorice arbitrare sunt eliminate de migrarea V12. Detaliul nu este inclus în loguri.

#### modul cutiei: cea mai noua informatie castiga
- modul cutiei (`key_boxes.mode`) vine din doua surse: evenimentul `MODE_CHANGED` (momentul este `occurredAt`) si campul `mode` din status (momentul este `at`). Backend-ul tine si momentul ultimei informatii (`key_boxes.mode_changed_at`, V44)
- o informatie mai veche decat cea stiuta nu schimba modul: un heartbeat retained vechi sau un `MODE_CHANGED` intarziat raman doar istoric. La timp egal se aplica ultima sosita
- un status fara `at` (firmware-ul il omite cat timp nu are ora) conteaza ca informatie de la momentul sosirii, pe ceasul backend-ului. Nu a fost nevoie de schimbare de contract

### status: heartbeat
trimis la conectare si la fiecare 30 de secunde, retained.
```json
{ "online": true, "firmware": "1.0.0", "mode": "ONLINE", "at": "2026-11-12T10:00:00Z" }
```
last will al cutiei (publicat de broker daca legatura cade fara goodbye):
```json
{ "online": false }
```
daca nu vine nimic 90 de secunde, backend-ul marcheaza cutia offline singur (o cutie fara curent nu apuca sa trimita last will).

#### snapshot al senzorilor la conectare (FN-22, optional)
status-ul trimis la conectare si la reconectare poate contine starea curenta a senzorilor fiecarui compartiment:
```json
{ "online": true, "firmware": "1.0.0", "mode": "ONLINE", "at": "2026-11-12T10:00:00Z",
  "slots": [ { "slot": 1, "doorOpen": false, "keyPresent": true } ] }
```
- `slots` este optional. Fara el, status-ul se trateaza exact ca inainte (compatibil cu un firmware care nu il trimite)
- `slot` este numarul compartimentului, ca in restul contractului. `doorOpen` si `keyPresent` sunt `true`/`false`; `null` sau lipsa inseamna senzor absent si starea acelui camp nu se atinge
- heartbeat-ul periodic (la 30 de secunde) nu contine `slots`; astfel urmatorul heartbeat inlocuieste si mesajul retained care avea snapshot-ul
- ordinea la reconectare: cutia trimite intai evenimentele tinute offline, apoi status-ul cu snapshot. Snapshot-ul descrie starea de dupa acele evenimente
- `at` este obligatoriu cand exista `slots`. Snapshot-ul se aplica doar daca `at` este la cel mult `heartbeat-timeout` (90 s) fata de ceasul backend-ului, in ambele sensuri. Un status retained vechi, primit de backend la o reabonare dupa repornire, nu mai schimba nimic
- pentru fiecare compartiment si fiecare categorie (usa, cheie), snapshot-ul se ignora daca backend-ul are deja un eveniment din acea categorie cu `occurredAt` mai nou decat `at`
- o lista cu mai mult de 64 de intrari se ignora in intregime; un compartiment necunoscut se ignora (doar log)
- efect in backend, in aceeasi tranzactie cu heartbeat-ul:
  - stare necunoscuta (`UNKNOWN`) si snapshot cunoscut: starea se completeaza, fara eveniment sau alerta
  - stare cunoscuta egala cu snapshot-ul: nimic
  - stare cunoscuta diferita (o schimbare fizica pe care backend-ul nu a primit-o ca eveniment): starea slotului se corecteaza si se inregistreaza o singura data per compartiment si snapshot evenimentul `SLOT_STATE_RECONCILED` (cu `occurredAt = at`, `detail` null), alerta si notificare pentru proprietar
- reconcilierea nu schimba niciodata starea rezervarii; doar `KEY_REMOVED`, `KEY_RETURNED` si `DOOR_CLOSED` o pot muta. Consecinta: daca snapshot-ul pune cheia `IN_BOX` cat timp o sedere este `CHECKED_IN`, urmatorul `DOOR_CLOSED` poate finaliza check-out-ul dupa regula obisnuita
- `SLOT_STATE_RECONCILED` conteaza la regula de evenimente vechi pentru ambele categorii: un eveniment de usa sau cheie cu `occurredAt` mai vechi decat snapshot-ul, sosit dupa el, ramane doar in istoric

## backend spre cutie

### commands
```json
{ "commandId": "94d6...", "type": "UNLOCK", "slot": 1, "phase": "ARRIVAL",
  "issuedAt": "2026-11-12T10:00:00Z", "expiresAt": "2026-11-12T10:01:30Z" }
```
```json
{ "commandId": "77aa...", "type": "DENY", "slot": 1, "reason": "DENIED",
  "issuedAt": "2026-11-12T10:00:00Z", "expiresAt": "2026-11-12T10:01:30Z" }
```
| type | campuri | actiune |
|:--|:--|:--|
| `UNLOCK` | `slot`, `phase` (`ARRIVAL` sau `DEPARTURE`) sau `source` (`OWNER` sau `STAFF`) | deblocheaza compartimentul |
| `DENY` | `slot`, `reason` (`DENIED` sau `LOCKED_OUT`) | ramane blocat, afiseaza motivul |
| `SYNC_CODES` | `version`, `codes` | inlocuieste lista de coduri offline a cutiei (vezi sectiunea de mai jos) |
| `CAPTURE` | rezervat | camera (pas viitor) |
| `TIME` | `epochSeconds` | ora backend-ului pentru o cutie fara SNTP; fara `expiresAt`, fara ack, qos 0 (vezi "ora cutiei") |

### unlock initiat de proprietar (FN-18, C10)
```json
{ "commandId": "5be1...", "type": "UNLOCK", "slot": 1, "source": "OWNER",
  "issuedAt": "2026-11-19T10:00:00Z", "expiresAt": "2026-11-19T10:01:30Z" }
```
- `source` este optional si are o singura valoare, `OWNER`; lipseste la unlock-ul cauzat de un cod al oaspetelui. Un unlock `OWNER` nu are `phase` (nu consuma niciun cod)
- cutia il trateaza ca orice `UNLOCK`: verifica `expiresAt`, retine `commandId`, raspunde cu ack; un firmware care ignora `source` ramane compatibil
- regulile de siguranta (DEC-16) sunt aplicate de backend inainte de a crea comanda: cutia online cu heartbeat proaspat (`heartbeat-timeout`), mod `ONLINE` (nu `DEGRADED`), usa slotului nu este `OPEN`, nu exista alt `UNLOCK` `PENDING`/`SENT` pe acelasi slot, maximum 5 cereri la 5 minute pentru proprietar; `UNLOCK`-ul pornit de proprietar foloseste acelasi `unlockTtl` (90 s) si aceleasi reincercari
- comanda este in `device_commands` fara `access_code_id`; un esec nu reda nicio faza de cod. Starea rezervarii nu se schimba: doar `KEY_REMOVED`, `KEY_RETURNED` si `DOOR_CLOSED` de la cutie muta rezervarea in `CHECKED_IN`/`CHECKED_OUT`

### unlock cu card de personal (CF28, C9)
```json
{ "commandId": "5be1...", "type": "UNLOCK", "slot": 1, "source": "STAFF",
  "issuedAt": "2026-11-21T10:00:00Z", "expiresAt": "2026-11-21T10:01:30Z" }
```
- `source` = `STAFF` apare numai la un `UNLOCK` cauzat de un card rfid acceptat; nu are `phase`, deci nu consuma niciun cod al oaspetelui. Un firmware care ignora `source` ramane compatibil
- backend-ul accepta cardul numai daca el este inregistrat de proprietar, nu este revocat si cabana slotului este in lista cabanelor lui. Altfel raspunde cu `DENY` (`reason` = `DENIED`)
- evenimente create de server: `STAFF_CARD_USED` (doar istoric, plus audit `STAFF_CARD_USED`) si `STAFF_CARD_REJECTED` (istoric + alerta si notificare pentru proprietar). Niciunul nu contine uid-ul sau eticheta cardului
- un card nu schimba starea rezervarii: doar `KEY_REMOVED`, `KEY_RETURNED` si `DOOR_CLOSED` de la cutie o muta
- incercarile cu card se supun acelorasi limite ca scanarea unui cod (per cutie si per cabana). O incercare respinsa cu card nu intra in `access_attempts`, deci nu poate bloca oaspetii; o deschidere reusita se scrie acolo cu `source = RFID`

## alerte create doar de server (etapa 9, pasul 4)
Niciuna nu schimba contractul MQTT: nu exista mesaje noi si nici campuri noi.
- `DOOR_LEFT_OPEN` (R8): daca ultimul eveniment de usa al unui compartiment este `DOOR_OPENED` si a trecut `smartkey.door-alert.open-limit` (implicit `5m`, variabila `SMARTKEY_DOOR_OPEN_LIMIT`), proprietarul primeste alerta si notificarea `DEVICE_DOOR_LEFT_OPEN`, o singura data pe episod. `occurredAt` al alertei este momentul in care s-a depasit limita. Episodul se termina la `DOOR_CLOSED`; o noua deschidere lunga alerteaza din nou. Cutiile offline sau in modul `DEGRADED` sunt ignorate (starea usii poate fi veche). Jobul ruleaza la 30 de secunde, fara schimbari de schema
- `ACCESS_LOCKED_OUT` (R10): blocarea porneste cu a `max-failed-attempts`-a (5) respingere in cel mult `smartkey.access.lockout-window` (implicit `5m`, ca in firmware) si tine o fereastra de la acea respingere. Alerta si notificarea apar o singura data, la respingerea care porneste blocarea; scanarile respinse in timpul blocarii se inregistreaza doar ca `SCAN_REJECTED` si nu prelungesc blocarea. Depasirea limitei de rata (per cutie/per cabana) ramane un caz separat si inregistreaza in continuare `ACCESS_LOCKED_OUT` la fiecare scanare refuzata

## ora cutiei: TIME (etapa 9, pasul 7, 3 decembrie 2026)
o cutie intr-o retea fara internet nu primeste ora prin SNTP. Daca are totusi legatura MQTT cu backend-ul, ia ora de la backend.
```json
{ "commandId": "0b7e...", "type": "TIME", "epochSeconds": 1796292000 }
```
- `epochSeconds`: ora backend-ului in momentul trimiterii, secunde intregi de la 1970-01-01T00:00:00Z (UTC), numar JSON intreg. Este singurul timp din contract care nu este in format iso 8601, la cererea utilizatorului
- cand: backend-ul raspunde cu `TIME` la fiecare status `online: true` al unei cutii inregistrate, dupa commit-ul tranzactiei status-ului. Cutia trimite status la conectare (si fara ora, vezi "status") si la fiecare 30 de secunde, deci ora vine imediat dupa conectare si apoi periodic, la 30 de secunde
- nu se trimite: catre un `deviceId` necunoscut, la last will (`online: false`), cat timp backend-ul nu are legatura cu broker-ul (se trimite la urmatorul heartbeat)
- este o exceptie de la regulile comenzilor: are `commandId` (uuid nou la fiecare mesaj) dar nu are `issuedAt`/`expiresAt`, nu se salveaza in `device_commands`, nu are reincercari si **nu primeste ack**. Se publica cu **qos 0**: broker-ul nu o pastreaza pentru o cutie deconectata (Mosquitto, `queue_qos0_messages` implicit `false`), deci o ora veche nu poate ajunge la cutie mai tarziu. Un esec la publicare nu afecteaza heartbeat-ul
- cutia (firmware): SNTP are prioritate. `TIME` se foloseste doar cat timp SNTP nu a dat o ora valida de la pornire; cutia retine diferenta fata de ceasul monoton, deci ora merge si intre mesaje si dupa pierderea legaturii, pana la repornire. Refuza o valoare mai veche decat data compilarii firmware-ului, dupa 2100-01-01 sau cu mai mult de 5 minute in urma fata de cea mai noua ora acceptata. Ora astfel obtinuta se foloseste exact ca ora SNTP: fereastra codurilor offline, `expiresAt`, `occurredAt`, `at`, modul `ONLINE`. Detalii in `docs/firmware/FIRMWARE.md`, "Clock sources"
- compatibilitate: un firmware vechi raspunde la `TIME` cu ack `REJECTED` / `unsupported`; backend-ul logheaza `ack for unknown command` si nu schimba nimic. Simulatorul ignora `TIME` fara ack
- securitate: `TIME` este la fel de credibil ca broker-ul. Cu broker-ul de dezvoltare (anonim, fara ACL) oricine din retea poate trimite o ora unei cutii fara SNTP; in productie doar backend-ul poate publica pe `commands`
- Backend: IMPLEMENTED, TESTED LOCALLY. Firmware: IMPLEMENTED, TESTED LOCALLY, NOT VERIFIED on the board

### camp optional `droppedEvents` la evenimente (etapa 9, pasul 7)
```json
{ "messageId": "c3d4...", "type": "MODE_CHANGED", "occurredAt": "2026-11-12T10:00:05Z",
  "detail": "DEGRADED", "previousMode": "ONLINE", "late": true, "droppedEvents": 3 }
```
- numarul de evenimente pe care cutia le-a pierdut (jurnalul offline de 32 de evenimente plin, sau evenimente fara ora la o repornire) si nu le-a raportat inca. Apare doar cand este peste 0, pe primul eveniment de usa, cheie, mod sau alimentare trimis dupa pierdere (de obicei primul dupa reconectare), niciodata pe `OFFLINE_CODE_USED`
- cutia scade contorul numai dupa PUBACK-ul mesajului care l-a purtat; un mesaj pierdut il trimite din nou
- compatibil in ambele sensuri: campul este optional, iar backend-ul actual il accepta ca pe orice camp necunoscut, **fara sa-l salveze sau sa-l afiseze** (pas viitor, daca se doreste). Evenimentul in sine se proceseaza normal

## modul degradat: coduri offline (H-3a, I4, I5, I12, C12)

### SYNC_CODES (backend spre cutie)
```json
{ "commandId": "uuid", "type": "SYNC_CODES", "version": 7,
  "codes": [ { "codeRef": "uuid", "slot": 1, "kind": "BACKUP",
               "algorithm": "PBKDF2-HMAC-SHA256", "iterations": 120000,
               "salt": "<base64>", "hash": "<base64>",
               "validFrom": "2026-11-20T10:00:00Z", "validUntil": "2027-02-18T10:00:00Z" } ],
  "issuedAt": "2026-11-20T10:00:00Z", "expiresAt": "2026-11-20T10:01:30Z" }
```
- `codes` este lista completa a codurilor vii ale cutiei (neutilizate, nerevocate, neexpirate); cutia isi inlocuieste lista cu ea, totul sau nimic (o lista invalida primeste `REJECTED` si lista veche ramane)
- `version` creste monoton; o lista cu `version` mai mica sau egala cu cea stocata nu schimba nimic, dar primeste `OK`. Ack `OK` se trimite numai dupa ce lista a fost salvata durabil
- `kind`: `BACKUP` acum; `ARRIVAL` si `DEPARTURE` sunt rezervate pentru preincarcarea codurilor de rezervare (pas viitor)
- verificare: `PBKDF2-HMAC-SHA256(parola = deviceId + ":" + slot + ":" + pin, salt, iterations)`, 32 de octeti, comparati in timp constant cu `hash`. Parola include `deviceId` si `slot`, deci un verificator nu se poate refolosi pe alta cutie sau alt compartiment. `iterations` vine in fiecare intrare, deci costul se poate regla fara schimbare de protocol
- un cod este valabil intre `validFrom` (inclusiv) si `validUntil` (exclusiv), dupa ceasul cutiei
- PIN-ul nu se trimite niciodata; datele de verificare sunt tratate ca secrete (un PIN scurt poate fi aflat prin forta bruta dintr-un verificator): nu apar in loguri, nu se expun prin API, iar `device_commands.payload` este rescris fara lista (`{"commandId":"...","type":"SYNC_CODES","redacted":true}`) imediat ce comanda se incheie (`ACKED`, `REJECTED`, `EXPIRED`, `FAILED`)
- backend-ul o trimite cand `codes_version` difera de ultima versiune confirmata: dupa fiecare schimbare facuta de proprietar (daca cutia e online), la fiecare heartbeat al unei cutii cu lista nesincronizata si la cererea proprietarului. O sincronizare in zbor pentru aceeasi versiune se refoloseste, una mai veche este inlocuita (`EXPIRED`)
- stare firmware esp32 (etapa 7a, IMPLEMENTED, TESTED ON THE BOARD la 2 decembrie 2026): lista este salvata in NVS inainte de ack-ul `OK`; cutia pastreaza doar codurile compartimentului ei si raspunde `REJECTED` cu `invalid` la o lista cu mai mult de 16 coduri pentru compartiment sau cu `iterations` peste 1.000.000; fara ora primita prin SNTP de la ultima pornire refuza orice cod offline (din etapa 9 pasul 7: fara ora din SNTP sau din `TIME`). Etapa 7b (IMPLEMENTED, TESTED ON THE BOARD la 2 decembrie 2026): `OFFLINE_CODE_USED` este scris in NVS impreuna cu marcajul de cod folosit inainte de releu si trimis la revenirea legaturii, in ordine, fiecare eveniment cu momentul lui real si `late` = `true`. Ordinea la reconectare: `MODE_CHANGED` (`DEGRADED`, `previousMode` `ONLINE`, `late`), apoi jurnalul (`OFFLINE_CODE_USED`, `DOOR_OPENED`, `KEY_REMOVED`, `KEY_RETURNED`, `DOOR_CLOSED`), apoi `MODE_CHANGED` (`ONLINE`), apoi status-ul. Detalii in `docs/firmware/FIRMWARE.md`

### OFFLINE_CODE_USED (cutie spre backend)
```json
{ "messageId": "uuid", "type": "OFFLINE_CODE_USED", "slot": 1,
  "occurredAt": "2026-11-20T10:05:00Z", "codeRef": "uuid", "outcome": "GRANTED", "syncVersion": 7 }
```
- raportul nu contine PIN-ul, doar `codeRef` din lista primita; `occurredAt` este ceasul cutiei, iar `syncVersion` versiunea listei folosite
- doar `outcome` = `GRANTED` este acceptat acum; incercarile gresite si limitarea locala raman in firmware (H-3b)
- cutia trimite raportul la reconectare (la fel ca restul evenimentelor tinute offline), cu `messageId` nou la fiecare mesaj
- un cod folosit local ramane consumat pe cutie chiar daca o lista noua il mai contine ca activ; cutia uita marcajul doar cand o lista ulterioara nu mai contine `codeRef`. Backend-ul scoate codul din lista numai dupa ce a procesat raportul, deci bucla se inchide fara un ack suplimentar
- efect in backend (aceeasi tranzactie): eveniment `OFFLINE_CODE_USED` in istoric (`detail` ramane `null`), rand in `access_attempts` cu `source = OFFLINE` (nu intra in blocarea online), codul devine `USED` cu `needs_review`, versiunea listei creste, audit `BACKUP_CODE_USED`, alerta `BACKUP_CODE_USED` si notificare pentru proprietar
- idempotent: acelasi `messageId` se ignora; acelasi `codeRef` raportat din nou cu alt `messageId` nu schimba nimic (prima raportare castiga)
- un raport fara `codeRef` valid al acestei cutii, cu alt `outcome` sau cu alt `slot` decat codul este respins: nu schimba nimic si apare alerta `DEVICE_MESSAGE_REJECTED`
- o folosire dupa revocare sau in afara ferestrei (cu o toleranta de 5 minute pentru ceasul cutiei) se pastreaza si ramane marcata pentru verificare (`afterRevocation`, `inWindow` in audit)
- `syncVersion` (optional) se salveaza cu raportul (`offline_codes.used_sync_version`, V44). Un raport dintr-o lista mai veche decat versiunea curenta NU este respins (codul chiar a deschis cutia); auditul `BACKUP_CODE_USED` contine `syncVersion=<n> currentVersion=<m> olderList=true/false`, iar fara `syncVersion` contine `syncVersion=unknown`. Deduplicarea dupa `codeRef` ramane aceeasi. Backend: IMPLEMENTED, TESTED LOCALLY

### deschideri in modul degradat (backend, V44)
- backend-ul afla modul cutiei la momentul `occurredAt` al unui `DOOR_OPENED` din ultimul `MODE_CHANGED` cu `occurredAt` mai mic sau egal (nu din modul de la sosire). O cutie fara niciun `MODE_CHANGED` in istoric foloseste modul curent
- o deschidere din modul `DEGRADED` este justificata de un `OFFLINE_CODE_USED` acceptat al aceleiasi cutii si al aceluiasi compartiment, cu `occurredAt` in intervalul `[deschidere - fereastra, deschidere]`. Fereastra implicita este 2 minute, configurabila cu `smartkey.offline.door-match-window`; capetele sunt incluse
- un raport justifica o singura deschidere (`device_events.matched_event_id`, unic). Din mai multe rapoarte libere se ia cel mai vechi; un raport sosit dupa deschideri o justifica pe cea mai veche care asteapta in fereastra lui
- ordinea de sosire nu conteaza: o deschidere fara raport ramane `PENDING` (`device_events.offline_check`) si poate fi justificata de un raport sosit mai tarziu in acelasi lot. Decizia finala se ia la `MODE_CHANGED` `ONLINE` (cutia il trimite dupa tot jurnalul): fiecare deschidere inca `PENDING` cu `occurredAt` pana la acel moment primeste alerta. Plasa de siguranta: daca `ONLINE` nu mai vine, un job (la 30 de secunde) alerteaza deschiderile `PENDING` primite de mai mult de `smartkey.offline.door-match-wait` (implicit 5 minute)
- alerta este aceeasi ca pentru o deschidere neautorizata online: eveniment `UNAUTHORIZED_DOOR_OPEN` (cu `occurredAt` al deschiderii, `detail` = `OFFLINE`), notificare pentru proprietar cu textul ca deschiderea s-a petrecut cat cutia era fara conexiune. O deschidere primeste cel mult o alerta (`offline_check` devine `ALERTED` sau `MATCHED`, niciodata inapoi)
- o deschidere online nu este afectata: ea este judecata ca inainte, dupa comenzile `UNLOCK` recente, si alerta (fara `detail`) apare imediat
- Backend: IMPLEMENTED, TESTED LOCALLY. Neverificat inca manual cu placa

## livrare si fiabilitate
1. scanarea si comanda se salveaza in aceeasi tranzactie (outbox, tabela `device_commands`). daca ceva pica, codul ramane valid si nu exista comanda
2. `expiresAt` este `createdAt + 90 secunde`; timpul TTL curge din crearea comenzii, inclusiv cat asteapta dispatcher-ul
3. dispatcher-ul persista numarul tentativei inainte de fiecare apel MQTT. Orice apel inceput consuma o incercare, chiar daca rezultatul publish-ului este incert
4. prima publicare este imediata; fara ACK, retry-urile sunt la 15, 30, 45 si 60 secunde de la prima incercare. Dupa timeout-ul de 15 secunde al celei de-a cincea transmiteri, comanda devine `FAILED` si se inregistreaza `COMMAND_FAILED`
5. o comanda expirata devine `EXPIRED` si nu se publica. Cutia verifica `expiresAt` inainte de executie si refuza o comanda expirata
6. ACK-ul MQTT QoS 1 se confirma numai dupa commit-ul handlerului. Erorile tranzitorii de persistenta lasa mesajul neconfirmat pentru redelivery; inserarea `messageId` si efectul handlerului sunt in aceeasi tranzactie
7. mesajele duplicate de la cutie se ignora dupa `messageId` (retinute 7 zile)

## comenzi unlock esuate si codul oaspetelui
- un `UNLOCK` retine id-ul codului si faza consumata (`device_commands.access_code_id`, `access_phase`, migrarea V29), niciodata PIN-ul
- esec definitiv (ack `REJECTED`, inclusiv intarziat, sau comanda expirata inainte de orice incercare de publicare): faza codului redevine utilizabila o singura data
- rezultat incert (fara ack dupa toate incercarile -> `COMMAND_FAILED`, sau expirata dupa trimitere -> `UNLOCK_UNCONFIRMED`): codul ramane consumat, proprietarul primeste alerta cu instructiunea de a emite coduri noi
- un ack duplicat pentru o comanda terminala nu mai schimba nimic
- validare la pornire: `max-attempts x (ack-timeout + 2s planificare) <= unlock-ttl`, valori zero sau negative opresc pornirea

## securitate
- brokerul din `docker-compose.yml` accepta conexiuni anonime, doar pentru dezvoltare
- in afara profilului `development` backend-ul cere credentiale si url `ssl://`; certificatul brokerului este validat cu truststore-ul PKCS12 din `SMARTKEY_MQTT_TRUSTSTORE_PATH` si verificarea numelui de host
- `mosquitto/production.conf.example`: un singur listener TLS 8883, fara anonimi, conturile si ACL-urile sunt in pluginul Mosquitto Dynamic Security. `mosquitto/dynsec-setup.sh init` creeaza contul admin (broker oprit), `dynsec-setup.sh backend` creeaza rolul si contul runtime al backend-ului (broker pornit); parolele vin doar din variabile de mediu
- provizionare per cutie (`smartkey.mqtt.provisioning.*`, obligatorie in afara profilului `development` cand MQTT este activ): la inregistrarea cutiei se creeaza randul `device_mqtt_credentials` (V30, `PENDING`), apoi backend-ul creeaza prin `$CONTROL/dynamic-security/v1` contul `username = deviceId` cu rolul propriu `smartkey-box-{deviceId}` (publish doar pe `scan/acks/events/status` proprii, subscribe doar pe `commands` proprii). Parola este afisata o singura data in raspuns (`Cache-Control: no-store`) si nu este stocata de backend
- rotatie: `POST /api/key-boxes/{id}/mqtt-credentials` seteaza o parola noua (versiune +1). Broker-ul inchide imediat si sesiunea deschisa cu parola veche, deci cutia trebuie sa primeasca parola noua inainte de urmatoarea conectare
- revocare: `DELETE /api/key-boxes/{id}/mqtt-credentials` dezactiveaza contul, inchide sesiunea activa si blocheaza reconectarea; o emitere noua il reactiveaza cu alta parola
- consistenta: baza de date se schimba doar dupa confirmarea broker-ului; daca broker-ul nu raspunde, API-ul intoarce 503, starea si parola anterioara raman valide, eroarea se pastreaza in `last_error`, iar apelul poate fi repetat (operatiile sunt idempotente). O cutie inregistrata cand broker-ul e indisponibil ramane `PENDING` pana la o emitere reusita
- limitare: daca broker-ul confirma o parola noua dar commit-ul in baza de date esueaza, parola returnata se pierde; recuperarea este o emitere noua. Livrarea parolei catre cutie este manuala, prin consola seriala a firmware-ului (`docs/firmware/FIRMWARE.md`)
- pentru hardware: broker autentificat cu utilizator separat pentru fiecare cutie si ACL care limiteaza dispozitivul la propriile topicuri; backend-ul foloseste credentalele sale. Exemplele sunt in `mosquitto/production.conf.example` si `mosquitto/acl.example`; fisierul activ din compose ramane exclusiv development
- in exemplul ACL, numele de utilizator MQTT al cutiei trebuie sa fie identic cu `deviceId`-ul canonic inregistrat in baza de date
- fara ACL, oricine poate publica pe topicul altei cutii, iar scanarea nu are alta autentificare pe cale mqtt

## limitari cunoscute
- cardurile rfid de personal nu functioneaza fara legatura cu serverul (nu exista verificare locala a cardurilor)
- modul degradat: o revocare se aplica pe cutie abia dupa urmatoarea sincronizare, deci un cod revocat poate functiona offline pana atunci; ceasul cutiei este necrezut (fereastra se verifica cu o toleranta); o cutie resetata la fabrica isi pierde lista si backend-ul nu o stie pana la o sincronizare manuala; codurile de rezervare (`ARRIVAL`/`DEPARTURE`) nu sunt preincarcate inca
- evenimentele pentru slot sosite cu `occurredAt` mai vechi decat ultimul eveniment al slotului sunt pastrate in istoric, dar nu schimba starea. Un `DOOR_OPENED` astfel ignorat nu trece nici prin verificarea de unlock / cod offline
- potrivirea deschiderilor din modul degradat foloseste ceasul cutiei (`occurredAt`) cu rezolutie de o secunda. Daca `MODE_CHANGED` `ONLINE` are aceeasi secunda ca o deschidere, deschiderea este tratata ca online. Un raport `OFFLINE_CODE_USED` sosit dupa `MODE_CHANGED` `ONLINE` (firmware-ul nu face asta) ar veni prea tarziu si alerta ar fi deja trimisa
- `previousMode` si `late` sunt doar istoric, dar portalul proprietarului le afiseaza in istoricul evenimentelor si al alertelor: coloana `Raportat` cu semnul `Cu intarziere` pentru `late` (si o nota ca evenimentul s-a petrecut offline), `Din <mod> in <mod>` la `MODE_CHANGED` cand `previousMode` este cunoscut, iar alerta `UNAUTHORIZED_DOOR_OPEN` cu `detail` = `OFFLINE` apare ca deschidere petrecuta cat cutia era fara conexiune
- scanarea pentru o cabana dezactivata nu primeste raspuns (se logheaza eroarea), cutia afiseaza "fara raspuns" dupa timeout

## completari de fiabilitate backend

- Backend-ul persistă comanda în `device_commands` în tranzacția de business și încearcă prima publicare după commit. Polling-ul periodic recuperează rândurile `PENDING` rămase după restart.
- Claim-urile pentru comenzi, dispozitive offline și rezervări overdue folosesc blocări de rând `FOR UPDATE SKIP LOCKED`. PostgreSQL este mecanismul comun de coordonare; nu este necesar un serviciu Redis pentru aceste joburi.
- La fiecare apel început către publisher, `attempts` crește înainte de apel. Rezultatul incert al publicării rămâne `SENT` până la ACK timeout; dispatcherul reîncearcă după intervalul configurat. După cinci transmiteri și expirarea timeout-ului ultimei încercări, comanda devine `FAILED`. Expirarea absolută la `createdAt + 90s` are prioritate și produce `EXPIRED`.
- Categoria `PUBLISH_FAILED_OR_UNCERTAIN` se persistă pe comandă fără mesajul brut al excepției; mesajul brut nu este necesar pentru diagnostic și poate conține informații sensibile.
- Handler-ul ACK blochează comanda. ACK-urile duplicate sau terminale nu schimbă rezultatul; un ACK sosit după `expiresAt` nu poate marca o comandă expirată ca reușită.
- JSON-ul invalid permanent este jurnalizat fără includerea payload-ului și confirmat, ca brokerul să nu retransmită la nesfârșit un mesaj imposibil de procesat. O eroare tranzitorie în persistență propagă excepția la callback, deci mesajul QoS 1 nu este confirmat și brokerul îl poate livra din nou.
- Erorile tranzitorii sunt numai cele de conexiune, timeout, deadlock/serializare sau oprire a PostgreSQL (inclusiv când apar ca și cauză a altei excepții). Orice altă excepție a handlerului, precum și un payload ilizibil (JSON invalid, `null`, topic necunoscut), sunt permanente.
- Un mesaj permanent eșuat este salvat în `device_dead_letters` (migrarea V28), într-o tranzacție separată de cea a handlerului, și abia apoi primește PUBACK. Dacă salvarea eșuează, mesajul rămâne neconfirmat și este livrat din nou. Erorile tranzitorii nu ajung în această tabelă.
- `device_dead_letters` păstrează topicul, device-ul, canalul, motivul (`INVALID_PAYLOAD` sau `PROCESSING_FAILED`), numele claselor de excepție (fără mesajul lor), momentul primului și al ultimului eșec și numărul de eșecuri. Același mesaj nu creează rânduri noi: cheia este `messageId`, iar fără el un hash SHA-256 al topicului și payload-ului; packet ID-ul MQTT nu este folosit.
- Payload-ul salvat este o copie reconstruită numai din câmpurile citite de handler, cu valori scalare: `events` fără `detail` (în afară de `MODE_CHANGED` cu `ONLINE`/`DEGRADED`), cu `late` și `previousMode` când sunt valori simple, `acks` fără `reason`, `status` complet (inclusiv `slots`, doar cu `slot` întreg și `doorOpen`/`keyPresent` booleene). La `scan` se păstrează doar `messageId` (UUID valid) și `slot`; codul nu este salvat, nu este hash-uit și nu apare în loguri, iar scanarea nu poate fi reluată (oaspetele reintroduce codul). Payload-urile ilizibile nu sunt salvate deloc.
- Reprocesarea este manuală: copia salvată se trimite din nou prin router cu `messageId`-ul original, iar `processed_messages` împiedică aplicarea dublă. Nu există încă API de administrare sau replay automat.
- Retenție: un job zilnic (03:45) șterge în loturi de câte 1000 rândurile cu `last_failed_at` mai vechi decât `smartkey.device.dead-letter-retention` (implicit `90d`, valoare provizorie până la decizia DEC-11). Un mesaj care continuă să eșueze își actualizează `last_failed_at`, deci nu este șters cât timp eșuează.
- Simulatorul păstrează evenimentele cât timp procesul rulează fără legătură și le trimite la reconnect, înainte de status-ul cu snapshot-ul senzorilor. Comanda `set-slot <n> <door> <key>` schimbă senzorii fără eveniment, pentru a testa reconcilierea. Coada este în memorie: o terminare reală a procesului pierde evenimentele nepublicate; aceasta rămâne limitare până la simularea persistenței firmware-ului.
- CI-ul rulează testele PostgreSQL 16 și Mosquitto prin Testcontainers; niciun test nu folosește brokerul sau baza PostgreSQL din Compose.
