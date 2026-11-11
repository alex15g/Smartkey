# smartkey backend - pasul 1

cabane + rezervari fara suprapuneri (verificare in service + constraint in postgres).

## pornire
1. `docker compose up -d`   (porneste postgres)
2. `mvn test`               (testele; au nevoie de docker pornit)
3. `mvn spring-boot:run`    (api pe http://localhost:8080)
4. deschide `http/requests.http` si apasa "send request" (extensia rest client)

## structura
- `shared/`       config si erori comune
- `cabin/`        cabane (modulul expune doar `CabinGateway` celorlalte module)
- `reservation/`  rezervari, stari, regula anti-suprapunere
- `db/migration`  schema (flyway)

## cum e prevenit dublul booking
1. service-ul blocheaza randul cabanei (select for update)
2. verifica suprapunerea
3. constraint-ul `reservations_no_overlap` din postgres e ultima aparare
