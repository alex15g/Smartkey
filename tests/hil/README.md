# teste pe placa reala (hil)

teste pytest care ruleaza pe cutia reala: placa ESP32 legata prin USB la PC, backend si broker pornite din stiva de test. contractul verificat este `smartkey-backend/docs/mqtt-protocol.md`, iar comportamentul firmware-ului este cel din `smartkey-backend/docs/firmware/FIRMWARE.md`.

partea 1 contine tot ce merge fara o persoana langa cutie (marker `hil_auto`). partea 2 contine testele semi-automate (marker `hil_manual`): o persoana face actiunile fizice la cutie, testul ii spune pe consola ce sa faca, asteapta cu timeout linia reala din logul placii si verifica backend-ul si mesajele MQTT. ce nu poate verifica niciun test (portalul, emailurile reale, migrarea pe baza de dezvoltare) este in `MANUAL_ROUND.md`.

## structura

| ce | unde |
|:--|:--|
| fixture-uri: config, port serial, proxy, client mqtt, client http, cutia de test | `conftest.py` |
| parsarea logului serial, cautare cu timeout, ascunderea datelor de acces | `hil_tools/serial_log.py` |
| topicuri si mesaje (status, events, acks, comenzi) | `hil_tools/messages.py` |
| timeout-uri derivate din firmware si contract, asteptare cu limita | `hil_tools/waiting.py` |
| proxy TCP intre placa si broker, pentru DEGRADED | `hil_tools/broker_proxy.py` |
| ascultator mqtt (fara topicul `scan`) | `hil_tools/mqtt_observer.py` |
| apelurile API ale proprietarului | `hil_tools/backend_api.py` |
| portul serial: log, consola, reset prin DTR/RTS | `hil_tools/board.py` |
| pasi comuni (asteptare boot, ONLINE, verificare fara puls) | `hil_tools/box_flow.py` |
| consola persoanei: instructiuni, coduri, intrebari da/nu cu timeout | `hil_tools/operator.py` |
| un cod sau un uid care nu apare in repr, asertii sau traceback | `hil_tools/secret.py` |
| pasii cu persoana (actiune -> eveniment, un singur clic, marcaje in backend) | `hil_tools/person_flow.py` |
| runda manuala completa, pentru ce nu verifica un test | `MANUAL_ROUND.md` |
| testele uneltelor, fara placa | `tools_tests/` |
| testele pe placa | `board_tests/` |
| loguri si mesaje exemplu pentru testele uneltelor | `samples/` |
| stiva de test separata (postgres, broker, backend) | `stack/` |

mostrele din `samples/` sunt construite din textele de log ale firmware-ului si din exemplele contractului; nu sunt capturate de pe placa si nu contin date reale.

## instalare

din radacina repository-ului, in PowerShell:

```powershell
python -m venv tests\hil\.venv
.\tests\hil\.venv\Scripts\python.exe -m pip install -r tests\hil\requirements.txt
```

`requirements.txt` contine doar unelte de test (pytest, pyserial, paho-mqtt, requests). backend-ul, frontend-ul si firmware-ul nu primesc nicio dependenta noua. `.venv/` si `logs/` sunt ignorate de git.

## stiva de test (provizionarea fara datele de dezvoltare)

testele nu folosesc niciodata containerele de dezvoltare (`smartkey-postgres`, `smartkey-manual-postgres`, `smartkey-mosquitto`) si nici backend-ul pornit cu `mvn spring-boot:run`. pentru ele exista o stiva separata, dupa modelul `smartkey-backend/perf/`:

| container | rol | port pe PC |
|:--|:--|:--|
| `smartkey-hil-db` | postgres in memorie (tmpfs), dispare la oprire | nepublicat |
| `smartkey-hil-mosquitto` | broker anonim, aceeasi configuratie ca in dezvoltare | `127.0.0.1:1884` |
| `smartkey-hil-backend` | backend construit din `smartkey-backend`, profiluri `development,demo` | `127.0.0.1:8090` |

