#!/bin/bash
# =============================================================
# OSMECH — Backup diário do PostgreSQL (pg_dump + retenção)
# Uso: bash scripts/backup-postgres.sh
# Requer: docker compose com serviço postgres + .env.prod
# Agendamento sugerido (cron): 0 3 * * * cd /opt/osmech && bash scripts/backup-postgres.sh >> /var/log/osmech-backup.log 2>&1
# =============================================================
set -euo pipefail

cd "$(dirname "$0")/.."

BACKUP_DIR="${BACKUP_DIR:-/var/backups/osmech}"
RETENTION_DAYS="${RETENTION_DAYS:-30}"
TIMESTAMP="$(date +%Y%m%d_%H%M%S)"
BACKUP_FILE="${BACKUP_DIR}/osmech_${TIMESTAMP}.sql.gz"

# Carrega credenciais do .env.prod (nunca commitar este arquivo)
if [[ -f .env.prod ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env.prod
  set +a
fi

DB_USERNAME="${DB_USERNAME:-osmech}"
DB_NAME="${DB_NAME:-oficina_db}"

mkdir -p "${BACKUP_DIR}"

echo "[$(date '+%F %T')] Backup iniciado: ${BACKUP_FILE}"

# pg_dump dentro do container postgres (usa as credenciais do container)
docker compose -f docker-compose.prod.yml exec -T postgres \
  pg_dump -U "${DB_USERNAME}" -d "${DB_NAME}" | gzip > "${BACKUP_FILE}"

# Verificação de integridade: arquivo não vazio e gzip válido
if [[ ! -s "${BACKUP_FILE}" ]]; then
  echo "ERRO: backup vazio!" >&2
  exit 1
fi
gzip -t "${BACKUP_FILE}"

# Retenção: remove backups mais antigos que RETENTION_DAYS
find "${BACKUP_DIR}" -name "osmech_*.sql.gz" -mtime +"${RETENTION_DAYS}" -delete

SIZE="$(du -h "${BACKUP_FILE}" | cut -f1)"
echo "[$(date '+%F %T')] Backup concluído: ${BACKUP_FILE} (${SIZE})"

# Opcional: upload offsite (descomente e configure)
# rclone copyto "${BACKUP_FILE}" "remote:osmech-backups/osmech_$(basename "${BACKUP_FILE}")" --no-progress
# echo "[$(date '+%F %T')] Upload offsite concluído"
