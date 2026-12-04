# SmartKey – production runbook

For the person who runs the server. Installation steps are in [`deploy/README.md`](../deploy/README.md). All commands run from the repository root on the server. Abbreviation used below:

```bash
DC="docker compose -f docker-compose.prod.yml --env-file .env.prod"
```

Containers: `smartkey-prod-postgres`, `smartkey-prod-mosquitto`, `smartkey-prod-backend`, `smartkey-prod-frontend`, `smartkey-prod-proxy`.

## 1. Start, stop, update

| Task | Command |
|---|---|
| status | `$DC ps` |
| logs of one service (JSON in ECS format) | `docker logs --tail 200 smartkey-prod-backend` |
| stop everything, data stays in volumes | `$DC down` (never add `-v`) |
| start | `$DC up -d` |
| update to a new version | back up first (section 3), then `git pull`, `$DC up -d --build` |

The backend applies the database migrations itself at start (Flyway). A migration that fails stops the start and leaves the old schema. Never edit a migration that was already applied.

## 2. Health

- Backend liveness and readiness: `docker exec smartkey-prod-backend wget -q -O - http://127.0.0.1:8081/actuator/health/readiness`. Readiness depends on the database only; a mail or broker outage does not mark the backend as down (the outbox retries).
- Frontend: `https://<domain>/healthz`.
- Broker: the container health check opens port 8883. A box that cannot connect is a certificate, account or network problem: look at `docker logs smartkey-prod-mosquitto`.
- Logs never contain passwords, PINs or tokens by design. If you ever see one, treat it as an incident and rotate it (section 5).

## 3. Backups

What must be backed up, and what is lost without it:

| Item | How | Without it |
|---|---|---|
| PostgreSQL | `bash deploy/backup/pg-backup.sh` (custom format, written to `./backups`, last 14 days kept) | all data |
| Photos (media volume) | `bash deploy/backup/media-backup.sh` | photos of cabins and cleaning tasks |
| `.env.prod` | copy it by hand to a separate, safe place | **the message and iCal encryption keys: stored guest messages and iCal feed URLs become unreadable and cannot be recovered** |
| Broker data volume (`smartkey-prod-mosquitto-data`, holds `dynamic-security.json`) | `docker run --rm -v smartkey-prod-mosquitto-data:/d -v "$PWD/backups:/b" alpine tar -C /d -czf /b/mosquitto-data.tar.gz .` | the accounts of all key boxes (they can be issued again from the portal, one by one) |
| `deploy/certs/` | copy by hand | certificates can be issued again, a lab CA means every box must trust the new CA |

Schedule the two scripts with cron (example, daily at 02:30), and copy `./backups` off the server (another machine or object storage). Backups are not encrypted by the scripts and contain guest data: encrypt them before they leave the server, store them with restricted access, and delete them according to the privacy retention you decide (the default retention of guest data is a provisional value).

```text
30 2 * * * cd /opt/smartkey && bash deploy/backup/pg-backup.sh && bash deploy/backup/media-backup.sh >> backups/backup.log 2>&1
```

The scripts write to a temporary name and rename only after a successful dump, so a failed run never leaves something that looks like a backup. They remove only files that match their own names and are older than `RETENTION_DAYS`.

## 4. Restore

A restore always goes into a **new** database. The live database is never overwritten, so a wrong restore costs nothing.

1. Pick the dump: `ls -lt backups/smartkey-db-*.dump`.
2. Restore it under a new name: `bash deploy/backup/pg-restore.sh backups/smartkey-db-<stamp>.dump smartkey_restored`. A failed restore removes the new database again.
3. Check the content: `docker exec smartkey-prod-postgres sh -c 'psql -U "$POSTGRES_USER" -d smartkey_restored -c "select count(*) from reservations"'`.
4. To go live with it: `$DC stop backend frontend proxy`, set `SMARTKEY_DB_NAME=smartkey_restored` in `.env.prod`, `$DC up -d`. Keep the old database until you are sure.
5. Photos: `docker exec -i smartkey-prod-backend tar -C /app/data -xzf - < backups/smartkey-media-<stamp>.tar.gz`.

Restore test: do it once after the first installation and after every change of the backup procedure. The 20 Nov 2026 test (temporary container and the throwaway stack) restored all rows and the Flyway history (42 rows in both databases).

## 5. Secrets and keys

| Secret | Rotation |
|---|---|
| `SMARTKEY_JWT_SECRET` | change it, restart the backend. Everybody is signed out (access tokens become invalid); refresh tokens are stored hashed and stay valid, so users re-login only when the access token expires |
| `SMARTKEY_ACCESS_PEPPER` | **do not change while PINs exist**: every issued PIN stops working. Change only together with reissuing all PINs |
| `SMARTKEY_MESSAGE_ENCRYPTION_KEY`, `SMARTKEY_ICAL_ENCRYPTION_KEY` | there is no keyring (one active key only). A new key makes old data unreadable. Procedure: wait until no guest message is waiting to be sent, change the key, re-enter every iCal feed URL in the portal, and accept that old stored messages cannot be read any more. Plan it, do not do it in a hurry |
| database password | `docker exec smartkey-prod-postgres sh -c 'psql -U "$POSTGRES_USER" -c "alter user \"$POSTGRES_USER\" password '"'"'<new>'"'"'"'`, then the same value in `.env.prod`, then `$DC up -d backend` |
| broker backend and admin accounts | change them in the broker with `mosquitto_ctrl` (see `mosquitto/dynsec-setup.sh`) and the same values in `.env.prod`, then `$DC up -d backend` |
| key box passwords | owner portal, "issue credentials" for the box; the old password stops working at once |
| SMTP password | `.env.prod`, `$DC up -d backend` |

After any secret was exposed (log, chat, screenshot, git): rotate it first, investigate afterwards.

## 6. Common problems

| Symptom | Likely cause and action |
|---|---|
| backend restarts, log shows `invalid production configuration` | read the listed setting names, fix `.env.prod`. A variable exported in your shell overrides `--env-file` |
| backend restarts after a password change | the PostgreSQL volume still has the old password: change it inside the database (section 5), do not delete the volume |
| every POST through the website returns 403 | the proxy changed the `Host` header or does not send `X-Forwarded-Host`. Use the shipped Caddyfile |
| everybody is rate limited together | the backend sees one address: check `SMARTKEY_TRUSTED_PROXIES` (the frontend address) and `SMARTKEY_TRUST_PROXY_HEADERS` |
| box cannot connect | certificate name does not contain the host name the box uses, wrong box password, or port 8883 closed |
| browser shows a certificate warning | expected with `tls internal` until a public domain and certificate exist |

## 7. Not covered yet

Metrics and dashboards (they need a new dependency), alerting on a failed backup, off-site storage, a public certificate for the broker, high availability, and the delivery of the broker password to the physical box (it is typed in the serial console of the firmware). Until these exist, check the status and the last backup by hand every day.
