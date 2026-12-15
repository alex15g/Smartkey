# calibrarea masurarii alimentarii

ghid pas cu pas pentru cine face prima data asa ceva. la final cutia trimite corect `POWER_LOST`, `POWER_RESTORED` si `BATTERY_LOW`, cu tensiunile din log apropiate de cele masurate cu multimetrul.

toate valorile de schimbat sunt intr-un singur fisier: `src/app_config.h`.

stare: verificat pe placa (owner), 15 dec 2026. gain ramane 1.0 pe ambele linii, `POWER_DEBUG_LOG` este din nou `false`. netestat pe placa, acoperit de teste automate: baterie slaba simulata cu sursa reglabila (sectiunea 5a). rezultatele sunt in [BOARD_VERIFICATION.md](../smartkey-backend/docs/firmware/BOARD_VERIFICATION.md).

## 1. ce trebuie sa fie gata inainte

montajul final:

```text
adaptor -> XL4015 -> dioda D1 -> sina+
                |                  |-- baterie 12 V (siguranta, direct pe sina+)
                |                  |-- LM2596 -> 5 V -> ESP32 (VIN)
                |                  |-- divizor baterie -> GPIO35
                |-- divizor retea -> GPIO34 (inainte de D1)
```

rezistentele, tensiunile masurate pe montaj (cu adaptor si doar pe baterie) si cablajul complet sunt in [WIRING.md](../smartkey-backend/docs/hardware/WIRING.md).

- divizorul de retea ia tensiunea de la iesirea XL4015, **inainte** de D1. cand adaptorul e scos, D1 nu lasa bateria sa ajunga acolo, asa ca tensiunea masurata scade spre 0 V.
- divizorul de baterie ia tensiunea de pe sina (partea bateriei a lui D1).
- raportul fiecarui divizor este (rezistenta de sus + rezistenta de jos) / rezistenta de jos; valorile, tensiunile de pe pin masurate cu multimetrul si starea condensatoarelor de 100 nF sunt in [WIRING.md](../smartkey-backend/docs/hardware/WIRING.md).
- cu adaptorul conectat, divizorul de baterie arata tensiunea de incarcare de pe sina+, nu tensiunea reala a bateriei. nivelul real se vede doar pe baterie.
- GND-ul divizoarelor, al LM2596 si al ESP32 este comun.
- **niciodata** 12 V direct pe GPIO34 sau GPIO35. pinul suporta cel mult 3.3 V; masurarea citeste corect intre aprox 0.1 V si 1.25 V pe pin (2.3 V - 28 V pe sina).

ai nevoie de: multimetru, cablu USB, PC cu PlatformIO. pentru testul de baterie slaba, ideal o sursa de laborator reglabila (0-15 V, cel putin 2 A).

### verificari fara placa (cu alimentarea oprita)

1. masoara fiecare rezistenta cu multimetrul pe ohmi. noteaza valorile reale (de ex. 218.6 kohm si 10.02 kohm).
2. daca difera cu mai mult de 1% de valorile din WIRING.md, scrie valorile reale in `POWER_MAINS_DIVIDER_TOP_OHM`, `POWER_MAINS_DIVIDER_BOTTOM_OHM`, `POWER_BATTERY_DIVIDER_TOP_OHM`, `POWER_BATTERY_DIVIDER_BOTTOM_OHM` (in ohmi, de ex. `218600`).

### verificari cu alimentarea pornita, inainte de a lega pinii

1. porneste adaptorul fara ESP32 legat la divizoare.
2. masoara tensiunea pe punctul de mijloc al fiecarui divizor (unde va intra pinul), fata de GND. trebuie sa fie valoarea de pe pin din WIRING.md. **daca vezi peste 1.3 V, nu lega pinul**: divizorul e gresit.

## 2. flagurile pentru calibrare

in `src/app_config.h`:

| flag | valoare in timpul calibrarii | de ce |
|:--|:--|:--|
| `POWER_MAINS_ENABLED` | `true` | porneste masurarea |
| `POWER_BATTERY_ENABLED` | `true` (daca bateria si divizorul ei sunt montate) | masoara si bateria |
| `POWER_DEBUG_LOG` | `true` | scrie tensiunile in log la 10 s |

`POWER_MAINS_GAIN` / `POWER_BATTERY_GAIN` trebuie sa fie `1.0f` si `POWER_MAINS_OFFSET_MV` / `POWER_BATTERY_OFFSET_MV` trebuie sa fie `0` la prima calibrare.

apoi, din PowerShell, in folderul `firmware`:

```powershell
pio run -e esp32dev -t upload
pio device monitor
```

(la incarcare respecta regula din README: USB si VIN niciodata impreuna; incarca firmware-ul inainte de a alimenta placa din LM2596.)

## 3. ce scrie in log

la fiecare 10 s apare o linie de forma (valorile sunt un **exemplu**, nu cele masurate pe montaj):

```text
I (12345) power: calibration: mains 13.95 V (divider 13.95 V, pin 607 mV, adc 1712); battery 13.38 V (divider 13.38 V, pin 582 mV, adc 1640)
```