profilul `demo` creeaza proprietarul `demo@smartkey.local`, proprietatea si o cabana. la primul test, fixture-ul `test_box` inregistreaza cutia `HIL_DEVICE_ID` si ii leaga slotul `HIL_SLOT` de o cabana libera (de obicei cabana demo). rularile urmatoare le refolosesc. codurile de rezerva create de teste au eticheta `hil-auto` si sunt revocate la final (si la inceputul rularii urmatoare, daca o rulare a fost intrerupta). testele din partea 2 mai creeaza rezervari confirmate pe aceeasi cabana (oaspete `HIL Test Guest`, email pe domeniul rezervat `example.test`), anulate dupa test, si un card de staff cu eticheta `hil-manual`, revocat dupa test.

stiva de test porneste backend-ul cu `SMARTKEY_DOOR_OPEN_LIMIT` = `60s` (productia si dezvoltarea pastreaza 5 minute), ca testul pentru usa lasata deschisa sa dureze aproximativ 3 minute. dupa o actualizare a acestui director, `hil-stack.ps1 up` recreeaza containerul backend cu limita noua.

```powershell
powershell -ExecutionPolicy Bypass -File tests\hil\stack\hil-stack.ps1 up
. .\tests\hil\stack\hil-stack.ps1 env
#la final
powershell -ExecutionPolicy Bypass -File tests\hil\stack\hil-stack.ps1 down -RemoveImage
```

`up` genereaza o singura data parolele stivei si le pastreaza in `%LOCALAPPDATA%\smartkey-hil\stack-state.json`, in afara repository-ului. `env` (rulat cu punct in fata) seteaza variabilele `HIL_BACKEND_URL`, `HIL_OWNER_EMAIL`, `HIL_OWNER_PASSWORD`, `HIL_BROKER_HOST`, `HIL_BROKER_PORT` doar in sesiunea curenta, fara sa afiseze vreo valoare. `down` sterge containerele, datele si fisierul de stare.

ca protectie, testele refuza sa porneasca daca `HIL_BACKEND_URL` foloseste portul 8080 sau `HIL_BROKER_PORT` este 1883 (stiva de dezvoltare). `HIL_ALLOW_DEV_STACK=1` scoate protectia; nu este recomandat.

## montaj

- placa conectata prin USB la PC; portul se vede in Device Manager (de exemplu `COM5`). monitorul serial trebuie inchis, portul este folosit de teste
- placa provizionata cu `firmware\tools\provision.ps1`: Wi-Fi, `deviceId` = `HIL_DEVICE_ID`, slot = `HIL_SLOT`, broker = IP-ul PC-ului si portul **proxy-ului** (`HIL_PROXY_PORT`, implicit 1885), nu portul broker-ului. placa ajunge la broker doar prin proxy, pe care pytest il porneste la inceputul rularii; in afara testelor cutia ramane DEGRADED. la intrebarea scriptului despre reteaua de rezerva raspunzi `n`; daca placa are o retea de rezerva (`wifi2`), o stergi cu `wifi2 clear` inainte de rulare, ca placa sa nu schimbe reteaua in timpul testelor
- regula de firewall pentru intrare pe portul proxy-ului, creata o data de utilizator, ca administrator:
  `New-NetFirewallRule -DisplayName "SmartKey HIL proxy" -Direction Inbound -Protocol TCP -LocalPort 1885 -Action Allow -Profile Private`
- stiva de test pornita (`hil-stack.ps1 up`) si variabilele setate (`hil-stack.ps1 env`)
- usa compartimentului inchisa, cheia in cutie. testul de unlock deschide releul o data; alimentarea de 12 V a incuietorii poate ramane oprita (releul se vede in log, incuietoarea nu se misca). daca este pornita, usa nu trebuie sa se deschida singura
- adaptorul USB trebuie sa aiba circuitul obisnuit de auto-reset (DTR -> IO0, RTS -> EN), ca la DevKit

