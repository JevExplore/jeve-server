#!/usr/bin/env bash
# docs/erd.dbml을 마이그레이션에서 다시 만들고, docs/erd-dbdiagram.sql이 마이그레이션 결과와 같은지 봄.
# 레포 루트에서: docker compose up -d --wait && scripts/erd/build.sh
# 로컬 docker PostgreSQL에 임시 DB 두 개를 만들었다가 지움 (로컬 개발 DB와 dev RDS는 안 건드림)
set -euo pipefail
cd "$(dirname "$0")/../.."

suffix=$(openssl rand -hex 4)
mig_db="erd_mig_$suffix"
sql_db="erd_sql_$suffix"
work=$(mktemp -d)
schemas="auth search identity master source dictionary work final ops"

psql_in() { docker compose exec -T postgres sh -c 'psql -X -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" "$@"' sh "$@"; }
cleanup() {
  psql_in -d postgres -c "DROP DATABASE IF EXISTS $mig_db" -c "DROP DATABASE IF EXISTS $sql_db" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap cleanup EXIT

for db in "$mig_db" "$sql_db"; do
  psql_in -d postgres -c "CREATE DATABASE $db" >/dev/null
  psql_in -d "$db" -c "CREATE EXTENSION IF NOT EXISTS pgcrypto" >/dev/null
  for s in $schemas; do psql_in -d "$db" -c "CREATE SCHEMA $s" >/dev/null; done
done

# 1. 마이그레이션을 번호 순서대로 (Flyway와 같은 순서)
for f in $(ls src/main/resources/db/migration | sort -V); do
  psql_in -d "$mig_db" < "src/main/resources/db/migration/$f" 2>&1 | grep -v NOTICE || true
done
# 설명은 docs/erd-dbdiagram.sql의 COMMENT를 씀 (CHECK 규칙 설명 포함)
grep '^COMMENT ON' docs/erd-dbdiagram.sql | psql_in -d "$mig_db" >/dev/null

# 2. DBML 생성
psql_in -At -d "$mig_db" < scripts/erd/schema.sql > "$work/schema.json"
python3 scripts/erd/to_dbml.py "$work/schema.json" docs/erd.dbml

# 3. docs/erd-dbdiagram.sql 비교
psql_in -d "$sql_db" < docs/erd-dbdiagram.sql >/dev/null
psql_in -At -d "$mig_db" < scripts/erd/compare.sql > "$work/mig.txt"
psql_in -At -d "$sql_db" < scripts/erd/compare.sql > "$work/sql.txt"
if diff -u "$work/mig.txt" "$work/sql.txt"; then
  echo "docs/erd.dbml 다시 만듦. docs/erd-dbdiagram.sql은 마이그레이션 결과와 같음 ($(wc -l < "$work/mig.txt" | tr -d ' ')줄)"
else
  echo "docs/erd-dbdiagram.sql이 마이그레이션 결과와 다름 (위 diff: - 마이그레이션, + SQL 파일). SQL 파일을 고친 뒤 다시 돌림" >&2
  exit 1
fi
