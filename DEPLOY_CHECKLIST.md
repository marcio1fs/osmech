# OSMECH — Deploy Checklist (produção)

> Documento principal: **`PRODUCTION_READINESS.md`** (fechamento da auditoria,
> riscos aceitos e procedimentos). Este arquivo é o resumo operacional.

## 0) Antes de tudo

> Deploy pelo GitHub (manual, com aprovação e smoke test no runner):
> `Actions > Deploy (produção) > Run workflow`. Setup em **`DEPLOY_VIA_GITHUB.md`**.
> Diagnóstico somente-leitura no VPS: `bash scripts/vps-diagnose.sh`.

- [ ] Chaves expostas no Git foram rotacionadas (`scripts/rotate-secrets.sh`
      + painéis do Mercado Pago/SMTP/IA).
- [ ] `.env.prod` preenchido (sem placeholders) e `chmod 600`.
- [ ] `bash scripts/check-production-env.sh .env.prod` → OK.

## 1) Perfis

- `dev`: desenvolvimento local (SMTP opcional, JWT de dev).
- `prod`: produção. **O backend não sobe** com config inválida
  (`PRODUCTION_STRICT_MODE=true`).

## 2) Variáveis obrigatórias (prod)

Banco: `DB_USERNAME`, `DB_PASSWORD` (≥16).
JWT: `JWT_SECRET` (≥32 bytes), `JWT_EXPIRATION` (default 8h).
CORS: `CORS_ORIGINS` (somente https, sem `*`).
App: `APP_FRONTEND_URL` (https, inclui `/app`).
Admin: `ADMIN_EMAIL`, `ADMIN_INITIAL_PASSWORD` (≥12, 1º deploy).
Mercado Pago: `ACCESS_TOKEN`, `PUBLIC_KEY`, `WEBHOOK_SECRET`,
`NOTIFICATION_URL`, `SUCCESS/PENDING/FAILURE_URL`.
SMTP: `NOTIFICATION_EMAIL_ENABLED=true`, `SPRING_MAIL_HOST`,
`SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`.
Flyway: `FLYWAY_BASELINE_ON_MIGRATE=false` (ver §7 do PRODUCTION_READINESS).

## 3) Backend

```bash
cd backend
mvn clean verify            # testes inclusos
```

A imagem Docker também roda os testes (`mvn package`, sem `-DskipTests`).

## 4) Frontend

Sempre via script — ele recusa build sem URL pública e valida o bundle:

```bash
API_URL=https://www.osmech.com.br bash scripts/build-frontend.sh
```

Nunca publique um build sem `--dart-define=API_URL=...`: em release o app
falha com erro explícito em vez de tentar `localhost`.

## 5) Landing

```bash
cd landing
npm ci
npm run build     # gera out/ (static export)
```

## 6) Subida

```bash
./deploy.sh
# ou do zero:
bash scripts/vps-deploy-completo.sh
```

## 7) Pós-deploy (obrigatório)

```bash
SMOKE_BASE_URL=https://www.osmech.com.br bash scripts/smoke-test.sh
sudo bash scripts/install-backup-cron.sh
bash scripts/backup-postgres.sh
bash scripts/test-restore.sh
```

- [ ] health `UP`
- [ ] webhook sem assinatura → 401
- [ ] login inválido → 400/401 (nunca 500)
- [ ] "esqueci a senha" recebido de verdade no e-mail
- [ ] admin loga com a senha nova
- [ ] pagamento sandbox + webhook assinado
- [ ] `/api/actuator/metrics` → 401/403
- [ ] backup offsite configurado e restore de teste OK

## 8) Observações

- Não versionar segredos; `.env.prod` nunca vai para o Git.
- `prod` usa `ddl-auto=validate` + Flyway.
- Sessões podem ser revogadas na hora trocando a senha (token_version).