- primul numar (`13.95 V`) este tensiunea folosita pentru decizii, dupa gain si offset;
- `divider` este tensiunea doar cu raportul divizorului, fara corectie (cu gain 1.0 si offset 0 sunt egale);
- `pin` este tensiunea calculata pe pin, `adc` este valoarea bruta a convertorului (0-4095).

alte linii utile:

- `power sensors look disconnected ...`: ambele tensiuni sunt sub 3 V. placa merge de pe USB si sina nu e alimentata, sau divizoarele nu sunt legate. in aceasta stare nu se trimite niciun eveniment; verificarea continua la fiecare secunda si scrie `power sensors read again` cand revin tensiunile.
- `mains lost, ...` / `mains restored, ...` / `battery low, ...` / `battery good again, ...`: schimbarile de stare, cu tensiunea din acel moment.

## 4. compararea cu multimetrul

asteapta 2-3 minute dupa pornire (se stabilizeaza temperatura). fa fiecare masurare de 3 ori si foloseste media.

- **retea**: multimetrul pe iesirea XL4015, **inainte** de D1 (acolo e legat divizorul de retea), fata de GND. compari cu `mains ... (divider X V ...)`.
- **baterie**: multimetrul pe bornele bateriei / sina, fata de GND. compari cu `battery ... (divider X V ...)`.

daca diferenta este sub 0.10 V, nu schimba nimic. altfel, calculeaza corectia.

### varianta simpla: un singur punct (doar gain)

cand ai doar adaptorul si bateria:

```text
gain = tensiune multimetru / tensiune divider din log
offset = 0
```

exemplu: logul arata `divider 13.20 V`, multimetrul arata 13.45 V.

```text
gain = 13.45 / 13.20 = 1.0189
```

in `app_config.h`: `#define POWER_MAINS_GAIN 1.0189f` (cu `f` la final). dupa incarcare, logul arata 13.45 V.

verificare in al doilea punct: scoate adaptorul. compara cu tensiunea de pe sina doar pe baterie din WIRING.md. compara din nou linia `battery`. daca si aici diferenta este sub 0.10 V, ai terminat.

### varianta cu doua puncte (gain si offset)

folosita cand varianta simpla e buna intr-un punct dar gresita in altul. ai nevoie de o sursa reglabila pusa **in locul adaptorului** (pentru retea) sau **in locul bateriei** (pentru baterie). alege doua tensiuni departate, de ex. 10 V si 14 V. doua puncte apropiate (de ex. 12.6 V si 13.4 V) dau un gain gresit, pentru ca o eroare de 0.01 V a multimetrului se mareste mult.

```text
gain   = (M2 - M1) / (L2 - L1)
offset = M1 - gain * L1          (in volti, apoi inmultit cu 1000 pentru mV)
```

unde `L1`, `L2` sunt valorile `divider` din log si `M1`, `M2` valorile multimetrului.

exemplu: la 10 V logul arata 9.85 V, la 14 V logul arata 13.78 V; multimetrul arata 10.00 V si 14.00 V.

```text
gain   = (14.00 - 10.00) / (13.78 - 9.85) = 4.00 / 3.93 = 1.0178
offset = 10.00 - 1.0178 * 9.85 = 10.00 - 10.025 = -0.025 V = -25 mV
```

in `app_config.h`:

```c
#define POWER_MAINS_GAIN 1.0178f
#define POWER_MAINS_OFFSET_MV -25
```

verificare: 13.78 * 1.0178 - 0.025 = 14.00 V. ambele exemple sunt verificate in `test/test_power_monitor` (`test_calibration_examples_of_the_guide`).

dupa fiecare schimbare: `pio run -e esp32dev -t upload`, apoi verifici din nou linia din log. calculul se face mereu din valoarea `divider` (fara corectie), nu din primul numar.

## 5. verificarea evenimentelor

pentru fiecare test, in monitorul serial apare linia `event <NUME>`; in portal evenimentul apare la cutie cand aceasta e online.

### POWER_LOST

1. cutia merge cu adaptorul si bateria, linia de log arata tensiunea de retea de cand adaptorul e pus (vezi WIRING.md).
2. scoate cablul adaptorului din priza.
3. asteptat: dupa aprox 3 s de la momentul in care tensiunea de retea scade sub 9 V: `mains lost, ...`, `event POWER_LOST`, ecranul arata `FARA CURENT`. cutia merge mai departe pe baterie.

atentie: dupa scoaterea adaptorului, condensatorii XL4015 se descarca doar prin divizor (230 kohm), deci tensiunea poate scadea lent. cu `POWER_DEBUG_LOG` pornit vezi cat dureaza pana scade sub 9 V. daca dureaza mai mult de 5 s, discuta montarea unui rezistor de descarcare intre iesirea XL4015 (inainte de D1) si GND. pe montajul actual nu este necesar (vezi [WIRING.md](../smartkey-backend/docs/hardware/WIRING.md)).

### POWER_RESTORED

1. pune adaptorul la loc.
2. asteptat: dupa 5 s peste 10.5 V: `mains restored, ...`, `event POWER_RESTORED`, `FARA CURENT` dispare de pe ecran.
3. un singur `POWER_LOST` si un singur `POWER_RESTORED` pentru o scoatere; nimic in plus cat timp alimentarea ramane la fel.