## variabile de mediu

doar numele; valorile nu se scriu in fisiere din repository.

| variabila | obligatorie | implicit | ce este |
|:--|:--|:--|:--|
| `HIL_SERIAL_PORT` | da | | portul serial al placii, de exemplu `COM5` |
| `HIL_SERIAL_BAUD` | nu | 115200 | viteza consolei |
| `HIL_DEVICE_ID` | da | | `deviceId`-ul placii, identic cu cel din `provision.ps1` |
| `HIL_SLOT` | nu | 1 | slotul placii |
| `HIL_BACKEND_URL` | da | | backend-ul stivei de test (setat de `hil-stack.ps1 env`) |
| `HIL_OWNER_EMAIL` | da | | proprietarul de test (setat de `env`) |
| `HIL_OWNER_PASSWORD` | da | | parola lui (setata de `env`, niciodata afisata) |
| `HIL_BROKER_HOST` | nu | 127.0.0.1 | broker-ul de test, vazut de PC |
| `HIL_BROKER_PORT` | nu | 1884 | portul lui |
| `HIL_BROKER_USER`, `HIL_BROKER_PASSWORD` | nu | | doar pentru un broker cu cont |
| `HIL_PROXY_BIND` | nu | 0.0.0.0 | adresa pe care asculta proxy-ul |
| `HIL_PROXY_PORT` | nu | 1885 | portul proxy-ului, configurat pe placa |
| `HIL_PBKDF2_MAX_US` | nu | 45000 | limita calibrarii PBKDF2 la pornire, in us per 1000 de iteratii (masurat: aprox. 33000) |
| `HIL_EXPECT_CLOCK` | nu | | `sntp` sau `backend`, daca testul trebuie sa verifice sursa de timp |
| `HIL_ALLOW_DEV_STACK` | nu | | `1` scoate protectia pentru stiva de dezvoltare |
| `HIL_STAFF_CARD_UID` | nu | | uid-ul cardului de staff folosit in partea 2 (8-20 caractere hex); fara el testele cu cardul de staff sunt sarite. nu se afiseaza si nu se scrie nicaieri, ajunge doar la API-ul stivei de test |

`HIL_SERIAL_PORT` si `HIL_DEVICE_ID` se seteaza de mana, de exemplu `$env:HIL_SERIAL_PORT = "COM5"`.

## rulare

din `tests\hil`:

| ce | comanda |
|:--|:--|
| testele uneltelor, fara placa (implicit) | `.\.venv\Scripts\python.exe -m pytest` |
| doar testele automate pe placa | `.\.venv\Scripts\python.exe -m pytest -m hil_auto` |
| un singur test pe placa | `.\.venv\Scripts\python.exe -m pytest -m hil_auto board_tests/test_commands.py::test_expired_unlock_is_refused_without_pulse` |
| un modul | `.\.venv\Scripts\python.exe -m pytest -m hil_auto board_tests/test_degraded.py` |
| tot (unelte si placa) | `.\.venv\Scripts\python.exe -m pytest -m "hil_auto or not hil_auto"` |
| lista testelor, fara rulare | `.\.venv\Scripts\python.exe -m pytest --collect-only -q -m hil_auto` |
| partea 2, cu persoana, fara testul lung | `.\.venv\Scripts\python.exe -m pytest -s -m "hil_manual and not hil_slow and not hil_power"` |
| partea 2, doar blocarea de 5 minute | `.\.venv\Scripts\python.exe -m pytest -s -m hil_slow` |
| partea 2, alimentare si baterie | `.\.venv\Scripts\python.exe -m pytest -s -m hil_power` |
| ora de la backend, separat (alta retea) | `.\.venv\Scripts\python.exe -m pytest -s -m hil_manual board_tests/test_manual_time_source.py` |

