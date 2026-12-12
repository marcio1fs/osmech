#!/usr/bin/env bash
# =============================================================
# OSMECH — Diagnóstico do VPS (somente leitura)
#
# Uso (no VPS):
#   bash scripts/vps-diagnose.sh                      # saída normal
#   bash scripts/vps-diagnose.sh > diagnostico.txt    # salvar para enviar
#
# Não imprime .env.prod, tokens, chaves nem senhas. Apenas estado de
# containers, saúde, disco/memória, certificado, backups e erros recentes.
# =============================================================
set -uo pipefail

PROJECT_DIR="${PROJECT_DIR:-/opt/osmech}"
BASE_URL="${BASE_URL:-https://www.osmech.com.br}"
COMPOSE=(docker compose -f "$PROJECT_DIR/docker-compose.prod.yml")

section() { printf '\n===== %s =====\n' "$*"; }
run() { "$@" 2>&1 || printf '  (falhou: %s)\n' "$*"; }

section "sistema"
run date -u
run uptime
run uname -r
run bash -c 'command -v lsb_release >/dev/null && lsb_release -ds'
run free -h
run df -h /
run bash -c 'df -h /var/lib/docker 2>/dev/null | tail -n +2'

section "docker"
run docker --version
run docker compose version
run bash -c "docker ps --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'"
run bash -c "cd '$PROJECT_DIR' && ${COMPOSE[*]} ps"

section "saúde do backend"
HEALTH="$(curl -sS --max-time 10 'http://127.0.0.1:8080/api/actuator/health' 2>/dev/null || true)"
printf 'health local: %s\n' "${HEALTH:-sem resposta}"
run curl -sS --max-time 15 -o /dev/null -w 'health público: HTTP %{http_code} em %{time_total}s\n' "$BASE_URL/api/actuator/health"

section "containers — reinícios e uso"
run bash -c "docker inspect --format '{{.Name}} restarts={{.RestartCount}} status={{.State.Status}}' \$(docker ps -q) 2>/dev/null"
run bash -c 'docker stats --no-stream --format "table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}" 2>/dev/null | head -15'

section "últimos erros do backend"
run bash -c 'docker logs osmech-backend --since 24h 2>&1 | grep -iE "error|exception|fatal" | tail -25'

section "últimos erros do nginx"
run bash -c 'docker logs osmech-nginx --since 24h 2>&1 | grep -iE "error|crit|emerg" | tail -15'

section "certificado TLS (ACME/Traefik)"
if command -v openssl >/dev/null 2>&1; then
  HOST="$(printf '%s' "$BASE_URL" | sed -E 's#https?://##; s#/.*##')"
  run bash -c "echo | openssl s_client -servername '$HOST' -connect '$HOST:443' 2>/dev/null | openssl x509 -noout -subject -issuer -dates"
else
  printf '  openssl não instalado\n'
fi

section "backups"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/osmech}"
if [[ -d "$BACKUP_DIR" ]]; then
  run bash -c "ls -lh '$BACKUP_DIR' | tail -6"
  LATEST="$(ls -1t "$BACKUP_DIR"/osmech_*.sql.gz 2>/dev/null | head -1 || true)"
  if [[ -n "$LATEST" ]]; then
    printf 'mais recente: %s (%s)\n' "$LATEST" "$(du -h "$LATEST" | cut -f1)"
    if [[ -f "$LATEST.sha256" ]]; then
      run bash -c "cd '$BACKUP_DIR' && sha256sum -c '$(basename "$LATEST").sha256'"
    else
      printf '  ATENÇÃO: sem .sha256 ao lado do dump\n'
    fi
  else
    printf '  ATENÇÃO: nenhum dump encontrado\n'
  fi
else
  printf '  ATENÇÃO: %s não existe\n' "$BACKUP_DIR"
fi
run bash -c 'ls -1 /etc/cron.d/ 2>/dev/null | grep -i osmech || echo "  (nenhum cron do osmech em /etc/cron.d)"'

section "firewall / acesso"
run bash -c 'command -v ufw >/dev/null && ufw status verbose || echo "  ufw não instalado"'
run bash -c "ss -tlnp 2>/dev/null | grep -E ':(22|80|443|5432|8080)\b' || true"
run bash -c 'grep -iE "^PasswordAuthentication|^PermitRootLogin" /etc/ssh/sshd_config 2>/dev/null || echo "  (sshd_config sem essas diretivas explícitas)"'

section "disco por diretório grande"
run bash -c 'du -xh --max-depth=1 /var/lib/docker 2>/dev/null | sort -h | tail -5'

printf '\nFim do diagnóstico. Nada sensível foi impresso.\n'
