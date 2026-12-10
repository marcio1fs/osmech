#!/usr/bin/env bash
# =============================================================
# OSMECH — Deploy na VPS (build + containers + smoke test)
# Uso: ./deploy.sh
#
# API_URL padrão: https://www.osmech.com.br
# Para outro domínio: API_URL=https://app.exemplo.com ./deploy.sh
#
# Pré-requisitos: docker compose, flutter, .env.prod preenchido
# =============================================================
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT_DIR"

API_URL="${API_URL:-https://www.osmech.com.br}"
WEB_ROOT="${WEB_ROOT:-/var/www/osmech.com.br}"
COMPOSE="docker compose -f docker-compose.prod.yml --env-file .env.prod"

echo "╔══════════════════════════════════════════════╗"
echo "║           OSMECH — Deploy em produção        ║"
echo "╚══════════════════════════════════════════════╝"
echo "API_URL=$API_URL"

# 1. Pré-flight do env (falha antes de derrubar o que está no ar)
echo "[1/6] Validando .env.prod..."
bash scripts/check-production-env.sh .env.prod

# 2. Build do Flutter com API_URL obrigatória
echo "[2/6] Build do frontend..."
bash scripts/build-frontend.sh "$API_URL"

# 3. Publica os estáticos (se este host serve /var/www)
echo "[3/6] Publicando frontend em $WEB_ROOT/app ..."
if [[ -d "$WEB_ROOT" ]] && [[ -w "$WEB_ROOT" ]]; then
  rm -rf "$WEB_ROOT/app"
  mkdir -p "$WEB_ROOT/app"
  cp -r frontend/build/web/. "$WEB_ROOT/app/"
  echo "  ✓ frontend publicado"
else
  echo "  ! $WEB_ROOT não existe ou não é gravável; copie frontend/build/web manualmente."
  echo "    (a landing é construída por scripts/vps-deploy-completo.sh)"
fi

# 4. Sobe os containers
echo "[4/6] Subindo containers..."
$COMPOSE up -d --build

# 5. Aguarda o backend ficar saudável
echo "[5/6] Aguardando backend..."
HEALTHY=0
for i in $(seq 1 36); do
  if docker exec osmech-backend wget -qO- http://localhost:8080/api/actuator/health 2>/dev/null | grep -q '"UP"'; then
    echo "  ✓ backend UP"
    HEALTHY=1
    break
  fi
  echo "  ... aguardando ($i/36)"
  sleep 10
done

if [[ "$HEALTHY" != "1" ]]; then
  echo "ERRO: backend não ficou saudável. Logs:" >&2
  docker logs osmech-backend --tail=80 >&2 || true
  exit 1
fi

# 6. Smoke test (não fatal: rode manualmente se o DNS/TLS ainda não propagou)
echo "[6/6] Status:"
$COMPOSE ps

echo
echo "Deploy concluído. Valide com:"
echo "  SMOKE_BASE_URL=$API_URL bash scripts/smoke-test.sh"