`pytest.ini` exclude implicit testele pe placa; optiunea `-m` din linia de comanda inlocuieste acest filtru. Windows PowerShell 5.1 nu transmite un argument gol, de aceea „tot” se scrie `-m "hil_auto or not hil_auto"`, nu `-m ""`.

fara variabile, testele pe placa se opresc la primul fixture cu lista variabilelor lipsa. logul serial al fiecarei rulari ajunge in `tests\hil\logs\serial-<data>.log`, cu SSID-ul, host-ul, portul si utilizatorul broker-ului ascunse.

o rulare completa `hil_auto` dureaza aproximativ 10-15 minute (trei reporniri ale placii, asteptari de heartbeat la 30 s, un unlock cu 15 s de asteptare a usii).

## ce face fiecare test pe placa

inainte si dupa fiecare test (fixture `online_box`) proxy-ul este refacut, backend-ul vede cutia online in modul `ONLINE`, iar masina de stari este `LOCKED`; altfel testul esueaza cu ultima stare vazuta. un `Guru Meditation`, `abort()`, watchdog sau brownout aparut in timpul testului il face sa esueze.

| fisier | test | ce verifica |
|:--|:--|:--|
| `test_boot.py` | (un singur reset prin DTR/RTS pentru tot modulul) | |
| | `test_boot_starts_locked_and_degraded_then_goes_online` | linia de start, configuratie completa, fara crash, prima schimbare de mod `DEGRADED -> ONLINE` |
| | `test_fsm_stays_locked_during_boot` | nicio schimbare de stare cat timp nimeni nu foloseste cutia |
| | `test_reset_reason_is_logged_and_not_a_crash` | motivul resetului apare si nu este `PANIC`, watchdog sau `BROWNOUT` |
| | `test_pbkdf2_calibration_is_within_limit` | calibrarea task-ului `offline` sub `HIL_PBKDF2_MAX_US` |
| | `test_offline_list_and_journal_are_read_at_boot` | lista de coduri si jurnalul citite din NVS, fara erori si fara evenimente pierdute |
| | `test_clock_source_is_logged_once` | exact o linie `clock source sntp` sau `backend`, si cea asteptata daca `HIL_EXPECT_CLOCK` este setata |
| | `test_first_status_after_boot_has_the_sensor_snapshot` | status cu `slots` pentru slotul placii |
| | `test_mode_change_after_boot_is_sent_in_time` | `MODE_CHANGED` `ONLINE`, `previousMode` `DEGRADED`, `late` false |
| `test_status_and_time.py` | `test_heartbeat_comes_every_30_seconds` | trei heartbeat-uri, intervale de 30 +/- 5 s |
| | `test_heartbeat_reports_online_mode_and_a_current_time` | `mode` `ONLINE`, `at` la cel mult 60 s de ora PC-ului, versiunea firmware egala cu cea din backend |
| | `test_backend_sees_the_box_online` | backend: `online`, `ONLINE`, `lastSeenAt` recent |
| | `test_backend_answers_a_heartbeat_with_time` | `TIME` in 5 s dupa un heartbeat, `epochSeconds` apropiat de ora PC-ului |
| | `test_old_time_is_refused_and_never_acknowledged` | un `TIME` din 2025 nu schimba ora cutiei, nu primeste ack si nu ajunge in task-ul `app` |
| `test_commands.py` | `test_owner_unlock_gives_one_pulse_and_an_ok_ack` | unlock prin API: ack `OK`, un singur puls (`-> UNLOCKING`), comanda `ACKED` in backend, inapoi `LOCKED` dupa 15 s fara usa |
| | `test_expired_unlock_is_refused_without_pulse` | `REJECTED` / `expired`, fara puls |
| | `test_unlock_for_another_slot_is_refused_without_pulse` | `REJECTED` / `wrong_slot`, fara puls |
| | `test_unsupported_command_is_refused` | `CAPTURE` -> `REJECTED` / `unsupported` |
| | `test_unlock_with_a_broken_slot_is_refused_as_invalid` | `REJECTED` / `invalid`, fara puls |
| | `test_deny_while_locked_changes_nothing` | `DENY` primeste `OK`, starea nu se schimba |
| | `test_refused_unlock_stays_refused_after_a_reboot` | acelasi `commandId` refuzat, trimis din nou dupa `reboot` cu termen valid, primeste acelasi refuz si nu deschide |
| `test_degraded.py` | `test_lost_link_goes_degraded_and_comes_back_in_order` | proxy taiat: `ONLINE -> DEGRADED`, last will `{online:false}`, backend offline, unlock refuzat de API cu 409, stare neschimbata; proxy refacut: `DEGRADED` (`late`, `previousMode` `ONLINE`, `occurredAt` = momentul taierii) inaintea `ONLINE`, apoi snapshot, evenimentul salvat in backend |
| | `test_offline_journal_survives_a_reboot` | proxy taiat, `reboot`: jurnalul are cel putin un eveniment la pornire, nimic pierdut; dupa revenire `MODE_CHANGED` `DEGRADED` vine cu momentul de dinainte de repornire |
| `test_offline_codes.py` | `test_new_backup_code_reaches_the_box` | cod de rezerva creat prin API: `SYNC_CODES` cu ack `OK`, `ACKED` in backend, lista salvata pe cutie, codul `synced` |
| | `test_code_list_survives_a_reboot` | dupa `reboot` cutia raporteaza aceeasi versiune si acelasi numar de coduri |
| | `test_revoked_code_leaves_the_box` | revocarea trimite o lista noua, cu versiune mai mare si un cod mai putin |

