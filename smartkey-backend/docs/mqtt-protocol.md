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
- orice comanda are `expiresAt`. cutia refuza (`REJECTED`, motiv `expired`) o comanda expirata. un unlock intarziat nu se executa niciodata

## cutie spre backend

### scan: cineva a introdus un cod
```json
{ "messageId": "6f1c...", "slot": 1, "code": "123456", "scannedAt": "2026-11-12T10:00:00Z" }
```
cutia nu stie cabana, doar compartimentul. backend-ul gaseste cabana din compartiment.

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
| `DOOR_OPENED` | da | usa devine OPEN. fara un unlock recent (2 minute) apare si `UNAUTHORIZED_DOOR_OPEN` (nu in mod DEGRADED) |
| `DOOR_CLOSED` | da | usa devine CLOSED |
| `KEY_REMOVED` | da | cheia WITH_GUEST, rezervarea confirmata care ruleaza trece in CHECKED_IN |
| `KEY_RETURNED` | da | cheia IN_BOX, ultima rezervare CHECKED_IN sau OVERDUE trece in CHECKED_OUT |
| `SCAN_REJECTED` | da | doar istoric |
| `TAMPER` | nu | istoric + alerta |
| `POWER_LOST` | nu | istoric + alerta |
| `POWER_RESTORED` | nu | istoric |
| `BATTERY_LOW` | nu | istoric + alerta |
| `MODE_CHANGED` | nu | `detail` = `ONLINE` sau `DEGRADED`, schimba modul cutiei |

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

## backend spre cutie

### commands
```json
{ "commandId": "94d6...", "type": "UNLOCK", "slot": 1, "phase": "ARRIVAL",
  "issuedAt": "2026-11-12T10:00:00Z", "expiresAt": "2026-11-12T10:00:30Z" }
```
```json
{ "commandId": "77aa...", "type": "DENY", "slot": 1, "reason": "DENIED",
  "issuedAt": "2026-11-12T10:00:00Z", "expiresAt": "2026-11-12T10:00:30Z" }
```
| type | campuri | actiune |
|:--|:--|:--|
| `UNLOCK` | `slot`, `phase` (`ARRIVAL` sau `DEPARTURE`) | deblocheaza compartimentul |
| `DENY` | `slot`, `reason` (`DENIED` sau `LOCKED_OUT`) | ramane blocat, afiseaza motivul |
| `SYNC_CODES` | rezervat | modul degradat (pas viitor) |
| `CAPTURE` | rezervat | camera (pas viitor) |

## livrare si fiabilitate
1. scanarea si comanda se salveaza in aceeasi tranzactie (outbox, tabela `device_commands`). daca ceva pica, codul ramane valid si nu exista comanda
2. dupa commit, dispatcher-ul publica imediat. un job la 2 secunde publica ce a ramas (broker cazut)
3. comanda publicata are status `SENT`. `ACKED` apare doar cand vine ack de la cutie
4. fara ack in 15 secunde comanda se retrimite (acelasi payload, acelasi `commandId`), maxim 5 incercari, apoi `FAILED` si alerta `COMMAND_FAILED`
5. o comanda care a trecut de `expiresAt` devine `EXPIRED` si nu se mai trimite
6. mesajele duplicate de la cutie se ignora dupa `messageId` (retinute 7 zile)

## securitate
- brokerul din `docker-compose.yml` accepta conexiuni anonime, doar pentru dezvoltare
- in productie: `password_file` si `acl_file` in mosquitto, fiecare cutie are propriul utilizator si poate publica doar pe `smartkey/devices/{id}/#` al ei, TLS pe 8883
- fara ACL, oricine poate publica pe topicul altei cutii, iar scanarea nu are alta autentificare pe cale mqtt

## limitari cunoscute
- evenimentele sosite tarziu (dupa o deconectare) se aplica in ordinea sosirii, nu dupa `occurredAt`. cutia le trimite in ordine la reconectare
- scanarea pentru o cabana dezactivata nu primeste raspuns (se logheaza eroarea), cutia afiseaza "fara raspuns" dupa timeout
