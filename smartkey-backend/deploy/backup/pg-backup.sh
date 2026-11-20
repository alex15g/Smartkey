#!/bin/bash
#backs up the production database with pg_dump (custom format) and keeps the last RETENTION_DAYS days
#usage: deploy/backup/pg-backup.sh
#the database user and name come from the postgres container itself, no password is passed or logged
#settings (environment): SMARTKEY_PG_CONTAINER (default smartkey-prod-postgres), BACKUP_DIR (default ./backups), RETENTION_DAYS (default 14)
#a backup is not complete without the encryption keys of .env.prod and the media volume, see docs/runbook-production.md
set -euo pipefail
export MSYS_NO_PATHCONV=1

container="${SMARTKEY_PG_CONTAINER:-smartkey-prod-postgres}"
dir="${BACKUP_DIR:-./backups}"
retention="${RETENTION_DAYS:-14}"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
file="$dir/smartkey-db-$stamp.dump"

umask 077
mkdir -p "$dir"

#write to a temporary name first so a failed dump never looks like a backup
if ! docker exec "$container" sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc' > "$file.part"; then
    rm -f "$file.part"
    echo "pg_dump failed, no backup was written" >&2
    exit 1
fi
if [ ! -s "$file.part" ]; then
    rm -f "$file.part"
    echo "the dump is empty, no backup was written" >&2
    exit 1
fi
mv "$file.part" "$file"
echo "backup written: $file ($(wc -c < "$file") bytes)"

#remove only old files of this script
find "$dir" -maxdepth 1 -name 'smartkey-db-*.dump' -mtime "+$retention" -print -delete
