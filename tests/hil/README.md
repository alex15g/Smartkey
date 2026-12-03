# teste pe placa reala (hil)

teste pytest care ruleaza pe cutia reala: placa ESP32 legata prin USB la PC, backend si broker pornite din stiva de test. contractul verificat este `smartkey-backend/docs/mqtt-protocol.md`, iar comportamentul firmware-ului este cel din `smartkey-backend/docs/firmware/FIRMWARE.md`.

partea 1 (acest director) contine tot ce merge fara o persoana langa cutie (marker `hil_auto`). markerul `hil_manual` este rezervat pentru partea 2.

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

profilul `demo` creeaza proprietarul `demo@smartkey.local`, proprietatea si o cabana. la primul test, fixture-ul `test_box` inregistreaza cutia `HIL_DEVICE_ID` si ii leaga slotul `HIL_SLOT` de o cabana libera (de obicei cabana demo). rularile urmatoare le refolosesc. codurile de rezerva create de teste au eticheta `hil-auto` si sunt revocate la final (si la inceputul rularii urmatoare, daca o rulare a fost intrerupta).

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
- placa provizionata cu `firmware\tools\provision.ps1`: Wi-Fi, `deviceId` = `HIL_DEVICE_ID`, slot = `HIL_SLOT`, broker = IP-ul PC-ului si portul **proxy-ului** (`HIL_PROXY_PORT`, implicit 1885), nu portul broker-ului. placa ajunge la broker doar prin proxy, pe care pytest il porneste la inceputul rularii; in afara testelor cutia ramane DEGRADED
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

## ce nu este automat (partea 2)

| scenariu | de ce |
|:--|:--|
| cod de oaspete tastat online, cod de rezerva tastat offline (PBKDF2 pe cutie, `OFFLINE_CODE_USED`) | firmware-ul nu are o cale de intrare pentru taste in afara tastaturii; PIN-ul nu este pastrat de teste |
| blocarea dupa 5 refuzuri si numaratoarea `ASTEAPTA mm:ss` | un refuz conteaza doar in starea `VALIDATING`, la care se ajunge numai cu un cod tastat; un `DENY` trimis in `LOCKED` este ignorat |
| usa si cheia (`DOOR_OPENED`, `KEY_REMOVED`, `KEY_RETURNED`, `DOOR_CLOSED`, check-in/check-out) | senzorii sunt mecanici |
| card RFID de personal | cardul trebuie apropiat fizic; uid-ul nu poate fi trimis de test fara sa fie secret in test |
| ecranul OLED si buzzer-ul | nu exista o iesire citibila de PC |
| incuietoarea care se misca | releul se vede doar in log; miscarea se verifica de o persoana |
| sursa de timp `backend` cand SNTP lipseste | cere o retea fara internet (sau blocarea `pool.ntp.org` pe router); testul o verifica doar cu `HIL_EXPECT_CLOCK=backend` |
| `POWER_LOST` / `POWER_RESTORED`, `BATTERY_LOW` | cer scoaterea adaptorului si divizorul montat (`POWER_MAINS_ENABLED`) |
| Wi-Fi pierdut (nu doar broker-ul) | cere oprirea retelei sau a routerului |
| jurnal plin (32 de evenimente) si `droppedEvents` | cere multe evenimente de usa sau cheie in modul offline |

## securitate

- testele nu se aboneaza niciodata la `smartkey/devices/{id}/scan` (`hil_tools.messages.topic` refuza canalul)
- din comenzi se pastreaza doar `commandId`, `type`, `slot`, `source` si `epochSeconds`; lista `SYNC_CODES` (salt, hash) nu este retinuta si nu apare in erori
- PIN-ul unui cod de rezerva este scos din raspunsul API inainte sa ajunga la test
- erorile API arata doar `detail` din raspunsul de problema, nu corpul raspunsului
- logul serial salvat ascunde SSID-ul, host-ul, portul si utilizatorul broker-ului; firmware-ul nu scrie coduri, uid-uri sau parole
- testele trimit prin consola seriala doar `reboot`, niciodata o parola sau o configuratie
