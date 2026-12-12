#!/usr/bin/env bash
# =============================================================
# OSMECH — Deploy remoto (executado NO VPS pelo workflow deploy.yml)
#
# Uso (no VPS, como root/sudo):
#   bash scripts/ci/remote-deploy.sh <sha-ou-tag> [diretório-do-projeto]
#
# O que faz:
#   1. atualiza o clone de /opt/osmech para o commit pedido (reset --hard);
#   2. valida o .env.prod antes de derrubar qualquer coisa;
#   3. roda scripts/vps-deploy-completo.sh (build + containers);
#   4. espera o backend ficar UP e FALHA se não ficar.
#
# Não mexe em .env.prod, acme.json, nginx/ssl nem backups (não roda git clean).
# =============================================================
set -Eeuo pipefail

TARGET_SHA="${1:-}"
PROJECT_DIR="${2:-${PROJECT_DIR:-/opt/osmech}}"

log() { printf '\n== %s ==\n' "$*"; }
die() { printf 'erro: %s\n' "$*" >&2; exit 1; }
trap 'printf "erro: linha %s falhou (comando: %s)\n" "$LINENO" "$BASH_COMMAND" >&2' ERR

[[ -n "$TARGET_SHA" ]] || die "uso: remote-deploy.sh <sha-ou-tag>"
[[ "$(id -u)" -eq 0 ]] || die "rode como root (o deploy instala pacotes e escreve em /var/www)"
command -v git >/dev/null || die "git não encontrado"
command -v docker >/dev/null || die "docker não encontrado"
[[ -d "$PROJECT_DIR/.git" ]] || die "$PROJECT_DIR não é um clone git (veja DEPLOY_VIA_GITHUB.md)"

cd "$PROJECT_DIR"
git config --global --add safe.directory "$PROJECT_DIR" 2>/dev/null || true

log "1/4 atualizando para $TARGET_SHA"
git fetch --prune --tags origin
git cat-file -e "${TARGET_SHA}^{commit}" 2>/dev/null || die "commit/tag '$TARGET_SHA' não existe no remoto"
git reset --hard "$TARGET_SHA"
git log -1 --oneline

[[ -f .env.prod ]] || die ".env.prod ausente em $PROJECT_DIR — copie do cofre/gerenciador de segredos"
[[ -f docker-compose.prod.yml ]] || die "docker-compose.prod.yml ausente em $PROJECT_DIR"

log "2/4 validando .env.prod"
bash scripts/check-production-env.sh .env.prod

log "3/4 build + containers (scripts/vps-deploy-completo.sh)"
bash scripts/vps-deploy-completo.sh

log "4/4 health check"
for attempt in $(seq 1 30); do
  if docker exec osmech-backend wget -qO- http://localhost:8080/api/actuator/health 2>/dev/null | grep -q '"UP"'; then
    printf 'backend UP (tentativa %s)\n' "$attempt"
    break
  fi
  if [[ "$attempt" -eq 30 ]]; then
    docker logs osmech-backend --tail=60 || true
    die "backend não ficou UP em 150s"
  fi
  sleep 5
done

docker compose -f docker-compose.prod.yml --env-file .env.prod ps || true
printf '\ndeploy de %s concluído\n' "$TARGET_SHA"
