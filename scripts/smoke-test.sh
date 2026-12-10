#!/usr/bin/env bash
# =============================================================
# OSMECH — Smoke test pós-deploy (somente leitura, não altera dados)
# Uso: SMOKE_BASE_URL=https://www.osmech.com.br bash scripts/smoke-test.sh
# =============================================================
set -uo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
if [[ -f "$ROOT_DIR/.env.prod" ]]; then
  # shellcheck disable=SC1090
  set -a; source "$ROOT_DIR/.env.prod"; set +a
fi

BASE_URL="${SMOKE_BASE_URL:-${1:-https://www.osmech.com.br}}"
BASE_URL="${BASE_URL%/}"
FAIL=0

check_status() {
  local label="$1" expected="$2" url="$3"
  shift 3
  local code
  code="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 15 "$@" "$url" 2>/dev/null || echo "000")"
  if [[ "$code" == "$expected" ]]; then
    echo "  ✓ $label (HTTP $code)"
  else
    echo "  ✗ $label (esperado $expected, recebido $code) — $url" >&2
    FAIL=$((FAIL + 1))
  fi
}

echo "== OSMECH smoke test — $BASE_URL =="

echo "[1/6] Health do backend"
HEALTH="$(curl -sS --max-time 15 "$BASE_URL/api/actuator/health" 2>/dev/null || true)"
if [[ "$HEALTH" == *'"UP"'* ]]; then
  echo "  ✓ /api/actuator/health UP"
else
  echo "  ✗ /api/actuator/health não retornou UP: ${HEALTH:0:120}" >&2
  FAIL=$((FAIL + 1))
fi

echo "[2/6] Landing / app / headers"
check_status "landing" 200 "$BASE_URL/"
check_status "app flutter" 200 "$BASE_URL/app/"
CSP="$(curl -sSI --max-time 15 "$BASE_URL/app/" 2>/dev/null | tr -d '\r' | grep -i '^content-security-policy:' || true)"
if [[ -n "$CSP" ]]; then
  if [[ "$CSP" == *"unsafe-eval"* ]]; then
    echo "  ✗ CSP do app contém 'unsafe-eval'" >&2
    FAIL=$((FAIL + 1))
  else
    echo "  ✓ CSP do app presente e sem unsafe-eval"
  fi
else
  echo "  ✗ CSP ausente no /app/" >&2
  FAIL=$((FAIL + 1))
fi

echo "[3/6] Webhook sem assinatura deve ser 401"
check_status "webhook sem HMAC" 401 \
  "$BASE_URL/api/mercadopago/webhook?type=payment&data.id=1" \
  -X POST -H "Content-Type: application/json" -d '{"data":{"id":"1"}}'

echo "[4/6] Login inválido não pode ser 5xx"
LOGIN_CODE="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 15 \
  -X POST -H "Content-Type: application/json" \
  -d '{"email":"smoke-test@example.invalid","senha":"errada123"}' \
  "$BASE_URL/api/auth/login" 2>/dev/null || echo "000")"
if [[ "$LOGIN_CODE" == "401" || "$LOGIN_CODE" == "400" || "$LOGIN_CODE" == "429" ]]; then
  echo "  ✓ login inválido responde $LOGIN_CODE"
else
  echo "  ✗ login inválido respondeu $LOGIN_CODE (esperado 400/401/429)" >&2
  FAIL=$((FAIL + 1))
fi

echo "[5/6] HTTPS / HSTS"
HSTS="$(curl -sSI --max-time 15 "$BASE_URL/" 2>/dev/null | tr -d '\r' | grep -i '^strict-transport-security:' || true)"
if [[ -n "$HSTS" ]]; then
  echo "  ✓ HSTS presente"
else
  echo "  ✗ HSTS ausente" >&2
  FAIL=$((FAIL + 1))
fi

echo "[6/6] Recuperação de senha (não deve vazar existência)"
FORGOT_CODE="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 15 \
  -X POST -H "Content-Type: application/json" \
  -d '{"email":"smoke-test@example.invalid"}' \
  "$BASE_URL/api/auth/forgot-password" 2>/dev/null || echo "000")"
if [[ "$FORGOT_CODE" == "200" ]]; then
  echo "  ✓ forgot-password responde 200 (anti-enumeração)"
else
  echo "  ✗ forgot-password respondeu $FORGOT_CODE" >&2
  FAIL=$((FAIL + 1))
fi

echo
if (( FAIL > 0 )); then
  echo "RESULTADO: $FAIL falha(s)." >&2
  exit 1
fi
echo "RESULTADO: todos os checks passaram."
echo "Lembrete: valide manualmente um pagamento sandbox + webhook assinado."
