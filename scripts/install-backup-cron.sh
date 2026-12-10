#!/usr/bin/env bash
# =============================================================
# OSMECH — Instala o backup diário (cron) + logrotate
# Uso (root, no VPS): sudo bash scripts/install-backup-cron.sh
# =============================================================
set -euo pipefail

if [[ "${EUID}" -ne 0 ]]; then
  echo "ERRO: rode como root (sudo)." >&2
  exit 1
fi

PROJECT_DIR="${PROJECT_DIR:-$(cd "$(dirname "$0")/.." && pwd)}"
LOG_FILE="${LOG_FILE:-/var/log/osmech-backup.log}"
SCHEDULE="${BACKUP_SCHEDULE:-0 3 * * *}"

if [[ ! -d "$PROJECT_DIR" || ! -f "$PROJECT_DIR/scripts/backup-postgres.sh" ]]; then
  echo "ERRO: projeto não encontrado em $PROJECT_DIR." >&2
  exit 1
fi

install -m 755 -d "$(dirname "$LOG_FILE")"

cat > /etc/cron.d/osmech-backup <<EOF
# OSMECH — backup diário do PostgreSQL (gerado por scripts/install-backup-cron.sh)
SHELL=/bin/bash
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
${SCHEDULE} root cd ${PROJECT_DIR} && bash scripts/backup-postgres.sh >> ${LOG_FILE} 2>&1
EOF
chmod 644 /etc/cron.d/osmech-backup

cat > /etc/logrotate.d/osmech-backup <<EOF
${LOG_FILE} {
    weekly
    rotate 8
    compress
    missingok
    notifempty
    copytruncate
}
EOF
chmod 644 /etc/logrotate.d/osmech-backup

echo "✓ cron instalado: /etc/cron.d/osmech-backup (${SCHEDULE})"
echo "✓ logrotate: /etc/logrotate.d/osmech-backup"
echo
echo "Próximos passos obrigatórios:"
echo "  1. Configure backup OFFSITE em .env.prod: BACKUP_RCLONE_REMOTE=remote:bucket/osmech"
echo "     (instale rclone e rode 'rclone config' uma vez)."
echo "  2. Teste manualmente: cd ${PROJECT_DIR} && bash scripts/backup-postgres.sh"
echo "  3. Teste um restore:  cd ${PROJECT_DIR} && bash scripts/test-restore.sh"
