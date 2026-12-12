# OSMECH — Prontidão para produção (fechamento da auditoria de 04/12/2026)

Este documento fecha, item por item, os bloqueadores da auditoria. Ele separa
**o que foi corrigido no código** do **que só você pode fazer** (painéis
externos, DNS, rotação de credenciais).

> **Regra de ouro:** nenhuma chave que já apareceu no Git pode ser reutilizada.
> O código agora **falha o boot** se detectar placeholder, mas ele não tem como
> saber se uma chave "nova" é, na verdade, a antiga vazada.

---

## 1. Status dos bloqueadores (P0)

| # | Item | Situação no código | Ação humana pendente |
|---|------|--------------------|----------------------|
| 1 | Rotação de chaves | `.env.prod.example` sem defaults, `ProductionConfigValidator` rejeita placeholders, `scripts/rotate-secrets.sh` rotaciona JWT/DB/admin, CI com gitleaks | Rotacionar **Mercado Pago, SMTP, IA** nos painéis; purgar histórico do Git |
| 2 | E-mail de produção | SMTP configurado em `application.yml`/prod, validador exige `NOTIFICATION_EMAIL_ENABLED=true` + host/usuário | Criar caixa `noreply@osmech.com.br`, preencher senha, testar "esqueci a senha" |
| 3 | Admin de produção | `AdminInitializer` não reescreve senha a cada restart, exige senha no 1º deploy, V14 remove o Gmail legado | Definir `ADMIN_EMAIL` + `ADMIN_INITIAL_PASSWORD` forte |
| 4 | Backup | `backup-postgres.sh` com checksum + offsite (rclone) + verificação; `install-backup-cron.sh`; `test-restore.sh` | Configurar rclone/offsite e agendar; rodar 1 restore de teste |
| 5 | Build sem `API_URL` | `scripts/build-frontend.sh` recusa build sem URL pública e valida o bundle; guard em runtime (`kReleaseMode`); CI builda com URL | Usar `deploy.sh`/`vps-deploy-completo.sh` (não buildar à mão) |

## 2. Status dos riscos altos (P1)

| Item | Correção |
|------|----------|
| `DEBUG` em produção | `application.yml` em INFO; `application-prod.yml` e `logback-spring.xml` em INFO/WARN |
| JWT 24h sem revogação | Default de **8h** em prod + claim `tv` (`token_version`, V13): trocar/redefinir senha revoga todas as sessões |
| Rate limit spoofável | `trust-proxy` explícito + nginx com `real_ip` e **sobrescrevendo** `X-Real-IP`/`X-Forwarded-For`; webhook tem limite próprio (120/min) |
| `IllegalStateException` vazando | Em prod o cliente recebe mensagem genérica; detalhe só no log |
| `FLYWAY_BASELINE_ON_MIGRATE` | Default `false` em todos os perfis; procedimento de baseline documentado (§7) |
| Dockerfile `skipTests` | Build da imagem roda `mvn package` com testes; CI constrói a imagem |
| CI não builda landing | Job `landing` roda lint **e** `next build`, exige `out/index.html` |
| Landing sem `output: export` | `next.config.mjs` corrigido (o deploy copiava `out/` que não existia) |
| Traefik com `docker.sock` | `tecnativa/docker-socket-proxy` read-only; Traefik não monta mais o socket |
| CSP permissiva | Landing e app têm CSP separadas; app sem `unsafe-eval`, `connect-src` limitado ao próprio domínio (+ fontes do `google_fonts`); headers repetidos nas locations que declaram `add_header` |
| Sem limites de recursos | `deploy.resources` (CPU/RAM) e logs rotacionados em todos os serviços |

## 3. Status dos riscos médios (P2)

| Item | Situação |
|------|----------|
| Equipe/RBAC | **Não implementado** (não estava no `main`). Fora do escopo do piloto; aceito como risco até a próxima release. |
| 2FA | Não implementado. Recomendado para ADMIN antes de abrir a clientes pagantes. |
| gitleaks | Job bloqueante na árvore atual + job informativo no histórico. |
| Monitoramento | Healthchecks + smoke test; **configure** um uptime externo (UptimeRobot/BetterStack) apontando para `/api/actuator/health` e alerta de erro 5xx. |
| Gmail pessoal no seed | V14 remove o admin placeholder; admin vem só de `ADMIN_EMAIL`. |
| Admin reescrito a cada restart | Corrigido: só cria, define se hash for placeholder, ou com `ADMIN_FORCE_PASSWORD_RESET=true`. |
| `metrics` exposto | Actuator agora expõe apenas `health,info` em prod. |

