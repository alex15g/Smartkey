# pasul 3: preturi si sezoane

arhiva contine doar fisierele noi si cele modificate, in aceleasi foldere ca in proiect.
dezarhiveaza peste radacina proiectului (smartkey-backend) si accepta inlocuirea fisierelor.

## fisiere noi
- `src/main/resources/db/migration/V5__create_pricing.sql`
- tot folderul `src/main/java/com/smartkey/pricing/` (domain, service, web)
- `src/test/java/com/smartkey/pricing/PriceCalculatorTest.java`
- `src/test/java/com/smartkey/pricing/PricingIntegrationTest.java`
- `http/pricing.http`

## fisiere inlocuite (modificari mici)
- `auth/security/SecurityConfig.java`: ruta publica `GET /api/public/**`
- `auth/service/AuthService.java`: logout revoca toata familia de tokeni
- `cabin/service/CabinGateway.java` si `CabinService.java`: metoda `requireOwnedBy`
- `reservation/domain/Reservation.java`, `ReservationService.java`, `ReservationResponse.java`: pretul se salveaza la rezervare

## endpointuri noi
| metoda | ruta | acces |
|:--|:--|:--|
| PUT, GET | /api/cabins/{id}/pricing | proprietar |
| POST, GET | /api/cabins/{id}/seasons | proprietar |
| DELETE | /api/cabins/{id}/seasons/{seasonId} | proprietar |
| GET | /api/public/cabins/{id}/quote | public |

## reguli de calcul
- noaptea se numara in fusul `smartkey.pricing.zone` (implicit Europe/Bucharest)
- weekend = noptile de vineri si sambata
- sezonul inlocuieste pretul de baza, data de sfarsit nu e inclusa
- minimul de nopti: maximul dintre cabana si sezonul zilei de check-in
- reducerea de sedere lunga se aplica pe cazare
- persoanele in plus se platesc pe noapte
- taxa de curatenie se plateste o singura data
- fara pricing configurat, rezervarea se face ca inainte, fara pret
