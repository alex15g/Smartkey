# runda manuala cu cutia reala

lista pentru ce nu poate verifica un test: portalul vazut de proprietar, emailurile reale, migrarea pe baza de dezvoltare. testele `hil_auto` si `hil_manual` (vezi `README.md`) acopera cutia; runda de aici se face dupa ele.

## pregatire

- runda se face pe stiva de dezvoltare, pentru ca portalul (`frontend`) ruleaza doar acolo: backend pornit cu `start-dev.ps1` sau `mvn spring-boot:run`, frontend cu `npm run dev`, broker-ul de dezvoltare. stiva de test din `stack/` nu are portal
- placa provizionata cu `firmware\tools\provision.ps1` pe broker-ul de dezvoltare (IP-ul PC-ului, port 1883); dupa runda se provizioneaza inapoi pe proxy-ul testelor (`HIL_PROXY_PORT`)
- inainte de pasul 7 (migrarea), o copie a bazei de dezvoltare cu `pg_dump`, ca in `backup-dev-pre-v42.sql`
- pentru pasul 4: SMTP real configurat prin variabilele `SMARTKEY_SMTP_*` in sesiunea care porneste backend-ul (nu in fisiere din repository), destinatar o adresa de test a ta. proprietatea are setat un fus orar diferit de UTC (de exemplu `Europe/Bucharest`)
- o rezervare de proba se creeaza din portal pe cabana legata de slotul cutiei, cu un nume si un email de test (de exemplu `Oaspete Proba`, adresa ta de test), niciodata cu date reale ale unui oaspete
- PIN-urile apar in emailul de test sau in raspunsul de reemitere din portal; nu se copiaza in note, capturi de ecran sau rapoarte
- dupa fiecare pas: reincarca portalul (F5) si verifica din nou ce scrie la "ce trebuie sa vezi"; o valoare care apare doar inainte de reincarcare nu conteaza

fiecare pas are: pasii numerotati, ce trebuie sa vezi si unde, criteriul de trecere. rezultatul (trecut / picat, data, observatii fara date personale) se noteaza in `docs/development/`.

## 1. notificari in portal

### 1a. check-in

1. creeaza rezervarea de proba (confirmata), cu check-in acum si check-out maine
2. tasteaza PIN-ul de sosire la cutie, deschide usa, scoate cheia, inchide usa
3. deschide portalul la notificari (clopotelul) si reincarca pagina

ce trebuie sa vezi: o notificare noua de tip check-in pentru rezervarea de proba, necitita; rezervarea are statusul `CHECKED_IN`.

trecut daca: exista exact o notificare de check-in, cu cabana corecta, si ramane dupa reincarcare.

### 1b. check-out

1. la aceeasi rezervare, tasteaza PIN-ul de plecare, deschide usa, pune cheia, inchide usa
2. reincarca portalul la notificari si la rezervare

ce trebuie sa vezi: o notificare de check-out; rezervarea `CHECKED_OUT`.

trecut daca: o singura notificare de check-out, iar ora afisata este ora la care ai inchis usa (in fusul orar al proprietatii).

### 1c. curent revenit

`POWER_MAINS_ENABLED` este pornit si divizoarele sunt montate (implementat, activat si verificat pe placa de owner, 15 dec 2026); vezi testul `hil_power`.

1. scoate cablul adaptorului de 19,5 V (placa ramane pe USB; bateria trebuie sa fie montata pe sina), asteapta pana apare alerta (pana la 90 s, condensatoarele XL4015 se descarca lent), pune-l la loc
2. reincarca portalul

ce trebuie sa vezi: alerta de curent pierdut si notificarea "curent revenit" (`DEVICE_POWER_RESTORED`), care apare doar in portal, fara email.

trecut daca: cate o notificare pentru fiecare, nicio notificare dubla dupa reincarcare. pana la montarea circuitului pasul se noteaza "neaplicabil".

### 1d. no-show

1. creeaza o rezervare de proba cu check-in in trecut si check-out in viitorul apropiat, astfel incat fereastra PIN-ului de sosire sa se fi terminat sau sa se termine in cateva minute (fereastra se termina cu 2 ore inainte de check-out, sau la jumatatea sederii pentru o sedere scurta)
2. nu folosi PIN-ul de sosire; asteapta sfarsitul ferestrei si rularea job-ului care marcheaza no-show
3. reincarca portalul

ce trebuie sa vezi: rezervarea are statusul `NO_SHOW` si exista o notificare de no-show.

trecut daca: statusul si notificarea apar o singura data, iar rezervarea nu mai blocheaza calendarul (se poate crea alta rezervare in acelasi interval).

### 1e. usa lasata deschisa

1. deschide cutia (PIN de proba sau unlock de proprietar din portal), deschide usa si las-o deschisa
2. asteapta limita din stiva de dezvoltare (implicit 5 minute, `SMARTKEY_DOOR_OPEN_LIMIT`) plus 30 s
3. reincarca portalul, apoi lasa usa deschisa inca 2 minute si reincarca din nou; la final inchide usa

