#!/usr/bin/env bash
# =============================================================
# OSMECH — Build do Flutter Web com API_URL obrigatória
# Uso: API_URL=https://www.osmech.com.br bash scripts/build-frontend.sh
#      bash scripts/build-frontend.sh https://www.osmech.com.br
#
# Motivo (auditoria 04/12): o fallback do app era http://127.0.0.1:8081.
# Um build sem --dart-define subia em produção falando com localhost.
# Este script recusa builds sem URL pública e valida o artefato gerado.
# =============================================================
set -euo pipefail

API_URL="${API_URL:-${1:-}}"
BASE_HREF="${BASE_HREF:-/app/}"
ALLOW_HTTP="${ALLOW_HTTP:-0}"

if [[ -z "$API_URL" ]]; then
  echo "ERRO: API_URL não informada." >&2
  echo "Uso: API_URL=https://www.osmech.com.br bash scripts/build-frontend.sh" >&2
  exit 2
fi

# Normaliza barra final
API_URL="${API_URL%/}"

if [[ "$ALLOW_HTTP" != "1" ]]; then
  if [[ "$API_URL" != https://* ]]; then
    echo "ERRO: API_URL deve começar com https:// (recebido: $API_URL)." >&2
    echo "Para um teste local consciente, use ALLOW_HTTP=1." >&2
    exit 2
  fi
fi

case "$API_URL" in
  *localhost*|*127.0.0.1*|*10.0.2.2*|*seudominio*)
    echo "ERRO: API_URL aponta para localhost/placeholder: $API_URL" >&2
    exit 2
    ;;
esac

if ! command -v flutter >/dev/null 2>&1; then
  echo "ERRO: flutter não encontrado no PATH." >&2
  exit 3
fi

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT_DIR/frontend"

echo "== Flutter Web =="
echo "API_URL=$API_URL"
echo "BASE_HREF=$BASE_HREF"

flutter pub get
flutter build web --release --base-href "$BASE_HREF" --dart-define=API_URL="$API_URL"

if [[ ! -f build/web/index.html ]]; then
  echo "ERRO: build/web/index.html não foi gerado." >&2
  exit 1
fi

# dart2js inlina o const String.fromEnvironment: se a URL não estiver no
# bundle, o --dart-define não entrou e o app usaria o fallback.
if ! grep -qF "$API_URL" build/web/main.dart.js; then
  echo "ERRO: API_URL não foi encontrada em build/web/main.dart.js." >&2
  echo "O build NÃO deve ser publicado (app cairia no fallback local)." >&2
  exit 1
fi

if grep -qF "http://127.0.0.1:8081" build/web/main.dart.js; then
  echo "AVISO: string de fallback local ainda aparece no bundle (normal se o código mantém o default)." >&2
fi

echo "OK: build em frontend/build/web (API_URL embutida: $API_URL)"
