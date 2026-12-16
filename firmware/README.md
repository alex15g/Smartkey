# firmware smartkey

firmware pentru cutia de chei (ESP32 DevKit 30 de pini), scris in C pe ESP-IDF 5.4 si FreeRTOS, construit cu PlatformIO (`espressif32 @ 6.10.0`). contractul cu backend-ul este `smartkey-backend/docs/mqtt-protocol.md`, iar descrierea detaliata a firmware-ului este in `smartkey-backend/docs/firmware/FIRMWARE.md`.

## structura

| director | continut |
|:--|:--|
| `components/smartkey_core` | logica fara hardware: masina de stari, garda comenzilor, debounce, timp iso 8601, uuid, backoff, validarea configuratiei, linia de comanda seriala, alegerea retelei Wi-Fi (principala sau rezerva) |
| `components/smartkey_proto` | protocolul mqtt fara ESP-IDF: topicuri, mesaje json, parsarea si decizia pentru comenzi, coada de evenimente |
| `components/ui_core` | font 5x7, desen in memorie, textul fiecarui ecran |
| `components/rfid_core` | protocolul cardurilor iso 14443a, registrele rc522, filtrul pentru acelasi card si limita de scanari, fara hardware |
| `components/rfid` | cititorul rc522 pe spi si task-ul lui |
| `components/board` | drivere: incuietoare (releu), tastatura, senzori, buzzer, pini |
| `components/display` | oled ssd1306 pe i2c |
| `components/config_store` | configuratia si comenzile vazute in NVS, consola seriala |
| `components/net` | wifi, sntp, mqtt si task-ul de retea |
| `src` | aplicatia: task-uri FreeRTOS si legatura dintre module |
| `test` | teste Unity care ruleaza pe PC (mediul native) |
| `sdkconfig.defaults` | watchdog, brownout, partitie mare, optiuni mqtt, rezolvarea numelor `.local` |
| `tools/provision.ps1` | configurarea placii prin consola seriala, cu pas optional pentru reteaua de rezerva |

`smartkey_core`, `smartkey_proto`, `ui_core` si `rfid_core` nu includ headere ESP-IDF, de aceea se testeaza pe PC. detalii: [FIRMWARE.md](../smartkey-backend/docs/firmware/FIRMWARE.md) (in engleza), ce s-a verificat pe placa: [BOARD_VERIFICATION.md](../smartkey-backend/docs/firmware/BOARD_VERIFICATION.md). cablajul si statusul pieselor: [WIRING.md](../smartkey-backend/docs/hardware/WIRING.md), [HARDWARE.md](../smartkey-backend/docs/hardware/HARDWARE.md).

## comenzi

| ce | comanda |
|:--|:--|
| teste pe PC (cer `gcc`) | `pio test -e native` |
| compilare | `pio run -e esp32dev` |
| incarcare pe placa | `pio run -e esp32dev -t upload` |
| monitor serial | `pio device monitor` |

daca `pio` nu este in PATH: `C:\Users\<utilizator>\.platformio\penv\Scripts\pio.exe`. se ruleaza din PowerShell, cate o comanda odata.

daca apare `undefined reference` dupa adaugarea unui fisier sursa intr-o componenta, PlatformIO a pastrat configurarea CMake veche: se salveaza din nou `src/CMakeLists.txt` (data noua) sau se ruleaza `pio run -e esp32dev -t fullclean`.

`sdkconfig.esp32dev` este generat si nu intra in git. `sdkconfig.defaults` se citeste doar cand el lipseste, deci dupa o schimbare in defaults fisierul generat trebuie sters sau editat.

la incarcare: alimentarea de 12 V a incuietorii scoasa din priza, USB si VIN niciodata impreuna.

## configurare seriala

in monitorul serial (115200). fara configuratie completa reteaua nu porneste.

```text
wifi <ssid> <parola>
mqtt <host> <port> [user] [parola]
device <deviceId> <slot>
wifi2 <ssid> <parola> <host>    (optional, reteaua de rezerva)
wifi2 clear
net [primary | backup | auto]    (doar test, nu se salveaza)
show
reboot
```

- `wifi2` adauga o retea de rezerva (de exemplu hotspot-ul telefonului) cu hostul brokerului vazut din ea: IP sau `<nume-laptop>.local`. placa urmeaza apoi brokerul (laptopul): trece pe cealalta retea dupa 3 esecuri Wi-Fi sau dupa 60 s fara broker, fara sa opresti routerul. este o facilitate de test si dezvoltare, nu o cerinta din Master Plan. fara `wifi2` cutia se poarta exact ca inainte. ghidul pentru laptop si telefon: [HOTSPOT_SETUP.md](HOTSPOT_SETUP.md).
- `net` forteaza o retea pentru test sau revine la `auto`; dupa `reboot` este mereu `auto`.