### pornire fara retea

1. opreste cutia (scoate adaptorul si deconecteaza bateria sau VIN).
2. leaga bateria, fara adaptor. cutia porneste de pe baterie.
3. asteptat: dupa aprox 3 s `event POWER_LOST`. decizia: o cutie care porneste pe baterie trimite `POWER_LOST`, pentru ca proprietarul trebuie sa stie ca reteaua lipseste. evenimentul intra in jurnalul offline si pleaca dupa conectare, cu `late` si cu ora data de SNTP sau de backend (`TIME`), ca orice alt eveniment produs inainte de conectare.

### BATTERY_LOW, fara a distruge bateria

o baterie plumb-acid de 12 V se strica daca e descarcata sub 10.5 V. **nu o descarca intentionat**. alege una din variante:

**a) sursa reglabila in locul bateriei (recomandat)**

1. deconecteaza bateria. leaga sursa reglabila pe sina, in locul ei, pornita la 12.5 V, limitata la 2 A.
2. scoate adaptorul. cutia merge de pe sursa.
3. coboara sursa la 11.5 V si las-o asa cel putin 35 s.
4. asteptat: dupa 30 s sub 11.8 V: `battery low, ...`, `event BATTERY_LOW`, ecranul arata `FARA CURENT BAT SLABA` (retea lipsa si baterie slaba).
5. ridica sursa la 13.3 V (ca adaptorul), pune adaptorul la loc. dupa 30 s peste 12.6 V apare `battery good again` (fara eveniment, contractul nu are unul). sub 12.6 V starea ramane slaba.
6. nu cobori sub 10 V: LM2596 are nevoie de cativa volti peste 5 V.

**b) prag ridicat temporar, cu bateria reala**

bateria plina are aprox 12.6-12.8 V in repaus. ridici temporar pragul ca bateria buna sa para slaba:

```c
#define POWER_BATTERY_LOW_MV 13000   //temporar, valoarea finala 11800
#define POWER_BATTERY_OK_MV 13600    //temporar, valoarea finala 12600
```

`POWER_BATTERY_LOW_MV` trebuie sa ramana mai mic decat `POWER_BATTERY_OK_MV`. incarci firmware-ul, scoti adaptorul, astepti 30 s: apare `BATTERY_LOW`. pui adaptorul la loc (sina urca la aprox 13.4 V, sub 13.6 V, deci starea ramane slaba pana pui valorile finale). **pune imediat valorile finale inapoi** si incarca din nou firmware-ul.

## 6. valorile finale

dupa ce totul merge:

| setare | valoare finala |
|:--|:--|
| `POWER_DEBUG_LOG` | `false` (fara el nu se scrie nimic periodic) |
| `POWER_MAINS_ENABLED` | `true` pentru cutia montata cu divizorul de retea |
| `POWER_BATTERY_ENABLED` | `true` pentru cutia montata cu bateria si divizorul ei |
| `POWER_MAINS_GAIN`, `POWER_MAINS_OFFSET_MV`, `POWER_BATTERY_GAIN`, `POWER_BATTERY_OFFSET_MV` | valorile gasite la pasul 4 |
| `POWER_*_DIVIDER_*_OHM` | valorile masurate ale rezistentelor |
| `POWER_MAINS_LOST_MV` 9000, `POWER_MAINS_RESTORED_MV` 10500, `POWER_MAINS_LOST_MS` 3000, `POWER_MAINS_RESTORED_MS` 5000 | neschimbate |
| `POWER_BATTERY_LOW_MV` 11800, `POWER_BATTERY_OK_MV` 12600, `POWER_BATTERY_LOW_MS` 30000, `POWER_BATTERY_OK_MS` 30000 | inapoi la acestea daca le-ai schimbat la 5b |

incarci firmware-ul final si rulezi testele pe placa: `tests/hil`, cu `-m hil_power`.

o placa de dezvoltare fara divizoare trebuie sa ramana cu `POWER_MAINS_ENABLED false`: un pin neconectat are o tensiune aleatorie si poate da un `POWER_LOST` fals.

## 7. probleme frecvente

| ce vezi | cauza probabila |
|:--|:--|
| `power sensors look disconnected` cu adaptorul pus | placa merge de pe USB, sina nu e alimentata, sau lipseste GND-ul comun |
| retea aprox 0 V cu adaptorul pus, bateria corecta | divizorul de retea nu e legat la iesirea XL4015 (fir rupt) sau lipseste legatura la GPIO34 |
| retea aprox egala cu bateria dupa scoaterea adaptorului | divizorul de retea e legat dupa D1 (pe sina): mut-l inainte de D1 |
| valori care sar cu peste 0.5 V intre linii | fir lung sau neecranat spre pin; un condensator de 100 nF intre pin si GND ajuta |
| valoare blocata la aprox 28 V | pinul primeste peste 1.25 V: divizor gresit, opreste imediat |
| `reading failed` | eroare de citire ADC; dupa 5 la rand apare o eroare in log, starea ramane cea veche |
