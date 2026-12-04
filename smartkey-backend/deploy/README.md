# SmartKey production deployment

Target: one Linux VPS with Docker Compose. Operation, backups and recovery: [`docs/runbook-production.md`](../docs/runbook-production.md).

```text
internet -> Caddy (80/443, TLS) -> frontend (Next.js, BFF) -> backend (Spring Boot) -> PostgreSQL
                                                              backend <-> Mosquitto (TLS 8883, Dynamic Security) <- key boxes
```

Only Caddy (80, 443) and the broker (8883) publish ports. The backend, its actuator port 8081, PostgreSQL and the frontend stay on private Docker networks.

## Files

| File | Purpose |
|---|---|
| `docker-compose.prod.yml` | the stack (never edited by the development setup, `docker-compose.yml` stays for development) |
| `.env.prod.example` | every setting with `<set-me>`, copy to `.env.prod` |
| `deploy/Caddyfile.example` | reverse proxy, copy to `deploy/Caddyfile` |
| `deploy/make-lab-certs.sh` | private CA and server certificate for the broker (lab or first deployment) |
| `deploy/backup/*.sh` | database and media backup, restore into a new database |
| `mosquitto/production.conf.example`, `mosquitto/dynsec-setup.sh` | broker configuration and bootstrap |

## First installation

1. **Server.** Install Docker Engine with the Compose plugin. Clone the repository, then work from its root.
2. **Settings.** `cp .env.prod.example .env.prod`, `chmod 600 .env.prod`, then replace every `<set-me>`. Generate keys with `openssl rand -base64 32`. Keep a copy of `.env.prod` somewhere safe and separate from the server: the message and iCal encryption keys cannot be recovered.
   - Docker Compose lets a variable that is already set in your shell win over `--env-file`. Make sure no `SMARTKEY_*` variable is exported in the shell you deploy from.
3. **Broker certificates.** Without a public certificate use the lab CA:
   `SMARTKEY_MQTT_TRUSTSTORE_PASSWORD=<same value as in .env.prod> bash deploy/make-lab-certs.sh <broker host name>`
   This writes `deploy/certs/` (ignored by git). The host name is what the key boxes will use; the backend uses the name `mosquitto`, which the certificate also contains. Real certificates replace `server.crt`, `server.key`, `ca.crt` and `truststore.p12` in the same folder. The private key of the lab CA is deleted after signing, so a new certificate means a new CA.
4. **Proxy.** `cp deploy/Caddyfile.example deploy/Caddyfile`. Without a public domain the example uses `tls internal` (Caddy's own CA, browsers warn). With a domain whose DNS points to the server, remove that line and Caddy gets a Let's Encrypt certificate.
5. **Broker bootstrap (once).**
   ```bash
   docker compose -f docker-compose.prod.yml --env-file .env.prod --profile setup run --rm dynsec-init
   docker compose -f docker-compose.prod.yml --env-file .env.prod up -d postgres mosquitto
   docker compose -f docker-compose.prod.yml --env-file .env.prod --profile setup run --rm dynsec-backend
   ```
   Run `dynsec-init` only on a new broker volume. The key box accounts are created later by the backend, when the owner registers a box in the portal.
6. **Start everything.**
   ```bash
   docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build
   docker compose -f docker-compose.prod.yml --env-file .env.prod ps
   ```
   All services except the proxy must show `healthy`. If the backend restarts, read `docker logs smartkey-prod-backend`: the startup validator lists every missing or weak setting by name, never by value.
7. **Firewall.** Open 80, 443 and 8883 only. Never publish 8080, 8081, 5432 or 3000.
8. **First owner.** Open `https://<your domain>/login`, register and verify the email.

## Checks after a start

```bash
curl -sI https://<domain>/ | grep -iE 'strict-transport|x-frame|content-security'   # headers
curl -s  -o /dev/null -w '%{http_code}\n' https://<domain>/healthz                  # 200
curl -s  -o /dev/null -w '%{http_code}\n' https://<domain>/actuator/health          # 404
docker exec smartkey-prod-backend wget -q -O - http://127.0.0.1:8081/actuator/health/readiness   # {"status":"UP"}
```

## Notes

- `SMARTKEY_TRUST_PROXY_HEADERS=true` on the frontend and `SMARTKEY_TRUSTED_PROXIES` on the backend are correct only because Caddy overwrites `X-Forwarded-For` and `X-Forwarded-Host` and nothing but Caddy can reach the frontend. If you put another proxy or a CDN in front of Caddy, review both settings first.
- Use the standard ports 80 and 443 in production. The `SMARTKEY_HTTP_PORT` and `SMARTKEY_HTTPS_PORT` settings exist for tests; HTTP-to-HTTPS redirects always point to port 443.
- The content security policy is enforced. It still allows inline scripts and styles (`'unsafe-inline'`) because Next.js injects them; a nonce setup would remove that. Watch the browser console on the public pages and the owner portal after a change.