comenzile negative sunt publicate direct pe topicul `commands` al broker-ului de test, cum le-ar trimite backend-ul. backend-ul de test logheaza ack-urile lor ca ack-uri pentru comenzi necunoscute si nu schimba nimic.

## partea 2: teste cu o persoana la cutie (`hil_manual`)

firmware-ul nu are si nu va avea o comanda care injecteaza taste sau coduri; codurile le tasteaza persoana. testul:

- scrie instructiunile si codurile direct in terminal (`CONOUT$` pe Windows), nu in stdout, deci un cod nu ajunge intr-o iesire redirectionata, in `logs/` sau intr-un raport. de aceea testele cer `pytest -s` si un terminal interactiv; fara `-s` se opresc la primul test cu un mesaj clar
- asteapta, cu timeout, linia reala din logul placii (`event DOOR_OPENED`, `code submitted, 6 digits`, `screen DENIED (0/6)`, `lock pulse on, 1000 ms` / `lock pulse off`); o persoana are 120 s pentru o actiune, usa trebuie deschisa in 15 s dupa clic
- verifica apoi backend-ul (evenimente noi fata de un marcaj, `occurredAt` la cel mult 10 s de momentul liniei din log, starea slotului, statusul rezervarii) si mesajele MQTT
- pune intrebari da/nu (`d`/`n`, apoi Enter) doar pentru ce se vede sau se aude: ecranul, buzzer-ul, incuietoarea
- la inceputul si la sfarsitul fiecarui test (fixture `manual_box`) aduce compartimentul in starea de pornire: proxy refacut, cutia ONLINE, usa inchisa, cheia in cutie; daca nu este asa, ghideaza persoana (inchide usa, sau deschide cutia ca sa puna cheia la loc)

### montaj pentru partea 2

- tot ce cere partea 1, plus: tastatura, cititorul RFID, ecranul, buzzer-ul, senzorii de usa si cheie montati; alimentarea de 12 V a incuietorii pornita (testele vizuale verifica miscarea)
- o persoana langa cutie si langa PC (citeste consola, apasa Enter, raspunde d/n)
- pentru testele cu card: un card de staff cu uid-ul in `HIL_STAFF_CARD_UID` si un al doilea card sau tag, neinregistrat
- usa compartimentului: daca incuietoarea prinde usa la fiecare inchidere, testul de jurnal plin se face tinand usa deschisa si actionand senzorul usii cu mana
- ora de la backend: placa provizionata inainte de pytest pe o retea fara internet (vezi ghidul afisat de test); modulul se ruleaza separat