- `show` afiseaza setarile fara parole, `clear` le sterge. schimbarile se aplica dupa `reboot`.
- valorile cu spatii se pun intre ghilimele. la tastare parolele apar ca `*`.
- `host` fara `mqtt://`. `deviceId` trebuie sa fie identic cu cel inregistrat in portal.
- parolele stau in NVS necriptat: cine are placa in mana le poate citi. nu exista valori implicite in cod.

## decizii

- **masina de stari separata de hardware.** `box_fsm_handle(event) -> actions` nu atinge pini: primeste evenimente si intoarce actiuni (puls, trimite cod, beep, ecran). asa se testeaza fiecare tranzitie pe PC, inclusiv timeout-urile si depasirea contorului de milisecunde. alternativa (logica direct in task-uri) nu se poate testa fara placa.
- **modul separat de stare.** planul enumera DEGRADED langa stari. in cod, `mode` (ONLINE sau DEGRADED) este separat de `state`, pentru ca o cutie degradata trece prin acelasi flux (cod, validare, deblocare, usa, cheie); se schimba doar cine valideaza codul. altfel fiecare stare ar fi trebuit dublata.
- **cutia porneste LOCKED si DEGRADED.** dupa reboot nimic nu este deschis, iar pana la conectare nu exista validare online.
- **releu activ pe HIGH.** modulul de kit folosit se aprinde cu 3,3 V pe S (`RELAY_ACTIVE_LOW false` in `src/app_config.h`), cu rezistor de 10 kohm de la S la GND. driverul suporta si un modul activ pe LOW (iesire open-drain), dar HW-307 a fost respins: 3,3 V nu il opreste. nivelul de oprire se scrie inainte ca pinul sa devina iesire, iar incuietoarea se initializeaza prima in `app_main`.
- **puls fara blocare.** `lock_pulse` porneste bobina si o opreste dintr-un `esp_timer`; durata maxima si pauza intre pulsuri protejeaza bobina (~2 A). daca timerul nu porneste, bobina se opreste imediat. fiecare puls apare in log ca `lock pulse on, 1000 ms` si `lock pulse off` (task-ul `app`, fara date sensibile); prin aceste linii testele pe placa verifica un singur clic al releului.
- **codul nu ramane in memorie.** `box_fsm_take_code` copiaza codul si il sterge din fsm; copia se sterge dupa trimitere cu `secure_wipe`. tastele si codul nu apar in log.
- **garda comenzilor.** `cmd_guard` retine ultimele 32 de `commandId` cu rezultatul lor: o comanda repetata nu se executa din nou, doar se retrimite ack-ul. fara ceas sincronizat orice comanda este refuzata (`no_clock`), pentru ca `expiresAt` nu se poate verifica.
- **id-ul unui UNLOCK se salveaza inainte de puls.** comenzile vazute sunt in NVS, deci un reset in timpul pulsului nu duce la o a doua deschidere. daca salvarea esueaza, cutia ramane incuiata (`storage`). o comanda refuzata ramane refuzata, pentru ca backend-ul poate reda deja codul.
- **reteaua si afisajul au task-uri proprii.** esp-mqtt isi tine lock-ul intern pana la 10 s la conectare, iar i2c asteapta fara timeout. `app_task` (fsm si incuietoare) le atinge doar prin cozi care nu blocheaza.
- **evenimentele pleaca pe rand.** un eveniment se sterge din coada abia dupa confirmarea broker-ului, iar urmatorul pleaca imediat dupa ea (`event_drain`); fara confirmare se retrimite dupa 15 s cu acelasi `messageId`. dupa golirea cozii se trimite status-ul cu starea senzorilor, ca in contract.
- **timp monoton pentru evenimente.** un eveniment produs inainte de prima ora valida (SNTP sau backend) primeste ora corecta la trimitere.
- **ora de la backend.** SNTP are prioritate; fara SNTP cutia ia ora din mesajul `TIME` trimis de backend la fiecare heartbeat si o tine pe ceasul monoton (`time_source`). refuza o ora mai veche decat data compilarii sau cu mai mult de 5 minute in urma.
- **cardul este decis doar de backend.** cutia citeste uid-ul si il trimite ca pe un cod; nu il compara cu nimic, nu il scrie in log si il sterge din memorie. in mod DEGRADED cardul este refuzat si ecranul cere un cod. un card refuzat nu intra in blocarea locala, ca sa nu blocheze oaspetii.
- **cititorul lipsa nu opreste cutia.** daca rc522 nu raspunde, apare o singura avertizare si un text pe ecran; tastatura, fsm-ul si incuietoarea merg mai departe, iar task-ul incearca din nou la 10 s.
- **watchdog pe task-uri.** daca `input` sau `app` se blocheaza 5 secunde, placa reporneste in LOCKED.
- **alimentarea.** fiecare citire este media jumatatii din mijloc a 16 esantioane, iar o schimbare de stare cere ca toate citirile sa ramana de partea cealalta a pragului 3 s (retea pierduta), 5 s (revenita) sau 30 s (baterie). o cutie pornita fara adaptor trimite `POWER_LOST` dupa aceleasi 3 s. retea si baterie amandoua sub 3 V inseamna divizoare nelegate: nu se trimite nimic, apare o singura linie in log. calibrarea si verificarea dupa montaj sunt in `POWER_CALIBRATION.md`.

