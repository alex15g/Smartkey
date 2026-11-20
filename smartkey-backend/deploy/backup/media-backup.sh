#!/bin/bash
#backs up the uploaded photos (the media volume), pg_dump does not cover them
#usage: deploy/backup/media-backup.sh
#settings (environment): SMARTKEY_BACKEND_CONTAINER (default smartkey-prod-backend), BACKUP_DIR (default ./backups), RETENTION_DAYS (default 14)
set -euo pipefail
export MSYS_NO_PATHCONV=1

container="${SMARTKEY_BACKEND_CONTAINER:-smartkey-prod-backend}"
dir="${BACKUP_DIR:-./backups}"
retention="${RETENTION_DAYS:-14}"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
file="$dir/smartkey-media-$stamp.tar.gz"

umask 077
mkdir -p "$dir"

if ! docker exec "$container" tar -C /app/data -czf - uploads > "$file.part"; then
    rm -f "$file.part"
    echo "tar failed, no backup was written" >&2
    exit 1
fi
mv "$file.part" "$file"
echo "media backup written: $file ($(wc -c < "$file") bytes)"
echo "restore with: docker exec -i $container tar -C /app/data -xzf - < $file"

find "$dir" -maxdepth 1 -name 'smartkey-media-*.tar.gz' -mtime "+$retention" -print -delete