### durata

| ce | aprox. |
|:--|:--|
| `hil_manual` fara `hil_slow` si `hil_power` | 35-50 minute |
| `hil_slow` (blocarea de 5 minute, cu pauza de pana la 5 minute daca au existat refuzuri recente) | 8-13 minute |
| `test_manual_time_source.py` (fara reprovizionare) | 5 minute |
| `hil_power`, dupa montarea circuitului | 5 minute |

### ce face fiecare test cu persoana

| fisier | test | ce face persoana | ce verifica testul |
|:--|:--|:--|:--|
| `test_manual_lockout.py` (`hil_slow`) | `test_five_wrong_codes_lock_the_box_for_five_minutes` | tasteaza 5 coduri gresite afisate, apasa taste in timpul blocarii, apoi o cifra si `*` | inainte: un unlock de proprietar sterge refuzurile numarate de cutie, iar testul asteapta sa iasa din fereastra de 5 minute refuzurile vechi; 4 x `DENY` si ecran `DENIED`, la al cincilea `VALIDATING -> LOCKOUT` si ecran `LOCKED_OUT`, `ACCESS_LOCKED_OUT` o singura data in backend, tastele ignorate, deblocare dupa 300 +/- 10 s, tastatura merge din nou, niciun clic |
| `test_manual_access.py` | `test_arrival_pin_opens_online_and_a_wrong_code_is_refused` | tasteaza PIN-ul de sosire, nu deschide usa; apoi un cod gresit | `UNLOCK`, un singur clic, ecran `OPEN`, `SCAN_ACCEPTED`, rezervarea ramane `CONFIRMED`; codul gresit: `DENY`, ecran `DENIED`, niciun clic, `SCAN_REJECTED` cu `DENIED` |
| | `test_backup_code_opens_offline_and_is_reported_after_the_reconnect` | tasteaza codul de rezerva de 8 cifre cu legatura taiata | lista ajunge pe cutie prin `SYNC_CODES`, proxy taiat, `offline code accepted`, un singur clic; dupa revenire `OFFLINE_CODE_USED` (`late`) pe MQTT si o singura data in backend, cu momentul acceptarii, `BACKUP_CODE_USED`, codul marcat folosit |
| `test_manual_door_key.py` | `test_door_and_key_events_reach_the_backend_with_their_moments` | dupa unlock: deschide usa, scoate cheia, o pune la loc, inchide usa | `DOOR_OPENED`, `KEY_REMOVED`, `KEY_RETURNED`, `DOOR_CLOSED` cate o data, cu momentele liniilor din log si in aceasta ordine; fara `UNAUTHORIZED_DOOR_OPEN` sau `KEY_STATE_CONFLICT`; slot `CLOSED` / `IN_BOX` |
| | `test_door_left_open_alerts_once_per_episode` | deschide usa si o lasa deschisa aproximativ 3 minute | `DOOR_LEFT_OPEN` cu momentul deschiderii + 60 s, tot una dupa inca doua rulari ale verificarii, o singura notificare `DEVICE_DOOR_LEFT_OPEN` |
| `test_manual_checkin.py` | `test_a_staff_card_opening_never_checks_in` | cu cardul de staff: deschide, scoate cheia, inchide; apoi pune cheia la loc | `STAFF_CARD_USED`, cheia `WITH_GUEST`, rezervarea ramane `CONFIRMED` (cazul A) |
| | `test_b_arrival_pin_door_key_door_checks_in_and_the_pin_is_then_refused` | PIN de sosire, usa, cheia, usa; acelasi PIN din nou; PIN de plecare si cheia la loc | `CHECKED_IN`, PIN-ul de sosire refuzat apoi, check-out `CHECKED_OUT` cu PIN-ul de plecare (cazul B) |
| | `test_c_arrival_pin_with_the_key_already_out_opens_and_alerts` | scoate cheia dupa un unlock de proprietar; tasteaza PIN-ul de sosire; pune cheia la loc | cutia deschide, `ARRIVAL_KEY_MISSING`, rezervarea ramane `CONFIRMED` (cazul C) |
| `test_manual_card.py` | `test_registered_staff_card_opens` | apropie cardul de staff, nu deschide usa | `UNLOCK`, un singur clic, `STAFF_CARD_USED`, `lastUsedAt` setat, uid-ul nu apare in logul serial |
| | `test_unknown_card_is_refused` | apropie un card neinregistrat | `DENY`, ecran `CARD_DENIED`, niciun clic, `STAFF_CARD_REJECTED` |
| `test_manual_visual.py` | `test_idle_screen_shows_locked_and_online` | raspunde d/n | ecranul `SMARTKEY` / `INTRODU CODUL`, `ONLINE WIFI+ MQTT+` |
| | `test_unlock_shows_open_beeps_once_and_moves_the_lock` | priveste si asculta, raspunde d/n | un singur clic in log; ecran `OK` / `DESCHIDE USA`, un bip scurt, incuietoarea se misca o data si revine |
| | `test_refused_code_shows_refused_and_a_long_beep` | tasteaza un cod gresit, raspunde d/n | `REFUZAT` / `COD NEACCEPTAT`, bip lung, incuietoarea nemiscata |
| | `test_degraded_screen_after_the_link_is_cut` | raspunde d/n | cu proxy taiat `DEGRADED WIFI+ MQTT-`, apoi din nou `ONLINE` |
| `test_manual_time_source.py` | `test_box_uses_backend_time_without_sntp` | pregateste reteaua fara internet dupa ghid; deschide si inchide usa | dupa reset: `clock source backend`, mod `ONLINE`, nicio ora refuzata, `MODE_CHANGED` si heartbeat cu ora corecta, usa cu momentele corecte in backend. raspunsul `n` la intrebarea de inceput sare testul |
| `test_manual_journal.py` | `test_full_journal_reports_the_lost_events` | dupa unlock deschide usa, apoi cu legatura taiata o misca de 35 de ori, la comanda | 36 de evenimente in jurnalul de 32, 4 pierdute (`journal full`), dupa revenire suma `droppedEvents` de pe MQTT = evenimentele pierdute, linia `... events were lost ...` cu acelasi numar, evenimentele de usa ramase ajung toate. backend-ul nu salveaza `droppedEvents`, de aceea se verifica mesajul MQTT. deschiderile offline pot da mai tarziu alerte de usa fara cod in backend; sunt asteptate |
| `test_manual_power.py` (`hil_power`) | `test_unplugged_adapter_gives_power_lost_then_power_restored` | confirma ca bateria este montata pe sina, apoi scoate si pune la loc cablul adaptorului de 19,5 V (placa ramane pe USB) | `POWER_LOST` (asteptat pana la 90 s), ecran `FARA CURENT`, `POWER_RESTORED`, cate unul singur. raspunsul `n` la intrebarea despre baterie sare testul |
| | `test_low_battery_gives_one_battery_low` | coboara sursa reglabila pusa in locul bateriei la 11,5 V (sub pragul de 11,8 V), adaptorul scos; la final ridica sursa la 13,3 V si pune adaptorul la loc (revenirea cere peste 12,6 V timp de 30 s) | `BATTERY_LOW` o singura data, ecran `FARA CURENT BAT SLABA` (adaptorul scos inseamna si curent pierdut) |