---

## 4. Checklist de go-live (execute na ordem)

### 4.1 Rotação (obrigatório — P0)

```bash
# No VPS, com a stack atual rodando:
sudo bash scripts/rotate-secrets.sh
```

O script rotaciona **JWT, senha do Postgres e senha do admin**, recria o backend
e valida o health. Depois, nos painéis:

- [ ] Mercado Pago → regenerar **Access Token** e **Public Key**.
- [ ] Mercado Pago → definir **Webhook Secret**; colar o mesmo valor em
      `MERCADOPAGO_WEBHOOK_SECRET`.
- [ ] SMTP → senha nova em `SPRING_MAIL_PASSWORD`.
- [ ] IA → revogar e gerar nova `AI_OPENAI_API_KEY`.
- [ ] Backup offsite → credencial nova do rclone/bucket.
- [ ] **VPS** → trocar a senha do root e passar a entrar só por chave SSH
      (`PasswordAuthentication no`). Essa senha ficou exposta em `check_logo.py`
      (removida do código, mas presente no histórico).
- [ ] GitHub → revogar tokens/chaves de deploy antigos.
- [ ] Purgar o histórico do Git — runbook completo em **`PURGE_HISTORY.md`**
      (script `scripts/prepare-history-purge.sh`). Depois disso o job
      `secrets-history` deixa de ser informativo e o GitGuardian fica verde.

> A purga do histórico reescreve commits e exige force-push coordenado. Faça
> depois de rotacionar tudo; rotacionar antes é o que realmente fecha o risco.

### 4.2 `.env.prod`

```bash
cp .env.prod.example .env.prod
chmod 600 .env.prod
# preencha os valores e valide antes de subir:
bash scripts/check-production-env.sh .env.prod
```

Preencha obrigatoriamente: `DB_PASSWORD`, `JWT_SECRET` (≥32 bytes),
`ADMIN_EMAIL`, `ADMIN_INITIAL_PASSWORD` (≥12), `CORS_ORIGINS`,
`APP_FRONTEND_URL`, `MERCADOPAGO_*`, `MERCADOPAGO_WEBHOOK_SECRET` e SMTP.

### 4.3 SMTP ponta a ponta

- [ ] `NOTIFICATION_EMAIL_ENABLED=true`, `SPRING_MAIL_HOST`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`.
- [ ] `docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --force-recreate backend`
- [ ] `POST /api/auth/forgot-password` com um e-mail real → receber o link.
- [ ] Abrir o link (`APP_FRONTEND_URL` + `/reset-password?token=...`) e trocar a senha.
- [ ] Confirmar que a sessão antiga foi revogada (401) após o reset.

### 4.4 Backup

```bash
# instala cron diário 03:00 + logrotate
sudo bash scripts/install-backup-cron.sh

# preencha BACKUP_RCLONE_REMOTE no .env.prod e teste:
bash scripts/backup-postgres.sh

# valide o restore em banco descartável:
bash scripts/test-restore.sh
```

- [ ] `BACKUP_RCLONE_REMOTE` aponta para storage **fora do VPS**.
- [ ] O log `/var/log/osmech-backup.log` mostra upload offsite com tamanho conferido.
- [ ] Um restore de teste passou.
- [ ] Configure alerta se o cron falhar (ex.: healthcheck externo do arquivo mais recente).

### 4.5 Build e publicação

```bash
# Frontend (recusa build sem URL pública e valida o bundle)
API_URL=https://www.osmech.com.br bash scripts/build-frontend.sh

# Landing (export estático em landing/out)
cd landing && npm ci && npm run build && cd ..

# Deploy completo
./deploy.sh
# ou, do zero: bash scripts/vps-deploy-completo.sh

# alternativa auditável pelo GitHub (aprovação humana + smoke test no runner):
#   Actions > Deploy (produção) > Run workflow — veja DEPLOY_VIA_GITHUB.md
```

- [ ] `frontend/build/web/main.dart.js` contém `https://www.osmech.com.br`.
- [ ] `landing/out/index.html` existe.
- [ ] `SPRING_PROFILES_ACTIVE=prod` no container (`docker exec osmech-backend env | grep SPRING_PROFILES`).
- [ ] Traefik: `touch acme.json && chmod 600 acme.json`, remova o container
      antigo (`docker rm -f traefik`) e suba
      `docker compose --env-file .env.prod -f docker-compose.traefik.yml up -d`
      (projeto separado `osmech-edge`; `down --remove-orphans` do app não o derruba).
