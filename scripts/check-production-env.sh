#!/usr/bin/env bash
# =============================================================
# OSMECH — Pré-flight do .env.prod (roda ANTES do deploy)
# Uso: bash scripts/check-production-env.sh [arquivo]
# Exit 1 se alguma variável crítica estiver ausente/placeholder.
#
# Espelha (em shell) as regras do ProductionConfigValidator do backend,
# para falhar no deploy em vez de no boot do container.
# =============================================================
set -uo pipefail

ENV_FILE="${1:-.env.prod}"
ERRORS=0
WARNINGS=0

if [[ ! -f "$ENV_FILE" ]]; then
  echo "ERRO: $ENV_FILE não encontrado." >&2
  exit 1
fi

# shellcheck disable=SC1090
set -a
source "$ENV_FILE"
set +a

fail() { echo "  ✗ $1"; ERRORS=$((ERRORS + 1)); }
warn() { echo "  ! $1"; WARNINGS=$((WARNINGS + 1)); }
ok()   { echo "  ✓ $1"; }

is_placeholder() {
  local value="${1:-}"
  shopt -s nocasematch
  if [[ "$value" =~ (senha_forte|gere_|troque|change_me|changeme|placeholder|seudominio|seu_dominio|your_|sua_chave) ]]; then
    shopt -u nocasematch
    return 0
  fi
  shopt -u nocasematch
  return 1
}

require() {
  local name="$1" desc="$2" minlen="${3:-1}"
  local value="${!name:-}"
  if [[ -z "$value" ]]; then
    fail "$name ausente ($desc)."
    return 1
  fi
  if (( ${#value} < minlen )); then
    fail "$name com menos de $minlen caracteres ($desc)."
    return 1
  fi
  if is_placeholder "$value"; then
    fail "$name ainda é placeholder ($desc)."
    return 1
  fi
  ok "$name"
  return 0
}

echo "== OSMECH — validação de $ENV_FILE =="

echo "[1/6] Banco"
require DB_USERNAME "usuário do Postgres"
require DB_PASSWORD "senha do Postgres" 16

echo "[2/6] JWT / admin"
if require JWT_SECRET ">= 32 bytes" 32; then
  :
fi
if [[ -z "${ADMIN_EMAIL:-}" ]]; then
  fail "ADMIN_EMAIL ausente (não há admin em produção)."
elif [[ ! "$ADMIN_EMAIL" =~ ^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$ ]]; then
  fail "ADMIN_EMAIL inválido: $ADMIN_EMAIL"
elif [[ "$ADMIN_EMAIL" == *"@gmail.com" ]]; then
  warn "ADMIN_EMAIL usa Gmail pessoal; prefira um endereço do domínio."
else
  ok "ADMIN_EMAIL"
fi
if [[ -z "${ADMIN_INITIAL_PASSWORD:-}" ]]; then
  warn "ADMIN_INITIAL_PASSWORD vazio: a senha do admin NÃO será alterada. Necessário no 1º deploy."
elif (( ${#ADMIN_INITIAL_PASSWORD} < 12 )); then
  fail "ADMIN_INITIAL_PASSWORD com menos de 12 caracteres."
elif is_placeholder "${ADMIN_INITIAL_PASSWORD}"; then
  fail "ADMIN_INITIAL_PASSWORD ainda é placeholder."
else
  ok "ADMIN_INITIAL_PASSWORD"
fi

echo "[3/6] CORS / frontend"
if [[ -z "${CORS_ORIGINS:-}" ]]; then
  fail "CORS_ORIGINS ausente."
elif [[ "$CORS_ORIGINS" == *"*"* ]]; then
  fail "CORS_ORIGINS não pode conter curinga."
elif [[ "$CORS_ORIGINS" != *"https://"* ]]; then
  fail "CORS_ORIGINS deve usar https://."
elif [[ "$CORS_ORIGINS" == *localhost* || "$CORS_ORIGINS" == *127.0.0.1* ]]; then
  fail "CORS_ORIGINS contém origem local."
else
  ok "CORS_ORIGINS"
fi
if [[ -z "${APP_FRONTEND_URL:-}" ]]; then
  fail "APP_FRONTEND_URL ausente (links de e-mail iriam para localhost)."
elif [[ "$APP_FRONTEND_URL" != https://* ]]; then
  fail "APP_FRONTEND_URL deve começar com https://."
else
  ok "APP_FRONTEND_URL"
fi

echo "[4/6] Mercado Pago"
require MERCADOPAGO_ACCESS_TOKEN "access token" 20
require MERCADOPAGO_PUBLIC_KEY "public key" 10
require MERCADOPAGO_WEBHOOK_SECRET "segredo HMAC do webhook" 16
if [[ -z "${MERCADOPAGO_NOTIFICATION_URL:-}" || "$MERCADOPAGO_NOTIFICATION_URL" != https://* ]]; then
  fail "MERCADOPAGO_NOTIFICATION_URL deve ser https://.../api/mercadopago/webhook"
else
  ok "MERCADOPAGO_NOTIFICATION_URL"
fi

echo "[5/6] SMTP (recuperação de senha)"
if [[ "${NOTIFICATION_EMAIL_ENABLED:-true}" != "true" ]]; then
  fail "NOTIFICATION_EMAIL_ENABLED=false: recuperação de senha/verificação não funcionam."
else
  require SPRING_MAIL_HOST "host SMTP" 3
  require SPRING_MAIL_USERNAME "usuário SMTP" 3
  require SPRING_MAIL_PASSWORD "senha SMTP" 4
fi

echo "[6/6] Flags de produção"
if [[ "${PRODUCTION_STRICT_MODE:-true}" != "true" ]]; then
  warn "PRODUCTION_STRICT_MODE=false: o backend não falhará sozinho em config inválida."
else
  ok "PRODUCTION_STRICT_MODE"
fi
if [[ "${FLYWAY_BASELINE_ON_MIGRATE:-false}" == "true" ]]; then
  warn "FLYWAY_BASELINE_ON_MIGRATE=true: use apenas no primeiro deploy de banco legado."
fi
if [[ "${RATE_LIMIT_MODE:-memory}" == "memory" ]]; then
  warn "RATE_LIMIT_MODE=memory: OK para 1 instância; com scale > 1 use redis."
fi

echo
if (( ERRORS > 0 )); then
  echo "RESULTADO: $ERRORS erro(s), $WARNINGS aviso(s). Deploy BLOQUEADO." >&2
  exit 1
fi
echo "RESULTADO: OK ($WARNINGS aviso(s))."