testele `hil_power` sunt sarite cu motivul afisat doar cat timp `POWER_MAINS_ENABLED` sau `POWER_BATTERY_ENABLED` sunt `false` in `firmware/src/app_config.h` (citite direct din fisier). ambele flaguri sunt acum `true` (divizoarele si bateria sunt montate, vezi [WIRING.md](../../smartkey-backend/docs/hardware/WIRING.md)), deci testele `hil_power` **ruleaza acum si cer un operator la placa** (scoate adaptorul, sursa reglabila). testele pytest `hil_power` nu au fost rulate inca; aceleasi verificari au fost facute de mana de owner pe 15 dec 2026 (verificat pe placa, rezultatele in [BOARD_VERIFICATION.md](../../smartkey-backend/docs/firmware/BOARD_VERIFICATION.md)). baterie slaba simulata cu sursa reglabila: netestata pe placa, acoperita de teste automate.

alimentarea cutiei: adaptorul este de 19,5 V, urmat de un convertor XL4015 care da aproximativ 14 V pe sina. alimentarea de 12 V a incuietorii este separata si ramane de 12 V.

atentie la testul de retea: bateria trebuie sa fie montata pe sina si `POWER_BATTERY_ENABLED` sa fie `true`. fara baterie ambele canale citesc 0 V, firmware-ul le trateaza ca senzori deconectati si nu emite `POWER_LOST`.

