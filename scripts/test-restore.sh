#!/usr/bin/env bash
# =============================================================
# OSMECH — Teste de restore REAL (restaura em banco descartável)
# Uso: bash scripts/test-restore.sh [caminho-do-backup.sql.gz]
#
# Cria o banco "osmech_restore_test_<epoch>", restaura o dump, valida
# que as tabelas existem e o apaga no final. Não toca no banco de produção.
# Rode ao menos 1x por mês (e sempre após mudanças de schema).
# =============================================================
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT_DIR"

if [[ -f .env.prod ]]; then
  # shellcheck disable=SC1091
  set -a; source .env.prod; set +a
fi

DB_USERNAME="${DB_USERNAME:-osmech}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/osmech}"

BACKUP_FILE="${1:-}"
if [[ -z "$BACKUP_FILE" ]]; then
  BACKUP_FILE="$(ls -1t "${BACKUP_DIR}"/osmech_*.sql.gz 2>/dev/null | head -n1 || true)"
fi

if [[ -z "$BACKUP_FILE" || ! -f "$BACKUP_FILE" ]]; then
  echo "ERRO: nenhum backup encontrado (${BACKUP_DIR})." >&2
  exit 1
fi

TARGET_DB="osmech_restore_test_$(date +%s)"
drop_target() {
  docker compose -f docker-compose.prod.yml exec -T postgres \
    psql -U "${DB_USERNAME}" -d postgres -v ON_ERROR_STOP=1 -q \
    -c "DROP DATABASE IF EXISTS ${TARGET_DB};" >/dev/null 2>&1 || true
}
trap drop_target EXIT

echo "== Teste de restore =="
echo "Backup: $BACKUP_FILE"

gzip -t "$BACKUP_FILE"
echo "  ✓ gzip íntegro"

docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U "${DB_USERNAME}" -d postgres -v ON_ERROR_STOP=1 -q \
  -c "CREATE DATABASE ${TARGET_DB};"
echo "  ✓ banco descartável criado: ${TARGET_DB}"

gzip -dc "$BACKUP_FILE" | docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U "${DB_USERNAME}" -d "${TARGET_DB}" -v ON_ERROR_STOP=1 -q >/dev/null

TABLES="$(docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U "${DB_USERNAME}" -d "${TARGET_DB}" -tAc \
  "SELECT count(*) FROM information_schema.tables WHERE table_schema='public';")"
USERS="$(docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U "${DB_USERNAME}" -d "${TARGET_DB}" -tAc "SELECT count(*) FROM usuarios;")"

TABLES="$(echo "$TABLES" | tr -d '[:space:]')"
USERS="$(echo "$USERS" | tr -d '[:space:]')"

if [[ "${TABLES:-0}" -lt 1 ]]; then
  echo "ERRO: restore não criou tabelas." >&2
  exit 1
fi
echo "  ✓ tabelas restauradas: ${TABLES}"
echo "  ✓ usuários restaurados: ${USERS}"

echo "RESULTADO: restore validado (o banco descartável será removido agora)."
