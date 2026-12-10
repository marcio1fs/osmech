#!/usr/bin/env bash
# =============================================================
# OSMECH — Rotação dos segredos LOCAIS (JWT, banco, admin)
# Uso (no VPS, com a stack rodando):
#   sudo bash scripts/rotate-secrets.sh
#   sudo ROTATE_YES=1 bash scripts/rotate-secrets.sh   # sem confirmação
#
# O que este script NÃO faz (precisa ser feito nos painéis):
#   - Mercado Pago: access token, public key e webhook secret
#   - SMTP: senha do e-mail
#   - IA: chave do Gemini/OpenAI
#   - Backups offsite: chave do provedor de storage
#
# Requisito: as chaves antigas estiveram no histórico do Git e devem ser
# consideradas comprometidas (ver ROTATION_GUIDE.md).
# =============================================================
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT_DIR"
ENV_FILE="${ENV_FILE:-.env.prod}"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "ERRO: $ENV_FILE não encontrado." >&2
  exit 1
fi

# shellcheck disable=SC1090
set -a; source "$ENV_FILE"; set +a

if [[ "${ROTATE_YES:-0}" != "1" ]]; then
  echo "ATENÇÃO: isto vai rotacionar JWT_SECRET, DB_PASSWORD e a senha do admin."
  echo "Todas as sessões serão encerradas e o backend será recriado."
  read -r -p "Digite ROTACIONAR para continuar: " answer
  [[ "$answer" == "ROTACIONAR" ]] || { echo "Cancelado."; exit 1; }
fi

STAMP="$(date +%Y%m%d_%H%M%S)"
ENV_BACKUP="${ENV_FILE}.bak.${STAMP}"
cp -p "$ENV_FILE" "$ENV_BACKUP"
chmod 600 "$ENV_BACKUP"
echo "✓ backup do env: $ENV_BACKUP"

set_env() {
  local key="$1" value="$2"
  if grep -qE "^${key}=" "$ENV_FILE"; then
    sed -i "s|^${key}=.*|${key}=${value}|" "$ENV_FILE"
  else
    printf '\n%s=%s\n' "$key" "$value" >> "$ENV_FILE"
  fi
}

# ── 1. JWT ──────────────────────────────────────────────────
NEW_JWT="$(openssl rand -base64 64 | tr -d '\n')"
set_env JWT_SECRET "$NEW_JWT"
echo "✓ JWT_SECRET rotacionado (todos os tokens antigos foram invalidados)"

# ── 2. Senha do Postgres ───────────────────────────────────
NEW_DB_PASSWORD="$(openssl rand -base64 36 | tr -d '/+=' | cut -c1-28)"
if ! [[ "${NEW_DB_PASSWORD}" =~ ^[A-Za-z0-9]+$ ]]; then
  echo "ERRO: falha ao gerar senha segura do banco." >&2
  exit 1
fi

docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U "${DB_USERNAME}" -d postgres -v ON_ERROR_STOP=1 -q \
  -c "ALTER USER \"${DB_USERNAME}\" WITH PASSWORD '${NEW_DB_PASSWORD}';"
set_env DB_PASSWORD "$NEW_DB_PASSWORD"
echo "✓ DB_PASSWORD rotacionada no Postgres e no .env.prod"

# ── 3. Senha do admin ───────────────────────────────────────
NEW_ADMIN_PASSWORD="$(openssl rand -base64 24 | tr -d '/+=' | cut -c1-20)"
set_env ADMIN_INITIAL_PASSWORD "$NEW_ADMIN_PASSWORD"
set_env ADMIN_FORCE_PASSWORD_RESET true
echo "✓ ADMIN_INITIAL_PASSWORD rotacionada (aplicada no próximo boot)"

# ── 4. Recria o backend com os novos segredos ───────────────
echo "→ recriando backend..."
docker compose -f docker-compose.prod.yml --env-file "$ENV_FILE" up -d --force-recreate backend

echo "→ aguardando health..."
HEALTHY=0
for _ in $(seq 1 40); do
  if docker exec osmech-backend wget -qO- http://localhost:8080/api/actuator/health 2>/dev/null | grep -q '"UP"'; then
    HEALTHY=1
    break
  fi
  sleep 5
done

if [[ "$HEALTHY" != "1" ]]; then
  echo "ERRO: backend não ficou UP com os novos segredos. Últimos logs:" >&2
  docker logs osmech-backend --tail=60 >&2 || true
  echo "Restaure o env anterior se necessário: cp $ENV_BACKUP $ENV_FILE" >&2
  exit 1
fi

# Desliga o reset forçado: a senha nova já está no banco.
set_env ADMIN_FORCE_PASSWORD_RESET false
echo "✓ backend UP; ADMIN_FORCE_PASSWORD_RESET voltou para false"

echo
echo "════════════════════════════════════════════════════════════"
echo "ROTAÇÃO LOCAL CONCLUÍDA"
echo "  • JWT_SECRET: novo"
echo "  • DB_PASSWORD: nova (o Postgres já está usando)"
echo "  • Senha do admin: nova. Guarde-a agora:"
echo "      ADMIN_EMAIL=${ADMIN_EMAIL:-<definido no .env.prod>}"
echo "      senha: ${NEW_ADMIN_PASSWORD}"
echo "    (remova esta senha do histórico do terminal depois)"
echo
echo "AINDA PENDENTE (painéis externos):"
echo "  [ ] Mercado Pago: regenerar ACCESS_TOKEN/PUBLIC_KEY e WEBHOOK_SECRET"
echo "      e colar o MESMO webhook secret em MERCADOPAGO_WEBHOOK_SECRET."
echo "  [ ] SMTP: trocar a senha do e-mail em SPRING_MAIL_PASSWORD."
echo "  [ ] IA: revogar e gerar nova AI_OPENAI_API_KEY."
echo "  [ ] Backup offsite: rotacionar credencial do rclone/bucket."
echo "  [ ] GitHub: revogar tokens/Deploy Keys expostos."
echo "  [ ] Rodar: bash scripts/smoke-test.sh && bash scripts/test-restore.sh"
echo "════════════════════════════════════════════════════════════"
