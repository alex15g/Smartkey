#!/bin/bash
#restores a backup into a NEW database, it never overwrites an existing one
#usage: deploy/backup/pg-restore.sh <backup file> <new database name> [--yes]
#to go live with the restored data: stop the stack, point SMARTKEY_DB_NAME in .env.prod to the new name, start the stack
#settings (environment): SMARTKEY_PG_CONTAINER (default smartkey-prod-postgres)
set -euo pipefail
export MSYS_NO_PATHCONV=1

file="${1:?usage: pg-restore.sh <backup file> <new database name> [--yes]}"
target="${2:?usage: pg-restore.sh <backup file> <new database name> [--yes]}"
container="${SMARTKEY_PG_CONTAINER:-smartkey-prod-postgres}"

if [ ! -s "$file" ]; then
    echo "backup file not found or empty: $file" >&2
    exit 1
fi
if ! printf '%s' "$target" | grep -Eq '^[a-z][a-z0-9_]{0,62}$'; then
    echo "the database name must be lowercase letters, digits and underscores" >&2
    exit 1
fi

#the name was validated above, so it is safe inside the quotes
exists="$(docker exec "$container" sh -c "psql -U \"\$POSTGRES_USER\" -d postgres -tAc \"select 1 from pg_database where datname = '$target'\"")"
if [ "$exists" = "1" ]; then
    echo "database $target already exists, choose a new name (existing data is never overwritten)" >&2
    exit 1
fi

if [ "${3:-}" != "--yes" ]; then
    printf 'restore %s into the new database %s on %s? [y/N] ' "$file" "$target" "$container"
    read -r answer
    [ "$answer" = "y" ] || { echo "cancelled"; exit 1; }
fi

docker exec "$container" sh -c "createdb -U \"\$POSTGRES_USER\" \"$target\""
#a failed restore drops the new database again, the original is never touched
if ! docker exec -i "$container" sh -c "pg_restore -U \"\$POSTGRES_USER\" -d \"$target\" --no-owner --exit-on-error" < "$file"; then
    docker exec "$container" sh -c "dropdb -U \"\$POSTGRES_USER\" \"$target\"" || true
    echo "restore failed, the new database was removed" >&2
    exit 1
fi
echo "restored into database $target"
