#!/bin/bash
# =============================================================
# OSMECH — Backup diário do PostgreSQL (pg_dump + checksum + offsite)
# Uso: bash scripts/backup-postgres.sh
#
# Variáveis (do .env.prod ou ambiente):
#   BACKUP_DIR                     (default /var/backups/osmech)
#   BACKUP_RETENTION_DAYS          (default 30)
#   BACKUP_RCLONE_REMOTE           (ex.: remote:bucket/osmech; vazio = só local)
#   BACKUP_OFFSITE_RETENTION_DAYS  (default 90)
#
# Agendamento: bash scripts/install-backup-cron.sh
# Teste de restore: bash scripts/test-restore.sh
# =============================================================
set -euo pipefail
umask 077

cd "$(dirname "$0")/.."

BACKUP_DIR="${BACKUP_DIR:-/var/backups/osmech}"
RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-30}"
OFFSITE_RETENTION_DAYS="${BACKUP_OFFSITE_RETENTION_DAYS:-90}"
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
chmod 700 "${BACKUP_DIR}"

echo "[$(date '+%F %T')] Backup iniciado: ${BACKUP_FILE}"

# pg_dump dentro do container postgres. -T evita TTY; pipefail garante que
# falha do pg_dump não seja mascarada pelo gzip.
docker compose -f docker-compose.prod.yml exec -T postgres \
  pg_dump -U "${DB_USERNAME}" -d "${DB_NAME}" --no-owner --no-privileges \
  | gzip -9 > "${BACKUP_FILE}"

# Verificação de integridade: arquivo não vazio, gzip válido e dump plausível
if [[ ! -s "${BACKUP_FILE}" ]]; then
  echo "ERRO: backup vazio!" >&2
  rm -f "${BACKUP_FILE}"
  exit 1
fi
gzip -t "${BACKUP_FILE}"
if ! gzip -dc "${BACKUP_FILE}" | head -40 | grep -q "PostgreSQL database dump"; then
  echo "ERRO: conteúdo não parece um pg_dump válido!" >&2
  rm -f "${BACKUP_FILE}"
  exit 1
fi

# Checksum para detectar corrupção/cópia incompleta
sha256sum "${BACKUP_FILE}" > "${BACKUP_FILE}.sha256"

# Retenção local
find "${BACKUP_DIR}" -name "osmech_*.sql.gz" -mtime +"${RETENTION_DAYS}" -delete
find "${BACKUP_DIR}" -name "osmech_*.sql.gz.sha256" -mtime +"${RETENTION_DAYS}" -delete

SIZE="$(du -h "${BACKUP_FILE}" | cut -f1)"
echo "[$(date '+%F %T')] Backup local concluído: ${BACKUP_FILE} (${SIZE})"

# Upload offsite (obrigatório para não perder dados se o VPS sumir)
if [[ -n "${BACKUP_RCLONE_REMOTE:-}" ]]; then
  if ! command -v rclone >/dev/null 2>&1; then
    echo "ERRO: BACKUP_RCLONE_REMOTE configurado, mas rclone não está instalado." >&2
    echo "Instale com: curl https://rclone.org/install.sh | bash && rclone config" >&2
    exit 1
  fi

  REMOTE_BASE="${BACKUP_RCLONE_REMOTE%/}"
  rclone copyto "${BACKUP_FILE}" "${REMOTE_BASE}/$(basename "${BACKUP_FILE}")" --no-progress
  rclone copyto "${BACKUP_FILE}.sha256" "${REMOTE_BASE}/$(basename "${BACKUP_FILE}").sha256" --no-progress

  # Retenção offsite
  rclone delete "${REMOTE_BASE}" --min-age "${OFFSITE_RETENTION_DAYS}d" --include "osmech_*.sql.gz*" || true

  # Confirma que o objeto existe e tem o mesmo tamanho
  LOCAL_SIZE="$(stat -c %s "${BACKUP_FILE}")"
  REMOTE_SIZE="$(rclone size --json "${REMOTE_BASE}/$(basename "${BACKUP_FILE}")" | sed -n 's/.*"bytes":\([0-9]*\).*/\1/p')"
  if [[ "${LOCAL_SIZE}" != "${REMOTE_SIZE}" ]]; then
    echo "ERRO: cópia offsite com tamanho divergente (local=${LOCAL_SIZE}, remoto=${REMOTE_SIZE})." >&2
    exit 1
  fi
  echo "[$(date '+%F %T')] Upload offsite concluído: ${REMOTE_BASE}"
else
  echo "AVISO: BACKUP_RCLONE_REMOTE não definido — backup só local (VPS perdido = dados perdidos)." >&2
fi

echo "[$(date '+%F %T')] Backup finalizado com sucesso."