ce trebuie sa vezi: notificarea "Usa lasata deschisa" (`DEVICE_DOOR_LEFT_OPEN`, ton de pericol).

trecut daca: exact o notificare pentru un episod, chiar daca usa a mai stat deschisa; un episod nou (usa deschisa din nou peste limita) da o notificare noua.

## 2. sarcina de curatenie la ora reala a cheii returnate

1. dupa check-out-ul de la 1b, noteaza ora la care ai inchis usa cu cheia in cutie
2. deschide in portal operatiunile de curatenie si reincarca pagina

ce trebuie sa vezi: o sarcina de curatenie pentru rezervarea de proba, programata la ora check-out-ului real, nu la ora de check-out din rezervare.

trecut daca: ora sarcinii este ora inchiderii usii (la minut, in fusul proprietatii) si exista o singura sarcina pentru rezervare.

## 3. editarea unei rezervari (R15)

1. creeaza o rezervare de proba confirmata pentru peste cateva zile
2. din portal modifica numele, numarul de oaspeti si datele, apoi salveaza
3. incearca aceeasi modificare la o rezervare `CHECKED_IN`
4. reincarca portalul si deschide istoricul rezervarii

ce trebuie sa vezi: valorile noi la rezervarea confirmata si o intrare de istoric "RESERVATION_UPDATED"; la rezervarea `CHECKED_IN` un mesaj clar ca doar rezervarile in asteptare sau confirmate se pot modifica.

trecut daca: modificarea ramane dupa reincarcare, pretul se recalculeaza doar daca nu era setat manual, iar suprapunerea cu alta rezervare este refuzata cu un mesaj de conflict.

## 4. emailuri cu fusul orar al proprietatii, SMTP real

1. cu SMTP-ul de test pornit, creeaza o rezervare de proba confirmata cu adresa ta de test
2. asteapta emailurile programate (confirmare, coduri) sau reemite codurile din portal ca sa vina imediat
3. deschide emailurile in cutia postala de test

ce trebuie sa vezi: orele de check-in, check-out si ferestrele PIN-urilor scrise in fusul orar al proprietatii, nu in UTC.

trecut daca: orele din email coincid cu cele din portal; niciun email nu ajunge la alta adresa; in portal mesajele apar ca trimise.

## 5. prelungirea sederii (extend)

1. la o rezervare `CHECKED_IN` cu pretul setat manual, prelungeste cu o zi din portal
2. creeaza o alta rezervare care incepe imediat dupa check-out-ul primei, apoi incearca din nou prelungirea primei
3. dupa prelungire, tasteaza la cutie PIN-ul de plecare primit inainte

ce trebuie sa vezi: la prima prelungire noul check-out si raspunsul cu `priceRecalculated` false (pretul ramane cel manual); la a doua incercare un conflict (409) cu mesaj clar, fara nicio schimbare; PIN-urile raman aceleasi, nu vine niciun email nou cu coduri.

trecut daca: check-out-ul se muta cu exact o zi la aceeasi ora locala, pretul nu se schimba, conflictul nu modifica nimic si PIN-ul de plecare vechi deschide in continuare cutia.

## 6. reemiterea PIN-ului de plecare dupa check-in (D4A)

1. la o rezervare `CHECKED_IN`, reemite codurile din portal
2. verifica emailul de test
3. la cutie incearca PIN-ul de plecare vechi, apoi pe cel nou

ce trebuie sa vezi: un email D4A cu doar PIN-ul nou de plecare si fereastra lui (fara PIN de sosire); in istoric "ACCESS_CODES_REISSUED".

trecut daca: PIN-ul vechi este refuzat, cel nou deschide si face check-out la returnarea cheii, iar fereastra din email este in fusul proprietatii.

## 7. migrarea V46 pe baza de dezvoltare

1. fa copia bazei de dezvoltare (vezi pregatirea)
2. porneste backend-ul de dezvoltare; Flyway aplica migrarile lipsa
3. in baza: `select version, success from flyway_schema_history order by installed_rank desc limit 3;`
4. creeaza sau lasa o rezervare sa devina no-show (pasul 1d)

ce trebuie sa vezi: versiunea 46 (`reservation_no_show_status`) cu `success` true; backend-ul porneste fara erori de validare a schemei.

trecut daca: rezervarile vechi isi pastreaza statusul, iar statusul `NO_SHOW` se poate salva (constrangerea il accepta).

## 8. reincarcarea portalului

dupa fiecare pas de mai sus, reincarca portalul si verifica: statusul rezervarii, notificarile (citite / necitite), alertele cutiei si starea slotului (usa, cheie). orice diferenta intre inainte si dupa reincarcare este o greseala si se noteaza.

## de notat la final

- pasii trecuti si cei picati, cu data
- ce nu s-a putut face si de ce (de exemplu 1c fara circuitul de alimentare)
- fara PIN-uri, uid-uri de carduri, parole sau date reale de oaspeti in note