- [ ] **Não** rode os scripts legados `deploy_traefik.ps1`/`update_traefik.ps1`
      em produção: eles voltam a montar o `docker.sock` no Traefik. Use
      `docker-compose.traefik.yml` (socket-proxy).

### 4.6 Smoke test

```bash
SMOKE_BASE_URL=https://www.osmech.com.br bash scripts/smoke-test.sh
```

- [ ] health UP
- [ ] landing 200, app 200, CSP presente **sem** `unsafe-eval`
- [ ] webhook sem assinatura → **401** (prova que o HMAC está ligado)
- [ ] login inválido → 400/401 (nunca 500)
- [ ] HSTS presente
- [ ] forgot-password → 200 (anti-enumeração)

Manualmente:

- [ ] Login do admin com a senha nova.
- [ ] Criar OS, lançar transação, verificar isolamento (outro usuário não vê).
- [ ] Pagamento **sandbox** e webhook **assinado** com o secret atual.
- [ ] `https://www.osmech.com.br/api/actuator/metrics` → **401/403**.

---

## 5. Comportamento novo do startup (importante)

Em `prod` com `PRODUCTION_STRICT_MODE=true` (default), o backend **não sobe** se:

- `JWT_SECRET` ausente/curto/placeholder;
- `CORS_ORIGINS` vazio, com `*`, sem `https`, ou com localhost/placeholder;
- `MERCADOPAGO_ACCESS_TOKEN` vazio/placeholder;
- `MERCADOPAGO_WEBHOOK_SECRET` vazio/curto;
- `DB_PASSWORD` fraca/placeholder;
- `ADMIN_EMAIL` ausente/inválido;
- `ADMIN_INITIAL_PASSWORD` definida mas fraca (<12) ou placeholder;
- SMTP desligado ou `SPRING_MAIL_HOST`/`SPRING_MAIL_USERNAME` vazios;
- `APP_FRONTEND_URL` vazio, sem https, ou local.

A mensagem lista todos os problemas **sem imprimir valores de segredo**.
`PRODUCTION_STRICT_MODE=false` existe apenas para diagnóstico — não deixe assim.

## 6. Rotação de senha e sessões

- O JWT carrega `tv` (token_version). `JwtAuthFilter` compara com o banco.
- Trocar a senha (perfil) ou redefinir (recuperação) incrementa `token_version`.
- Efeito: todos os JWTs antigos do usuário passam a retornar 401 imediatamente.
- Trocar `JWT_SECRET` invalida **todos** os usuários de uma vez (último recurso).

## 7. Flyway em banco legado (atenção)

O baseline automático foi **desligado**. Cenários:

**Banco novo (vazio)** — nada a fazer; `V1..V14` rodam em ordem.

**Banco criado por `ddl-auto=update` (sem `flyway_schema_history`)** — o Flyway
recusa por "non-empty schema". Faça **uma vez**, com backup em mãos:

```bash
# 1. backup
bash scripts/backup-postgres.sh

# 2. suba o backend com baseline explícito na versão 12
FLYWAY_BASELINE_ON_MIGRATE=true FLYWAY_BASELINE_VERSION=12 \
  docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --force-recreate backend

# 3. confirme que V13/V14 foram aplicadas
docker exec osmech-postgres psql -U "$DB_USERNAME" -d oficina_db \
  -c "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;"

# 4. volte para false no .env.prod e recrie o backend
```

**Banco já com histórico Flyway** — apenas `up` normal; `V13`/`V14` aplicam.

> `V14` remove `marciofs426@gmail.com` **somente** se a senha ainda for o
> placeholder (ou seja, nunca teve login utilizável).

## 8. Riscos aceitos nesta release

| Risco | Por quê | Mitigação até a próxima |
|-------|---------|-------------------------|
| Sem equipe/RBAC por oficina | Não estava no `main` | Piloto com 1 oficina; não vender multi-usuário ainda |
| Sem 2FA | Implementação maior | Senha longa + rate limit + e-mail verificado |
| Rate limit em memória | 1 instância | Se escalar, `RATE_LIMIT_MODE=redis` + Redis no compose |
| Sem refresh token | 8h + relogin | Avaliar refresh com rotação na próxima release |
| Postgres sem TLS interno | Tráfego só na rede Docker, porta não publicada | Se houver requisito de compliance, habilitar TLS + `sslmode=verify-full` |
| Sem APM/Sentry | Escopo | Uptime externo + alerta de logs/5xx |
| Histórico do Git com chaves antigas | Requer force-push coordenado | Chaves rotacionadas tornam o histórico inútil para ataque; runbook pronto em `PURGE_HISTORY.md` (script que prepara e verifica, sem publicar) |
| `npm audit` critica o Next 14 | A landing é **export estático** (`out/`) servido pelo nginx: não há Next server, image optimizer, middleware nem Server Actions em runtime, que é onde as CVEs exploram | Migrar para Next 15/16 (major, React 19) na próxima janela; `postcss`/`nanoid`/`source-map-js` já foram corrigidos via `overrides` |