dupa scoaterea adaptorului, condensatoarele XL4015 se descarca doar prin divizor (aproximativ 230 kohm), iar tensiunea scade in zeci de secunde; de aceea testul asteapta pana la 90 s. daca durata deranjeaza, solutia hardware este un rezistor de descarcare de aproximativ 4,7 kohm la iesirea XL4015, inainte de D1.

### ce ramane complet manual

| ce | de ce |
|:--|:--|
| notificarile si datele vazute in portal, dupa reincarcare | portalul ruleaza doar pe stiva de dezvoltare; testele folosesc API-ul, nu interfata |
| emailuri cu SMTP real si fusul orar al proprietatii | stiva de test nu are SMTP; un email real se verifica in cutia postala |
| sarcina de curatenie, editarea (R15), prelungirea, reemiterea PIN-ului de plecare (D4A) | se verifica din portal, impreuna cu emailurile |
| migrarea V46 pe baza de dezvoltare | testele nu ating niciodata baza de dezvoltare |
| Wi-Fi pierdut (nu doar broker-ul) | cere oprirea retelei sau a routerului |

pasii acestora sunt in `MANUAL_ROUND.md`.

## securitate

- testele nu se aboneaza niciodata la `smartkey/devices/{id}/scan` (`hil_tools.messages.topic` refuza canalul)
- din comenzi se pastreaza doar `commandId`, `type`, `slot`, `source` si `epochSeconds`; lista `SYNC_CODES` (salt, hash) nu este retinuta si nu apare in erori
- PIN-ul unui cod de rezerva este scos din raspunsul API inainte sa ajunga la test
- erorile API arata doar `detail` din raspunsul de problema, nu corpul raspunsului
- logul serial salvat ascunde SSID-ul, host-ul, portul si utilizatorul broker-ului; firmware-ul nu scrie coduri, uid-uri sau parole
- testele trimit prin consola seriala doar `reboot`, niciodata o parola sau o configuratie
- un cod pe care il tasteaza persoana (PIN de sosire sau de plecare, cod de rezerva, cod gresit) este tinut intr-un `Secret` si apare doar in terminal, in momentul in care e nevoie de el; nu intra in stdout, in `logs/`, in mesajele de eroare sau in traceback (`repr` arata `Secret(<hidden>)`)
- uid-ul cardului de staff vine doar din `HIL_STAFF_CARD_UID`, merge doar in corpul cererii catre API-ul stivei de test, iar testul verifica ca nu apare in logul serial
- nu rula partea 2 cu iesirea redirectionata intr-un fisier si nu face capturi de ecran ale consolei cu coduri
