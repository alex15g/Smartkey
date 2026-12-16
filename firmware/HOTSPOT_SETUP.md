# testare pe hotspot-ul telefonului (retea Wi-Fi de rezerva)

ghid pas cu pas pentru testarea cutiei in afara casei sau doar cu laptopul mutat: laptopul (backend, portal si broker in Docker) si placa ESP32 ajung pe aceeasi retea, acasa sau pe hotspot-ul telefonului. reteaua de acasa ramane principala, hotspot-ul este rezerva.

este o facilitate de test si dezvoltare, nu o cerinta din Master Plan sau din lista de functionalitati v4. detaliile tehnice sunt in [FIRMWARE.md](../smartkey-backend/docs/firmware/FIRMWARE.md#backup-wi-fi-network-test-and-development-aid).

stare: implementat, teste pe PC, verificat pe placa cu IP-uri pe 16 dec 2026 (pornire cu laptopul pe hotspot: `ONLINE` la 68 s; deschideri pe hotspot; laptopul inapoi acasa cu hotspot-ul pornit: `ONLINE` la 63 s dupa pierderea sesiunii). netestat pe placa: hotspot oprit, comanda `net`, `.local`. numele `.local` merge doar daca numele laptopului nu are `_` (de exemplu `alex_g` nu merge).

valorile reale (SSID, parole, IP) nu se scriu in niciun fisier din repository. ele ajung doar in NVS-ul placii, prin consola seriala sau prin `tools/provision.ps1`. mai jos apar doar placeholdere intre `< >`.

## 0. cum alege placa reteaua

placa urmeaza brokerul, adica laptopul. nu trebuie sa opresti routerul si nu dai nicio comanda:

- dupa pornire incearca intai reteaua de acasa.
- daca Wi-Fi-ul merge, dar brokerul nu raspunde **60 s**, trece pe cealalta retea.
- daca Wi-Fi-ul nu se conecteaza de **3 ori la rand**, trece pe cealalta retea.
- cat timp brokerul raspunde, ramane unde este (nu mai exista scanare periodica dupa reteaua de acasa).

durate estimate (nemasurate):

| ce faci | cat dureaza pana la `ONLINE` |
|:--|:--|
| muti laptopul de acasa pe hotspot (routerul ramane pornit) | aproximativ 1,5-2 minute |
| muti laptopul de pe hotspot acasa, hotspot-ul ramane pornit | aproximativ 1,5-2 minute |
| muti laptopul acasa si opresti hotspot-ul | aproximativ 20-40 s |
| pornesti placa cu laptopul pe hotspot | aproximativ 1,1-1,5 minute |
| pornesti placa cu laptopul acasa | ca pana acum, aproximativ 10-20 s |

din cele 1,5-2 minute: 30-45 s pana observa placa ca brokerul a plecat, 60 s de asteptare, cateva secunde pentru Wi-Fi si pana la 20 s pentru MQTT. daca placa ajunge pe noua retea inaintea laptopului, mai adauga aproximativ 65-80 s.

cu laptopul oprit de tot, placa trece intruna de pe o retea pe alta (aproximativ la fiecare minut). ramane `DEGRADED`, nu scrie evenimente noi in jurnal, iar codurile offline, tastatura si incuietoarea merg normal.

## 1. telefonul

- porneste hotspot-ul si noteaza numele (SSID) si parola lui.
- banda **2,4 GHz**: ESP32 nu vede retele de 5 GHz. pe Android: setari hotspot, banda 2,4 GHz (sau "extinde compatibilitatea"). pe iPhone: "Maximizeaza compatibilitatea" pornit.
- securitate WPA2 (sau WPA2/WPA3). parola de cel putin 8 caractere.
- pe unele telefoane Android subnetul hotspot-ului se schimba la fiecare pornire, deci si IP-ul laptopului. de aceea varianta recomandata pentru broker este numele `.local`.

## 2. laptopul (pe fiecare retea: acasa si pe hotspot)

toate comenzile in PowerShell. cele marcate "administrator" cer un PowerShell pornit ca administrator. pasii de mai jos se fac o data acasa si o data conectat la hotspot.

**IP-ul laptopului si profilul retelei:**

```powershell
Get-NetIPAddress -InterfaceAlias 'Wi-Fi' -AddressFamily IPv4 | Select-Object IPAddress, PrefixLength
Get-NetConnectionProfile -InterfaceAlias 'Wi-Fi' | Select-Object Name, NetworkCategory
```

daca adaptorul are alt nume decat `Wi-Fi`, il vezi cu `Get-NetAdapter`.

**numele `.local` al laptopului** (acelasi pe ambele retele):

```powershell
"$($env:COMPUTERNAME.ToLower()).local"
```

**reteaua marcata Private** (administrator, cat timp esti conectat la ea; Windows tine minte setarea pentru fiecare retea). acasa si pe hotspot:

```powershell
Set-NetConnectionProfile -InterfaceAlias 'Wi-Fi' -NetworkCategory Private
```

**regula de firewall pentru 1883, doar pe Private.** verifica daca exista:

```powershell
Get-NetFirewallRule -Direction Inbound -Enabled True -Action Allow | Where-Object { $_.Profile -match 'Private|Any' } | Get-NetFirewallPortFilter | Where-Object { $_.Protocol -eq 'TCP' -and $_.LocalPort -eq '1883' }
```

daca nu apare nimic, o creezi (administrator):

```powershell
New-NetFirewallRule -DisplayName 'SmartKey MQTT 1883' -Direction Inbound -Protocol TCP -LocalPort 1883 -Action Allow -Profile Private -RemoteAddress LocalSubnet
```

nu folosi `-Profile Public`: brokerul de dezvoltare este anonim si ar fi deschis pe orice retea publica.

**mDNS (pentru numele `.local`):** Windows raspunde singur la `<nume-laptop>.local`, daca regula lui de firewall este pornita pe Private si serviciul asculta pe UDP 5353:

```powershell
Get-NetFirewallRule -DisplayName 'mDNS (UDP-In)' | Select-Object DisplayName, Enabled, Profile
Get-NetUDPEndpoint -LocalPort 5353 | Select-Object LocalAddress, OwningProcess
```

asteptat: o regula `mDNS (UDP-In)` cu `Enabled True` pe profilul `Private` si cel putin un endpoint pe 5353.

**brokerul asculta pe toate interfetele** (doar citire, containerul nu se modifica):

```powershell
docker port smartkey-mosquitto
Get-NetTCPConnection -LocalPort 1883 -State Listen | Select-Object LocalAddress, OwningProcess
Test-NetConnection -ComputerName <ip-laptop> -Port 1883
```

asteptat: `1883/tcp -> 0.0.0.0:1883`, adresa de ascultare `0.0.0.0` sau `::`, `TcpTestSucceeded : True`. testul de pe laptop spre propriul IP nu trece prin firewall, deci arata doar ca portul asculta.

## 3. cum verifici ca `.local` merge pe fiecare retea

de pe laptop nu se poate verifica (Windows isi rezolva propriul nume fara mDNS). ai trei variante, de la cea mai simpla la cea decisiva:

1. **alt dispozitiv pe aceeasi retea:** pe un iPhone, un client MQTT (de exemplu MQTTool) cu hostul `<nume-laptop>.local` (iOS rezolva singur `.local`); pe alt PC cu Windows, `Resolve-DnsName <nume-laptop>.local`. pe Android rezolvarea `.local` in aplicatii nu este de incredere.
2. **testul cu clientul MQTT pe telefon (sectiunea 4)**, cu `.local` in loc de IP, daca aplicatia il accepta.
3. **placa (decisiv):** in log, dupa `connected to the primary network` (sau `backup`) apare `mqtt: connected`. daca numele nu se rezolva, esp-mqtt scrie o eroare DNS, iar ecranul ramane `DEGRADED WIFI+ MQTT-`.

daca acasa `.local` nu merge (unele routere blocheaza multicast intre clientii Wi-Fi), faci in router o rezervare DHCP pentru laptop si pui la `mqtt` IP-ul rezervat. pe hotspot poti pastra `.local` daca acolo merge.

## 4. testul cu un client MQTT pe telefon

telefonul care face hotspot-ul vede laptopul, deci este cel mai simplu test pentru firewall-ul de pe hotspot.

- instaleaza un client MQTT (de exemplu MyMQTT pe Android sau MQTTool pe iPhone).
- conectare: host `<ip-laptop-hotspot>` (sau `<nume-laptop>.local`), port `1883`, fara utilizator si parola (brokerul de dezvoltare).
- abonare la `smartkey/devices/#`.
- conexiunea reusita confirma firewall-ul si brokerul. cand placa este pornita si pe aceeasi retea, apar mesajele ei de `status` (la 30 s).

acasa poti face acelasi test cu telefonul conectat la Wi-Fi-ul de acasa.

## 5. configurarea placii

**reteaua principala cu `.local`.** in consola seriala (`pio device monitor`), acasa:

```text
mqtt <nume-laptop>.local 1883
show
reboot
```

comanda `mqtt` inlocuieste toti cei patru parametri (host, port, utilizator, parola). brokerul de dezvoltare nu are conturi, deci ajunge `mqtt <nume-laptop>.local 1883`. daca brokerul tau are utilizator si parola, le tastezi tu la sfarsit, `mqtt <nume-laptop>.local 1883 <utilizator> <parola>`: parola apare ca `*` pe ecran si `show` o arata doar ca `set`. fara ele, `show` arata `mqtt user: -` si `mqtt password: not set`.

**reteaua de rezerva:**

```text
wifi2 "<ssid-hotspot>" "<parola-hotspot>" <nume-laptop>.local
show
reboot
```

daca `.local` nu merge pe hotspot-ul tau, pui IP-ul laptopului pe hotspot in locul numelui. `wifi2 clear` sterge reteaua de rezerva (cutia se poarta din nou exact ca inainte).

**sau `tools/provision.ps1`**, rulat acasa: la intrebarea despre broker accepta si `<nume-laptop>.local` in locul IP-ului detectat; la `configure the backup network now?` raspunzi `y`, apoi dai SSID-ul hotspot-ului, parola (ascunsa) si hostul (implicit numele `.local` al laptopului).

`show` trebuie sa arate `mqtt host`, `backup wifi ssid`, `backup wifi password: set` si `backup mqtt host`.

## 6. comanda `net` (doar pentru test)

| comanda | efect |
|:--|:--|
| `net` | arata modul (`auto`, `primary`, `backup`), reteaua Wi-Fi si starea MQTT |
| `net backup` | trece imediat pe hotspot si ramane acolo, orice ar fi |
| `net primary` | trece imediat acasa si ramane acolo |
| `net auto` | revine la alegerea automata, de pe reteaua curenta |

nu se salveaza: dupa `reboot` placa este din nou pe `auto`. fara retea de rezerva, `net backup` este refuzat.

## 7. ce se vede in log

- `backup network configured` la pornire.
- `connected to the primary network` / `connected to the backup network`, urmat de `mqtt: connected`.
- `no broker for 60 s, trying the backup network` (sau `primary`) cand placa pleaca dupa laptop.
- `disconnected (reason ...), 3 failed attempts, trying the ... network` cand Wi-Fi-ul nu se conecteaza.
- `using the backup network` cand driverul primeste cealalta retea, `broker host of the backup network` cand clientul MQTT trece pe hostul ei.

## 8. verificare manuala pe placa (routerul pornit tot timpul)

| # | situatie | ce faci | rezultat asteptat |
|:--|:--|:--|:--|
| 1 | acasa, `.local` | `mqtt <nume-laptop>.local 1883`, `reboot`, laptopul acasa | `connected to the primary network`, `mqtt: connected`, `ONLINE` |
| 2 | deschideri acasa | din portal, cu cardul, cu codul | toate deschid, ca pana acum |
| 3 | laptopul pe hotspot | muti doar laptopul pe hotspot (Docker ramane pornit), routerul ramane pornit | in 1,5-2 minute: `no broker for 60 s, trying the backup network`, `connected to the backup network`, `ONLINE` |
| 4 | daca 3 nu merge cu `.local` | `wifi2` cu IP-ul laptopului pe hotspot, `reboot` | `ONLINE` pe hotspot (aproximativ 1,1-1,5 minute de la pornire) |
| 5 | deschideri pe hotspot | din portal, cu cardul, cu codul | toate deschid; in portal apar `MODE_CHANGED` (DEGRADED, apoi ONLINE) de la trecere |
| 6 | in timpul trecerii | tastezi un cod offline, deschizi usa | tastatura, cititorul si incuietoarea raspund normal; cod offline acceptat daca ceasul era sincronizat |
| 7 | ramane pe hotspot | lasi laptopul pe hotspot 10-15 minute | placa nu pleaca singura acasa, ramane `ONLINE` |
| 8 | laptopul inapoi acasa | muti laptopul acasa, hotspot-ul ramane pornit | in 1,5-2 minute: `trying the primary network`, `connected to the primary network`, `ONLINE` |
| 9 | hotspot oprit (optional) | placa pe hotspot, laptopul acasa, opresti hotspot-ul | in 20-40 s inapoi acasa |
| 10 | `net` (optional) | `net backup`, apoi `net auto`, apoi `reboot` | trece pe hotspot imediat; `net` arata modul; dupa reboot modul este `auto` |
| 11 | fara rezerva (optional) | `wifi2 clear`, `reboot` | ca inainte: nicio linie cu `backup`, `net backup` refuzat |

dupa test: rezultatele se trec in [BOARD_VERIFICATION.md](../smartkey-backend/docs/firmware/BOARD_VERIFICATION.md).