## 9. Evidência de CI (executado em 10/12/2026, PR #8)

O ambiente de desenvolvimento não tinha JDK, Maven, Flutter nem Docker, então
tudo foi validado no GitHub Actions. A primeira execução real encontrou
problemas que já existiam no `main` e que nenhum teste local pegaria:

| Achado | Situação | Correção |
|--------|----------|----------|
| `SecurityConfig` importava `org.springframework.security.web.header.ReferrerPolicyHeaderWriter` (pacote inexistente) e usava `Policy` em vez do enum `ReferrerPolicy` | **O backend não compilava no `main`** | import e enum corrigidos |
| `MercadoPagoWebhookServiceSignatureTest` sem o novo `AuditService` | não compilava | mock adicionado |
| Teste de assinatura usava `ts=1700000000` (2023) | falhava por anti-replay, não por HMAC | timestamp atual |
| `MercadoPagoWebhookControllerTest` postava `/api/...` sem `.contextPath("/api")` | 404 no MockMvc | context-path explícito |
| `flutter build web` quebrado | `image 4.11.0` chama `ZLibDecoder.decodeLazy` (inexistente no `archive 4.0.9`) | `pdf: 3.12.0` + `image: 4.8.0` (a combinação do `pubspec.lock`) |
| `flutter analyze` com 2 avisos + 51 infos | build vermelho | avisos removidos; `--no-fatal-infos` (deprecação de `material.dart` é do próprio Flutter 3.47) |
| gitleaks acusava `JWT_SECRET=` vazio (falso positivo do `generic-api-key`) | job vermelho | reordenação no `.env.prod.example` |

Resultado: **backend (Maven + testes), imagem Docker com testes, Flutter
(analyze + test + build web com `API_URL` embutida), landing (export), nginx
(`nginx -t`), compose (`config`) e gitleaks da árvore atual passam.**

Continuam vermelhos, por motivo conhecido:

- **gitleaks histórico** (`continue-on-error`) e **GitGuardian**: as chaves
  antigas ainda estão nos commits antigos. Só a purga do histórico (§4.1)
  resolve — por isso a rotação é obrigatória.

## 10. PWA do app

`frontend/web/manifest.json` e `index.html` saíram do template do Flutter
(nome "osmech", "A new Flutter project", azul padrão). Agora têm nome,
descrição em pt-BR, `theme_color`/`background_color` da marca e ícones
192/512 + maskable gerados a partir de `assets/logo.jpg`.

## 11. Rollback

```bash
# volta a imagem/container anterior
docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --force-recreate

# se uma migração quebrou, restaure o dump (planeje janela e pare o backend)
bash scripts/test-restore.sh              # valide o dump primeiro

# restore REAL (destrutivo — só com janela e backup do estado atual):
docker compose -f docker-compose.prod.yml stop backend
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U "$DB_USERNAME" -d postgres -c "DROP DATABASE oficina_db;"
docker compose -f docker-compose.prod.yml exec -T postgres \
  psql -U "$DB_USERNAME" -d postgres -c "CREATE DATABASE oficina_db;"
gunzip -dc /var/backups/osmech/osmech_AAAAMMDD_HHMMSS.sql.gz \
  | docker compose -f docker-compose.prod.yml exec -T postgres \
      psql -U "$DB_USERNAME" -d oficina_db
docker compose -f docker-compose.prod.yml start backend
```

O `scripts/rotate-secrets.sh` cria `.env.prod.bak.<timestamp>` antes de mudar
qualquer valor — use-o se precisar voltar atrás.

## 12. Veredito

- **Piloto interno (1 oficina):** pronto para tentar, **desde que** §4.1–§4.6
  estejam completos. O código agora impede os erros silenciosos da auditoria e
  build/testes passam no CI (§9).
- **Abrir para clientes pagantes:** ainda **não** — faltam RBAC por oficina,
  2FA para admin, monitoramento com alerta e purga do histórico do Git.