## stadiu

| etapa | continut | stare |
|:--|:--|:--|
| 1 | structura, build, teste pe PC, CI | scrisa, CI ruleaza pe GitHub (`firmware.yml`) |
| 2 | masina de stari, garda comenzilor, timp, debounce | scrisa, teste pe PC, verificata pe placa |
| 3 | drivere: incuietoare, tastatura, senzori, buzzer; aplicatia cu task-uri | scrisa, verificata pe placa |
| 4 | afisaj OLED | scrisa, teste pe PC, verificata pe placa |
| 5 | configurare seriala, Wi-Fi, SNTP, MQTT (scan, commands, acks, events, status) | scrisa, teste pe PC pentru logica pura, rulata pe placa; fluxurile pana la etapa 8 verificate pe placa; SNTP ca rezerva de ceas neverificat pe placa |
| 6 | RFID (RC522) | scrisa, teste pe PC pentru logica pura, verificata pe placa |
| 7a | mod degradat: SYNC_CODES salvat in NVS, verificare PBKDF2 locala a codurilor offline | scrisa, teste pe PC, verificata pe placa |
| 7a+ | viteza PBKDF2: bucla SHA-256 proprie, task la prioritate 1, 240 MHz, limita de timp, benchmark de dezvoltare | scrisa, teste pe PC, verificata pe placa (28.7 s masurat inainte, aprox. 3,96 s dupa) |
| 7b | OFFLINE_CODE_USED, jurnal offline in NVS | scrisa, teste pe PC, verificata pe placa |
| 8 | alimentare (POWER_LOST, POWER_RESTORED, BATTERY_LOW) | implementata, pornita (`POWER_MAINS_ENABLED`, `POWER_BATTERY_ENABLED` true, `POWER_DEBUG_LOG` false), teste pe PC, verificata pe placa (owner, 15 dec 2026); baterie slaba simulata cu sursa reglabila: netestata pe placa, acoperita de teste automate |
| 9.9 | alimentare pregatita pentru baterie: calibrare (gain, offset, divizor) per canal in `app_config.h`, senzori deconectati fara evenimente, log de calibrare `POWER_DEBUG_LOG`, ghid `POWER_CALIBRATION.md` | scrisa, teste pe PC, calibrarea verificata pe placa (owner, 15 dec 2026, gain 1.0) |
| 9.7 | ora de la backend (`TIME`), jurnal NVS de 32 de evenimente cu conversia celui vechi, `droppedEvents` | scrisa, teste pe PC, neverificata pe placa |
| dev | retea Wi-Fi de rezerva (`wifi2`): placa urmeaza brokerul, schimbare dupa 3 esecuri Wi-Fi sau 60 s fara broker, fara scanare periodica, host de broker pentru fiecare retea, `.local` prin lwIP cu cache-ul DNS golit la schimbare, `net primary \| backup \| auto` doar in RAM | implementata, teste pe PC, verificata pe placa cu IP-uri (16 dec 2026: laptop pe hotspot si inapoi acasa, routerul pornit); hotspot oprit, `net` si `.local` netestate pe placa |

in mod DEGRADED cutia verifica local codul tastat (6 sau 8 cifre) fata de lista primita prin SYNC_CODES. verificarea ruleaza in task-ul `offline` si poate dura cateva secunde; timpul apare in log. o verificare care nu incape in 55 s este refuzata (cutia ramane incuiata). benchmark-ul de dezvoltare se porneste cu `OFFLINE_BENCH_ITERATIONS` din `src/app_config.h` (0 = oprit). fara ora primita prin SNTP sau de la backend (`TIME`) de la ultima pornire orice cod offline este refuzat. dupa 5 coduri refuzate cutia intra in LOCKOUT 5 minute.

## limitari cunoscute

- buzzer-ul este tratat ca activ (pornit/oprit); un buzzer pasiv ar avea nevoie de PWM.
- senzorii nelegati apar ca usa deschisa si cheie absenta (pull-up intern).
- mqtt fara tls deocamdata (codul este pregatit, dar oprit, neverificat pe placa).
- backend-ul afla ca un cod a fost folosit offline abia la reconectare, cand cutia trimite `OFFLINE_CODE_USED` din jurnal; pana atunci codul ramane activ in portal.
- NVS nu este criptat: verificatorii codurilor se pot citi cu acces fizic la placa.
- cu reteaua de rezerva configurata, ambele parole Wi-Fi raman in RAM cat timp ruleaza cutia, ca sa poata schimba reteaua fara reboot. fiecare schimbare de retea apare ca `MODE_CHANGED` (DEGRADED, apoi ONLINE). o trecere dupa laptop dureaza aproximativ 1,5-2 minute (estimat). cu laptopul oprit placa trece intruna de pe o retea pe alta, ramanand DEGRADED.
