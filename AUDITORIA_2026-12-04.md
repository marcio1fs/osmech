# OSMECH — Auditoria Completa de Segurança, Infraestrutura e Funcionalidades

**Data:** 04/12/2026
**Escopo:** Backend Spring Boot 3.2 (Java 21) + Frontend Flutter Web + Landing Next.js + Infra (Docker Compose, Nginx, Traefik, Cloudflare, Vault)
**Arquivos revisados:** ~150 (Java, Dart, TS, YAML, SQL, scripts)
**Relatórios anteriores:** `AUDIT_REPORT.md` (jun/2025), `SECURITY_AUDIT_REPORT.md`, `SECURITY_VULNERABILITY_REPORT.md` — este relatório substitui e atualiza todos eles com o estado real do código em 04/12/2026.

---

## 1. Resumo executivo

O OSMECH é um SaaS funcional e bem estruturado para um projeto em estágio inicial: multi-tenant por `usuarioId`, JWT com validação forte, webhook Mercado Pago com HMAC + idempotência, rate limiting implementado, Flyway versionado, Docker multi-stage com usuário não-root e Traefik com Let's Encrypt.

Porém, **não está pronto para produção segura sem correções P0**. Os bloqueadores são: (1) fluxo de autenticação quebrado (recuperação/verificação de e-mail lançam exceção), (2) credenciais reais expostas em relatório versionado, (3) upload de logo sem validação, (4) Traefik dashboard sem autenticação + `docker.sock`, (5) ausência total de backup/monitoramento/CI/testes, (6) vazamento de detalhes de erro em produção e (7) `AuditService` morto (zero trilha de auditoria).

| Área | Nota (0–10) | Situação |
|---|---|---|
| Autenticação / Autorização | 5 | JWT ok, mas recuperação/verificação quebradas, sem refresh/revogação |
| Segurança de API | 5 | Rate limit existe mas mal configurado; sem headers; erro vaza detalhe |
| Pagamentos / Webhook | 7 | HMAC + idempotência bons; fail-open em dev e sem replay window |
| Multi-tenancy (IDOR) | 7 | `usuarioId` respeitado na maioria; 2 pontos a corrigir |
| Infra / Deploy | 4 | Docker ok, mas sem backup, sem monitoramento, sem CI, Traefik exposto |
| Qualidade / Testes | 2 | 3 testes (só webhook), 0 testes frontend/landing, sem CI |
| Funcionalidades completas | 6 | OS/estoque/financeiro ok; auth, auditoria e WhatsApp com lacunas |

**Contagem de achados desta auditoria:** 4 Críticos · 9 Altos · 12 Médios · 8 Baixos = **33 achados**.

---

## 2. O que está BOM (manter)

- **JWT forte:** `JwtUtil` exige secret ≥ 32 bytes e falha no startup sem ele. `application.yml` não tem fallback hardcoded (só `application-dev.yml` tem — ver §3.4).
- **Webhook MP:** validação HMAC-SHA256, consulta ao MP antes de atualizar, idempotência por `eventKey` com índice único, `externalReference` = `pagamentoId`. Testes de assinatura existem.
- **Multi-tenancy:** OS, estoque, financeiro, pagamentos e mecânicos filtram por `usuarioId` do token. `OrdemServicoService.buscarPorId` retorna 403 se `usuarioId` não bate.
- **Rate limiting:** dois modos (memória + Redis), login 5/min + 15/15min, geral 60/min. `RestTemplate` centralizado com timeouts.
- **Banco:** Flyway V1–V10, `ddl-auto=validate` em prod, índices bem pensados, `ON CONFLICT` no seed de planos.
- **Docker:** multi-stage, usuário `osmech` não-root, `MaxRAMPercentage`, healthchecks, `depends_on: service_healthy`.
- **Assinatura:** valor sempre do banco (nunca do request), cancelamento faz downgrade para FREE, `confirmar()` manual bloqueado para ASSINATURA.
- **Validação de negócio:** CPF/CNPJ com dígito verificador, telefone 10/11 dígitos, placa obrigatória, transição de status validada, desconto 0–10%.

---

## 3. Achados CRÍTICOS (corrigir antes de qualquer deploy público)

### C1 — Fluxo de autenticação quebrado: recuperação e verificação de e-mail não funcionam
**Arquivos:** `backend/.../auth/service/AuthService.java:94-106`, `backend/.../auth/controller/AuthController.java`, `backend/.../user/entity/Usuario.java`, `frontend/lib/pages/forgot_password_page.dart`, `reset_password_page.dart`, `verify_email_page.dart`, `frontend/lib/services/auth_service.dart`

- `verifyEmail()`, `forgotPassword()` e `resetPassword()` lançam `UnsupportedOperationException("...indisponível no modo local rápido")`. Os endpoints `POST /api/auth/forgot-password`, `/reset-password`, `/verify-email` existem e o frontend tem as 3 telas — **todo clique nessas telas retorna 500**.
- A migração `V7__add_auth_verification_fields.sql` criou `email_verificado`, `verification_token`, `reset_password_token`, `reset_password_token_expiry`, mas a entidade `Usuario` **não tem esses campos** → schema e entidade divergem. Com `ddl-auto=validate` em prod, isso pode até quebrar o startup se o Hibernate validar colunas extras (hoje não quebra porque colunas extras são ignoradas, mas é dívida técnica grave).
- `register()` gera `vToken` e **descarta** (não salva, não envia e-mail). Comentário no código admite: "sua entidade Usuario atual não suporta verificationToken".
- `register()` **não retorna token** (retorna só email/nome/role), mas o frontend (`AuthService.register`) espera `body['token']` e `body['plano']` → após cadastro o usuário não entra automaticamente; o fluxo de "cadastro → login" está quebrado na prática.
- **Impacto:** usuário que esquece a senha **perde a conta para sempre** (sem suporte manual). Sem verificação, qualquer e-mail (inclusive inexistente) cria conta. Sem recuperação, o `EmailService.enviarEmailRecuperacaoSenha()` é código morto.
- **Correção (P0):**
  1. Adicionar os 4 campos à entidade `Usuario` + `@PrePersist` para expiração.
  2. Implementar `register` → salva `verification_token` + chama `emailService.enviarEmailVerificacao()` (assíncrono).
  3. Implementar `forgotPassword` → gera token com expiração 1h, salva hash do token (não o token puro), envia e-mail, **sempre retorna 200** mesmo se e-mail não existir (anti-enumeração).
  4. Implementar `resetPassword` → valida token + expiração, troca senha, invalida token, audita.
  5. Implementar `verifyEmail` → valida token, marca `email_verificado=true`.
  6. Decidir política: bloquear login sem verificar ou permitir com banner. Recomendado: permitir login mas bloquear ações sensíveis até verificar.
  7. Fazer `register` retornar `token` + `plano` (ou ajustar frontend para redirecionar ao login com mensagem).

### C2 — Credenciais reais expostas em relatório versionado + hash de admin no repositório
**Arquivos:** `SECURITY_VULNERABILITY_REPORT.md` (contém `MERCADOPAGO_ACCESS_TOKEN`, `MERCADOPAGO_PUBLIC_KEY`, `MERCADOPAGO_WEBHOOK_SECRET`, `JWT_SECRET`, `DB_PASSWORD`, `AI_OPENAI_API_KEY` em texto puro), `backend/src/main/resources/db/migration/V10__seed_admin_user.sql` (hash bcrypt do admin `marciofs426@gmail.com`)

- O relatório de vulnerabilidade **publica os segredos de produção no próprio Git**. Mesmo que `.env` não esteja trackeado (está ignorado corretamente), o relatório está — qualquer pessoa com acesso ao repo (ou que clone um fork) tem as chaves.
- `V10` insere admin com hash bcrypt versionado + `ON CONFLICT (email) DO UPDATE SET senha = EXCLUDED.senha` → **a cada deploy/migrate, a senha do admin é resetada para o valor da migração**. Se a senha original for fraca, é crackeável offline a partir do repo.
- **Correção (P0, imediata):**
  1. **Revogar e rotacionar TODAS as chaves citadas no relatório** (Mercado Pago, JWT, DB, Gemini/OpenAI) — assumir comprometimento.
  2. Remover os valores do relatório (substituir por `[REDACTUADO]`) e reescrever o histórico ou, no mínimo, documentar a rotação. Ideal: `git filter-repo` para purgar, ou aceitar o histórico mas rotacionar (rotação é obrigatória de qualquer forma).
  3. Remover `V10` do Flyway em produção: criar admin via variável de ambiente no startup (`ADMIN_EMAIL` + `ADMIN_INITIAL_PASSWORD` já existem no compose mas **não são usados por nenhum código** — ver §4) ou via script manual único, nunca via migração versionada.
  4. Adicionar pre-commit hook (gitleaks/trufflehog) para bloquear segredos.

### C3 — Upload de logo sem validação de tipo/conteúdo (stored XSS / upload malicioso)
**Arquivos:** `backend/.../user/service/UserService.java:121-150` (`uploadLogo`), `backend/.../config/UploadController.java`, `backend/src/main/resources/application.yml` (multipart 10MB/15MB)

- `uploadLogo` aceita **qualquer arquivo**: pega a extensão do `originalFilename` sem whitelist, sem checar `contentType`, sem validar magic bytes, sem redimensionar. Um atacante pode enviar `logo.html`, `logo.svg` com script, ou `logo.jsp` (não executa no Spring, mas `UploadController` serve com `Files.probeContentType` — um HTML será servido como `text/html` → **XSS armazenado** quando outro usuário/oficina abrir a URL).
- Sem limite de quota por usuário (oficina pode encher disco com logos de 10MB cada).
- `UploadController` tem proteção contra path traversal (`normalize` + `startsWith(dir)` — bom), mas serve qualquer arquivo da pasta com cache de 30 dias.
- **Correção (P0):**
  1. Whitelist: apenas `jpg/jpeg/png/webp` (e opcionalmente `svg` **sem script** — recomendado: bloquear SVG).
  2. Validar magic bytes (Apache Tika ou `ImageIO.read()`), rejeitar se não for imagem.
  3. Limitar tamanho (ex.: 2MB para logo), redimensionar (ex.: max 512×512) com Thumbnailator/ImageIO.
  4. Gerar nome sem extensão do usuário (já faz com UUID — manter) e **forçar extensão pela validação**, nunca pelo filename.
  5. Servir com `Content-Disposition: inline` + `Content-Security-Policy: default-src 'none'; sandbox` + `X-Content-Type-Options: nosniff` para arquivos de upload.
  6. Deletar logo antiga ao trocar (hoje acumula órfãos).

### C4 — Traefik dashboard exposto sem autenticação + `docker.sock` montado
**Arquivos:** `docker-compose.traefik.yml` (`TRAEFIK_API_DASHBOARD=true`, sem middleware de auth), `traefik/traefik.yml` (`api.dashboard: true`), `docker-compose.prod.yml` (labels do Traefik)

- O dashboard do Traefik fica acessível sem Basic Auth (o `HTTPS_SETUP.md` diz "Configure HTTP Basic Auth" mas **não foi configurado**). Dashboard expõe topologia, rotas e status — útil para atacante mapear o sistema.
- Traefik monta `/var/run/docker.sock` → se o container for comprometido, **controle total do host** (criar containers privilegiados, ler volumes, etc.).
- `TRAEFIK_CERTIFICATESRESOLVERS_LETSENCRYPT_ACME_EMAIL: "seu-email@osmech.com.br"` é placeholder — certificados podem falhar silenciosamente.
- **Correção (P0):**
  1. Desabilitar dashboard em prod (`TRAEFIK_API_DASHBOARD=false`) ou proteger com Basic Auth via middleware + secret gerado com `htpasswd`.
  2. Restringir dashboard à rede interna/VPN (não expor via router público).
  3. Definir e-mail real do Let's Encrypt e testar emissão em staging antes do prod.
  4. Garantir `acme.json` com permissão 600 (documentar no deploy).
  5. Avaliar Traefik Docker Proxy (socket proxy read-only) em vez de montar o sock direto.

---

## 4. Achados ALTOS

### H1 — `AuditService` existe mas nunca é chamado (zero auditoria real)
**Arquivos:** `backend/.../audit/AuditService.java`, `AuditLog.java`, `AuditLogRepository.java`, `V1__init_schema.sql:343-364` (tabela `audit_logs` + índices)

- `grep AuditService` mostra **zero injeções** fora da própria classe. Nenhum login, pagamento, troca de plano, exclusão ou alteração de senha gera log de auditoria. A tabela existe e está vazia.
- O serviço tem `@Async` importado mas **sem `@EnableAsync`** na aplicação e sem `@Async` nos métodos → mesmo se chamado, seria síncrono.
- **Correção:** injetar `AuditService` em `AuthService` (login sucesso/falha, registro, troca de senha), `AssinaturaService` (criada/ativada/cancelada), `MercadoPagoWebhookService` (pagamento confirmado/falhou), `OrdemServicoService` (criada/encerrada/excluída), `FinanceiroService` (transação criada/estornada), `AdminController`. Adicionar `@EnableAsync` + executor com fila, ou usar Spring Events. Criar endpoint admin `GET /api/admin/audit-logs` com paginação. Definir retenção (ex.: 1 ano) e job de purga.

### H2 — `GlobalExceptionHandler` vaza detalhes internos em produção
**Arquivo:** `backend/.../config/GlobalExceptionHandler.java:handleRuntime`

- `handleRuntime` retorna `detail: ex.getMessage()` e `type: ex.getClass().getSimpleName()` **sempre**, inclusive em prod. Mensagens de exceção podem conter SQL, nomes de tabelas, caminhos de arquivo e stack fragments → info disclosure para atacante.
- `handleGeneric` já faz o certo (só expõe em dev), mas `handleRuntime` anula a proteção.
- **Correção:** remover `detail`/`type` em prod (ou condicionar a `activeProfile.contains("dev")` como no `handleGeneric`). Logar detalhe apenas no servidor. Padronizar corpo de erro: `{error, code, timestamp, path}` sem detalhe interno.

### H3 — Sem headers de segurança em nenhuma camada
**Arquivos:** `SecurityConfig.java` (sem `headers()`), `nginx/nginx.conf` (só `Cache-Control`), `traefik/traefik.yml`, `landing/next.config.mjs` (sem `headers()`)

- Nenhuma camada define `Strict-Transport-Security`, `Content-Security-Policy`, `X-Frame-Options`/`frame-ancestors`, `X-Content-Type-Options: nosniff`, `Referrer-Policy`, `Permissions-Policy`.
- Flutter Web sem CSP fica vulnerável a XSS via qualquer injeção; sem `nosniff`, upload de logo (C3) é ainda mais perigoso; sem HSTS, downgrade SSL é possível no primeiro acesso.
- **Correção:** adicionar headers no Spring (`SecurityConfig.headers()`), no Nginx (`add_header` global) e no Next (`next.config.mjs headers()`). CSP do Flutter Web precisa permitir `self` + API URL + `unsafe-inline` apenas se necessário (Flutter injeta scripts inline — testar com `report-only` primeiro).

### H4 — Rate limiting existe mas está mal configurado para produção
**Arquivos:** `RateLimitFilter.java`, `InMemoryRateLimiter.java`, `RedisRateLimiter.java`, `application.yml`, `docker-compose.prod.yml`

- `rate-limit.mode` **não está definido em nenhum YAML nem compose** → sempre cai no default `memory`. O `RedisRateLimiter` nunca ativa e **não há serviço Redis no compose** → em deploy multi-instância (ex.: Cloudflare com `max_instances: 3`), cada instância conta separado → limite efetivo 3×.
- `getClientIP()` confia cegamente em `X-Forwarded-For` sem validar proxy confiável → atacante faz spoof do header e **bypassa o rate limit** (cada request com IP falso = contador novo).
- Sem rate limit por usuário autenticado (só por IP) → um usuário autenticado pode fazer 60 req/min de qualquer IP; sem rate limit em endpoints caros (relatórios PDF/Excel, chat IA).
- **Correção:** definir `rate-limit.mode=redis` + adicionar Redis ao compose (ou documentar instância única); validar `X-Forwarded-For` apenas quando atrás de proxy confiável (Traefik/Nginx) e usar `X-Real-IP` do proxy; adicionar limites por usuário e por endpoint caro; adicionar `Retry-After` no 429.

### H5 — Sem paginação em nenhum endpoint de listagem
**Arquivos:** `OrdemServicoController`, `StockController`, `FinanceiroController`, `PagamentoController`, `RelatorioController`, `AdminController` (`findAll()`), `PlanoService` (`findAll()` + filter em memória)

- Todos os `GET` de lista retornam **o dataset inteiro**. Com 10k OS ou 100k transações, isso estoura memória, lentidão e timeout no Flutter (que renderiza tudo de uma vez). `AdminController.getDashboardData()` carrega **todos os usuários** em memória para contar.
- **Correção:** `Pageable` (`page`, `size`, `sort`) em todos os lists, retornar `Page<T>` com `totalElements`. Frontend com scroll infinito. `count()` em vez de `findAll().size()`. Limitar `size` máximo (ex.: 100).

### H6 — Sem backup, sem monitoramento, sem alertas (infra cega)
**Arquivos:** `docker-compose.prod.yml`, `vps-setup.sh`, `scripts/vps-deploy-completo.sh`, `application.yml` (actuator)

- Postgres só tem volume `postgres_data` — **nenhum `pg_dump`, WAL archiving, PITR, retenção ou teste de restore**. Perda do VPS = perda total dos dados.
- Actuator expõe `health,info,metrics`, mas **ninguém consome**: sem Prometheus/Grafana, sem Sentry, sem Uptime Kuma, sem alertas de disco/memória/certificado. `logback` em prod grava em arquivo local sem rotação agregada (30 dias/1GB no container — some no restart).
- Sem `docker-compose` de dev (só prod + traefik) → dev depende de Postgres local manual.
- **Correção:** cron `pg_dump` diário + retenção 30 dias + upload offsite (rclone para S3/Backblaze) + teste mensal de restore; Prometheus + Grafana ou Uptime Kuma + Sentry (backend + frontend); alertas para health, disco >80%, certificado <30 dias; logs para Loki/CloudWatch ou pelo menos `docker logs` com rotação; `docker-compose.yml` de dev.

### H7 — Sem CI/CD, sem testes relevantes, sem scan de dependências
**Arquivos:** `backend/src/test` (3 arquivos, 226 linhas, só webhook MP), `frontend/test` (inexistente), `landing` (0 testes), `.github/workflows` (inexistente)

- Cobertura efetiva ~0% fora do webhook. Nenhum teste de auth, OS, estoque, financeiro, multi-tenancy, validação. Nenhum teste de frontend (widget/service). Nenhum pipeline: sem build automático, sem testes, sem SAST (CodeQL), sem scan de dependências (Dependabot), sem gate de cobertura.
- Spring Boot 3.2.5 e Next 14.2.5 têm CVEs conhecidos corrigidos em versões posteriores — sem Dependabot, ninguém avisa.
- **Correção:** GitHub Actions com `mvn test`, `flutter analyze/test`, `next build/lint`; CodeQL + Dependabot (Maven + pub + npm); testes prioritários: auth (login/register/rate limit), multi-tenancy (IDOR), webhook (já existe — expandir), OS (transição de status, baixa de estoque), financeiro (fluxo de caixa). Gate: build falha se testes falharem.

### H8 — JWT sem refresh, sem revogação, com query no banco a cada request
**Arquivos:** `JwtUtil.java`, `JwtAuthFilter.java`, `AuthService.java`, `frontend/lib/services/auth_service.dart` (token em `SharedPreferences`)

- Expiração 24h sem refresh token → usuário fica 24h logado sem reautenticar; sem blacklist/revogação → logout no backend não invalida token (só limpa no frontend); sem `jti` → impossível revogar um token específico.
- `JwtAuthFilter` faz `usuarioRepository.findByEmail()` **a cada request** → gargalo sob carga (N requests = N queries). Role vem do token, não do banco → se admin rebaixa um usuário, o token antigo mantém o privilégio até expirar.
- Frontend guarda JWT em `SharedPreferences` (plaintext; no Web = `localStorage`) → qualquer XSS rouba a sessão. Sem detecção de uso anômalo.
- **Correção (curto prazo):** cache de usuário no filtro (Caffeine 1–5 min, invalidar em mudança); validar `role` do banco (ou reduzir expiração para 1–2h); adicionar `jti` + tabela de tokens revogados (ou Redis blacklist) para logout real. **(Médio prazo):** refresh token com rotação + access token curto (15 min); considerar cookie `httpOnly` para Web (exige mudança no Flutter — avaliar).

### H9 — `application-dev.yml` com segredos hardcoded + risco de perfil errado em prod
**Arquivos:** `application-dev.yml` (`DB_PASSWORD:3782`, `JWT_SECRET:osmech-dev-secret...`), `application.yml` (`ddl-auto: update` default), `DataSeeder.java`

- Se `SPRING_PROFILES_ACTIVE` não for `prod` no VPS (ex.: esquecer a variável), o app sobe com senha `3782`, JWT fraco conhecido e `ddl-auto=update` (Hibernate altera schema em prod). O compose define `SPRING_PROFILES_ACTIVE=prod`, mas `deploy.sh` e scripts manuais podem divergir.
- `DataSeeder` roda em qualquer perfil exceto `prod` e **atualiza planos existentes** (`atualizarPlanoSeNecessario`) → drift entre dev e prod.
- **Correção:** remover defaults hardcoded (exigir env sempre); `ddl-auto` default `validate` (não `update`); fail-fast se perfil prod sem `JWT_SECRET`/`DB_PASSWORD` (já existe para JWT — estender para DB/MP); `DataSeeder` só com perfil `dev` explícito.

---

## 5. Achados MÉDIOS

### M1 — `SecurityConfig.anyRequest().permitAll()` como fallback perigoso
`SecurityConfig.java` termina com `.anyRequest().permitAll()`. Qualquer rota nova esquecida fica pública por padrão (fail-open). **Correção:** `.anyRequest().authenticated()` e liberar explicitamente apenas o que é público. Auditar rotas: `/uploads/logos/**` público é intencional (logo pública), mas considerar assinar URL ou restringir a imagens.

### M2 — `OsWhatsAppController` não verifica plano nem consentimento
`OsWhatsAppController.enviarReciboWhatsApp` não checa `whatsappConsentimento`, não checa `plano.whatsappHabilitado` (FREE/PRO não têm WhatsApp), lança `IllegalArgumentException` para acesso negado (vira 400, não 403) e usa field injection. **Correção:** verificar consentimento + plano, retornar 403 via `AccessDeniedException`, usar construtor injection, auditar envio.

### M3 — Concorrência sem proteção em financeiro/estoque
`FluxoCaixa` sem `@Version`, `FinanceiroService` sem isolamento explícito → dois `criarTransacao` simultâneos podem ler o mesmo saldo e gravar saldo errado. `StockItem` tem `@Lock(PESSIMISTIC_WRITE)` em um método, mas `darBaixaOS` precisa garantir lock em todos os itens. **Correção:** `@Version` em `FluxoCaixa`/`StockItem` + retry otimista, ou `PESSIMISTIC_WRITE` consistente; teste de concorrência.

### M4 — Validação de DTOs incompleta
`StatusUpdateRequest.status` sem `@Pattern`; `OrdemServicoRequest.status` sem validação; `TransacaoRequest.tipo` sem `@Pattern(ENTRADA|SAIDA)`; `PagamentoRequest.tipo/metodoPagamento` sem enum; `UserProfileRequest` sem validação de CNPJ/CEP/UF. **Correção:** enums ou `@Pattern` em todos os campos de status/tipo/método; validar CNPJ/CPF da oficina com dígito verificador (hoje só remove non-digits).

### M5 — `RelatorioController.getUsuarioId` pode retornar `null`
Se `auth == null`, retorna `null` e o service chama `findByUsuarioId(null)` → pode retornar vazio ou, dependendo do Spring Data, erro. Não é IDOR explorável hoje (rota exige auth), mas é frágil. **Correção:** lançar 401 se `auth == null`; nunca aceitar `usuarioId` null.

### M6 — `TODO.md` aberto: `DevNoopMailConfiguration` / `JavaMailSender`
`EmailService` já tem `@Autowired(required=false)`, mas o bean `noopMailSender` (`new JavaMailSenderImpl()` sem host) ainda existe e o TODO indica `MessagingException` no startup. Bean redundante que pode quebrar o contexto. **Correção:** remover `DevNoopMailConfiguration` (o `required=false` já resolve) ou usar `@ConditionalOnProperty(notification.email.enabled=true)` no sender real. Fechar o TODO com teste de startup sem SMTP.

### M7 — `V10` + `ADMIN_EMAIL`/`ADMIN_INITIAL_PASSWORD` mortos
O compose mapeia `ADMIN_EMAIL`/`ADMIN_INITIAL_PASSWORD`, mas **nenhum código lê essas variáveis** (grep retorna zero). O seed real é a migração `V10`. **Correção:** implementar `AdminInitializer` (`CommandLineRunner` em prod) que cria admin a partir das env vars apenas se não existir, e remover `V10` de novas instalações.

### M8 — Frontend: `API_URL` fallback para `http://127.0.0.1:8081`
`ApiConfig.baseUrl` retorna `http://127.0.0.1:8081` se `--dart-define` não for passado. Build de prod sem o define tenta falar com o localhost do usuário → quebra + mixed content. **Correção:** falhar explicitamente em release sem `API_URL`, ou default para `https://www.osmech.com.br`; documentar no CI (build com define obrigatório).

### M9 — Landing Next sem headers e sem validação de versão
`next.config.mjs` sem `headers()` (sem HSTS/CSP/nosniff), Next 14.2.5 desatualizado (CVEs corrigidos em 14.2.x+). Sem `output: standalone` para Docker enxuto. **Correção:** adicionar headers, atualizar Next, avaliar `standalone`.

### M10 — Cloudflare backend sem hardening documentado
`cloudflare-backend/src/index.ts` passa segredos via `envVars` (ok), mas sem rate limit/WAF rules, sem `sleepAfter` justificado (cold start 30m), sem healthcheck além de `pingEndpoint`. `wrangler.jsonc` com `max_instances: 3` sem Redis → rate limit inconsistente (ver H4). **Correção:** documentar WAF/rate limit na Cloudflare, alinhar rate limit (Redis ou instância única), testar cold start.

### M11 — Vault configurado mas não usado em prod
`application-vault.yml` + `spring-cloud-starter-vault-config` existem, mas prod usa `.env.prod` via compose. Vault dev com token `dev-root-token` hardcoded. **Correção:** decidir: ou usa Vault em prod (com TLS + AppRole) ou remove a dependência para reduzir superfície. Nunca commitar token.

### M12 — Repositório com lixo versionado
`backend/backend-start.out/.err`, `Microsoft/Windows/PowerShell/ModuleAnalysisCache` (raiz + backend), `UsuarioRepository.java.tmp` estão trackeados. **Correção:** `git rm --cached`, adicionar ao `.gitignore`, considerar `git filter-repo` se os logs contiverem dados sensíveis (verificar `backend-start.out`).

---

## 6. Achados BAIXOS (higiene)

- **B1 — `Usuario.role/plano` como `String`:** sem enum, typo silencioso. Usar enums `Role`/`PlanoCodigo` com `@Enumerated(STRING)`.
- **B2 — Sem `@EnableCaching`:** `PlanoService.listarAtivos()` faz `findAll()` + filter em memória. Adicionar `findByAtivoTrue()` + cache.
- **B3 — `ChatService` sem limite de custo:** IA (Gemini/OpenAI) sem quota por usuário/plano → abuso de custo. Adicionar limite diário por plano + log de uso.
- **B4 — `RelatorioService` carrega tudo em memória:** relatórios sem paginação/streaming; PDF/Excel gerados em `ByteArrayOutputStream` sem limite de período → OOM com período longo. Limitar período (ex.: 90 dias) e paginar.
- **B5 — `logback` prod sem MDC/correlação:** sem `requestId`, difícil rastrear. Adicionar MDC com `X-Request-Id` e incluir no log.
- **B6 — `SECURITY.md` é template genérico:** sem política real (versões suportadas, contato, SLA). Escrever política real.
- **B7 — `deploy.sh` com URL hardcoded:** `flutter build ... --dart-define=API_URL=https://seudominio.com.br` placeholder. Parametrizar.
- **B8 — `vps-setup.sh` com `chmod 644` em `privkey.pem`:** chave privada legível por todos. Usar 600. Também instala Flutter no VPS (build lento) — preferir build em CI e só copiar artefato.

---

## 7. O que ainda falta implementar (funcionalidades)

| # | Funcionalidade | Estado atual | O que falta |
|---|---|---|---|
| F1 | Verificação de e-mail | Telas + endpoints existem, service lança exceção | Implementar fluxo completo (C1) |
| F2 | Recuperação de senha | Telas + endpoints existem, service lança exceção | Implementar fluxo completo (C1) |
| F3 | Auditoria | Entidade + tabela + serviço prontos, **nunca chamados** | Ligar em todos os eventos sensíveis (H1) |
| F4 | Paginação | Zero endpoints paginados | `Pageable` em todos os lists (H5) |
| F5 | Refresh token / revogação | Só access token 24h | Refresh com rotação + blacklist (H8) |
| F6 | 2FA / MFA | Inexistente | TOTP ou e-mail OTP para admin e contas sensíveis |
| F7 | Backup / restore | Inexistente | `pg_dump` + offsite + teste (H6) |
| F8 | Monitoramento / alertas | Só actuator sem consumidor | Prometheus/Grafana ou Uptime + Sentry (H6) |
| F9 | CI/CD | Inexistente | GitHub Actions + CodeQL + Dependabot (H7) |
| F10 | Testes | 3 arquivos (webhook) | Auth, IDOR, OS, financeiro, frontend (H7) |
| F11 | Headers de segurança | Zero | Spring + Nginx + Next (H3) |
| F12 | Job de expiração de assinatura | `PAST_DUE` nunca transiciona para suspenso | `@Scheduled` diário: `PAST_DUE` > carência → suspender/downgrade + e-mail |
| F13 | LGPD | Sem exportação/exclusão, sem consentimento granular | Endpoints de exportação, anonimização, retenção, DPO/contato |
| F14 | Notificação de login suspeito | Inexistente | E-mail em login de IP/país novo + rate limit por conta |
| F15 | Quota de IA por plano | Chat sem limite | Limite diário por plano + bloqueio suave |
| F16 | Validação de upload | Inexistente | Whitelist + magic bytes + resize (C3) |
| F17 | `AdminInitializer` via env | Variáveis no compose, sem código | Implementar e remover `V10` (M7) |
| F18 | `docker-compose.yml` dev | Só prod + traefik | Compose dev com Postgres/Redis/Vault |

---

## 8. Roadmap sugerido (ordem de execução)

### P0 — Antes do próximo deploy público (1–2 semanas)
1. Rotacionar todas as chaves expostas no relatório (C2) + remover valores do arquivo.
2. Implementar verificação de e-mail + recuperação de senha (C1) ou **desabilitar as telas/endpoints** até implementar (não deixar 500 em prod).
3. Validar upload de logo (C3).
4. Proteger/desabilitar Traefik dashboard + e-mail real do Let's Encrypt (C4).
5. Remover `detail/type` do `GlobalExceptionHandler` em prod (H2).
6. Adicionar headers de segurança (H3).
7. Remover lixo versionado + `git rm --cached` (M12) e verificar `backend-start.out` por vazamento.
8. Backup diário do Postgres + teste de restore (H6 — mínimo viável).

### P1 — Endurecimento (2–4 semanas)
9. Ligar `AuditService` em todos os eventos + endpoint admin (H1).
10. Paginação em todos os lists (H5).
11. Rate limit: Redis + `X-Forwarded-For` confiável + limites por usuário/endpoint (H4).
12. JWT: cache no filtro + `jti`/revogação + expiração menor (H8).
13. CI/CD + CodeQL + Dependabot + testes de auth/IDOR/OS (H7).
14. `anyRequest().authenticated()` (M1), WhatsApp plano/consentimento (M2), `@Version` financeiro (M3), DTO patterns (M4).
15. Remover defaults hardcoded + `ddl-auto` validate default (H9).
16. Monitoramento mínimo: Uptime + Sentry + alerta de certificado/disco (H6).

### P2 — Evolução (1–3 meses)
17. Refresh token com rotação, 2FA, política de senha forte, lockout por conta (F5/F6/F14).
18. Job de expiração de assinatura + proration + e-mails de cobrança (F12).
19. LGPD: exportação, anonimização, retenção (F13).
20. Quota de IA por plano, relatórios com streaming/limite de período (B3/B4).
21. Vault em prod ou remoção da dependência (M11); Cloudflare WAF (M10); Landing headers + Next atualizado (M9).
22. `docker-compose` dev, `AdminInitializer`, fechar `TODO.md` do mail (M6/M7/F17/F18).

---

## 9. Checklist rápido de verificação (antes de publicar)

- [ ] `JWT_SECRET`, `DB_PASSWORD`, `MERCADOPAGO_*`, `AI_*` rotacionados e fora do Git
- [ ] `forgot-password` / `reset-password` / `verify-email` funcionam ponta a ponta (ou telas removidas)
- [ ] Upload de logo rejeita HTML/SVG/EXE e aceita JPG/PNG/WebP
- [ ] Traefik dashboard desabilitado ou com Basic Auth; `acme.json` 600
- [ ] Headers presentes: `curl -I https://...` mostra HSTS, CSP, nosniff, frame-ancestors
- [ ] `curl /api/actuator/metrics` sem auth retorna 401; `/health` retorna UP
- [ ] Rate limit: 6 logins seguidos do mesmo IP retornam 429
- [ ] Webhook sem assinatura retorna 401 em prod
- [ ] Backup de ontem existe e restore foi testado
- [ ] `mvn test` + `flutter analyze` verdes no CI
- [ ] Nenhum `detail` de exceção em resposta de erro em prod
- [ ] `audit_logs` tem registros de login/pagamento após uso real

---

## 10. Observação sobre relatórios anteriores

`AUDIT_REPORT.md` (jun/2025) listou 47 achados, muitos já corrigidos (JWT fallback removido do `application.yml`, rate limiting implementado, `RestTemplate` centralizado, downgrade de plano no cancelamento, baixa de estoque via `darBaixaOS` chamado em `salvarItens`). Este relatório foca no que **permanece** em 04/12/2026. Recomendação: arquivar os relatórios antigos em `docs/audits/` e manter este como referência viva, atualizando a cada release.

---

*Auditoria realizada por leitura estática do código (sem testes dinâmicos, sem pentest, sem acesso à VPS). Recomenda-se pentest externo e revisão de logs reais antes do lançamento público.*

---

## 11. Correções aplicadas em 04/12/2026 (P0)

| Achado | Correção | Arquivos |
|---|---|---|
| C1 — Auth quebrada | Entidade `Usuario` com os 4 campos da V7; `register` salva hash do token, envia e-mail e retorna JWT+plano; `verifyEmail`/`forgotPassword` (anti-enumeração)/`resetPassword` (expiração 1h, hash SHA-256) implementados; login bloqueia inativo; rotas `/reset-password`, `/verify-email`, `/forgot-password` no Flutter com deep link `/app/` | `Usuario.java`, `UsuarioRepository.java`, `AuthService.java`, `main.dart`, `EmailService.java` |
| C2 — Segredos expostos | Valores removidos do `SECURITY_VULNERABILITY_REPORT.md` + aviso de rotação obrigatória | `SECURITY_VULNERABILITY_REPORT.md` |
| C3 — Upload sem validação | Whitelist JPG/PNG (WebP removido: ImageIO padrão não suporta), magic bytes, 2MB, resize 512px, extensão forçada, deleção da antiga; `UploadController` com whitelist + `nosniff` + CSP sandbox | `UserService.java`, `UploadController.java` |
| C4 — Traefik exposto | Dashboard desabilitado (`false`) no compose e no `traefik.yml` | `docker-compose.traefik.yml`, `traefik/traefik.yml` |
| H2 — Erro vaza detalhe | `handleRuntime` só expõe `detail/type` em dev | `GlobalExceptionHandler.java` |
| H3 — Sem headers | Spring (CSP/HSTS/frame/referrer/permissions), Nginx (headers + `server_tokens off` + rate limit 10r/s) e Next (`headers()`) | `SecurityConfig.java`, `nginx/nginx.conf`, `landing/next.config.mjs` |
| M1 — `anyRequest permitAll` | Alterado para `authenticated()` (fail-closed) | `SecurityConfig.java` |
| M6 — TODO mail | Bean noop removido; `TODO.md` fechado | `DevNoopMailConfiguration.java`, `TODO.md` |
| M12 — Lixo versionado | Removidos `Microsoft/`, `backend-start.*`, `*.tmp`; `.gitignore` atualizado (+ `acme.json`) | `.gitignore` + deleções |
| H6 (parcial) — Backup | Script `pg_dump` + retenção 30 dias + verificação gzip + upload offsite opcional | `scripts/backup-postgres.sh` |
| B8 — `privkey` 644 | `fullchain` 644 / `privkey` 600 | `vps-setup.sh`, `scripts/vps-deploy-completo.sh` |

**Pendente (P1/P2):** rotação manual das chaves (C2 — ação externa), refresh/revogação JWT (H8), Redis rate limit em prod (H4), monitoramento completo (H6), job de expiração de assinatura (F12), LGPD formal (F13), quota IA já aplicada. Ver §12 para o restante do P1 aplicado.

**Atenção:** `EmailService` agora usa `https://www.osmech.com.br/app` por padrão. Em produção, defina `APP_FRONTEND_URL=https://www.osmech.com.br/app` (ou o domínio correto do app) para os links de e-mail funcionarem.

---

## 12. Correções aplicadas em 04/12/2026 (P1 — enduramento)

| Achado | Correção | Arquivos |
|---|---|---|
| H1 — `AuditService` morto | `@EnableAsync`; `AsyncConfig.auditExecutor` (pool 2–5, fila 100, `CallerRunsPolicy`); `AuditService` reescrito com `@Async` + `REQUIRES_NEW` nos **métodos de conveniência** (entradas externas — evita auto-invocação que contorna o proxy), helpers `registrar`/`registrarComIp` sem annotation; purga mensal de logs >365 dias; `AuditController` `/admin/audit-logs` com `@PreAuthorize(ADMIN)` e listagens paginadas por usuário/entidade/ação. Integrado em auth, assinatura, pagamento, OS, financeiro, webhook MP e senha | `AsyncConfig.java`, `OsmechApplication.java`, `AuditService.java`, `AuditLogRepository.java`, `AuditController.java` + 7 serviços |
| H5 — Sem paginação | `Pageable` em repositórios e serviços; controllers retornam `Page<...>` (`@PageableDefault(size=20)`, tamanho máx. 200 em audit). Frontend ajustado para aceitar `List` (legado) ou `Page.content` | OS, estoque, financeiro, pagamentos, mecânicos (backend) + `os/stock/finance/payment/mecanico_service.dart` |
| M2 — WhatsApp sem verificação | `OsWhatsAppController` verifica consentimento do cliente (`whatsappConsentimento`) e plano (`whatsappHabilitado`), retorna 400/403 com mensagem clara; acesso negado vira `AccessDeniedException` (403) | `OsWhatsAppController.java` |
| M3 — Concorrência | `@Version` (optimistic locking) em `FluxoCaixa` e `StockItem`; migration `V11` | `FluxoCaixa.java`, `StockItem.java`, `V11__add_version_columns.sql` |
| M4 — DTOs sem validação | `@Pattern` em `status` (OS), `tipo` (transação, pagamento), `metodoPagamento` | `StatusUpdateRequest.java`, `OrdemServicoRequest.java`, `TransacaoRequest.java`, `PagamentoRequest.java` |
| M7 — Admin sem paginação | `AdminController.dashboard` retorna `Page` (ordenado por `criadoEm`, size máx. 100) + meta page/totalPages | `AdminController.java` |
| H9 — `ddl-auto`/dev | `ddl-auto` default `validate` (não `update`); `application-dev.yml` sem default de senha de banco | `application.yml`, `application-dev.yml` |
| B3 — IA sem quota | Quota configurable `ai.quota.mensagens-por-dia` (default 30); contagem por `role=assistant` no dia; `ChatRepository.countByUsuarioIdAndRoleAndCriadoEmAfter` | `ChatService.java`, `ChatRepository.java` |
| H7 — Sem CI | Workflow `.github/workflows/ci.yml`: build+test backend (Java 21/Maven), `flutter analyze`+`test`, `next lint` | `.github/workflows/ci.yml` |
| B7 — `SECURITY.md` template | Política real: canais de reporte, prazos de resposta, checklist de rotação de segredos, controles implementados | `SECURITY.md` |

**P1 ainda pendente (por decisão/ambiente):** Redis rate limit em prod (H4), refresh/revogação JWT (H8), monitoramento completo + alertas (H6), job de expiração de assinatura (F12), documento formal de LGPD (F13).

**Atenção (P1):** nova migration `V11__add_version_columns.sql` cria as colunas `version` em `fluxo_caixa` e `stock_items` — aplique o `flyway migrate` na máquina do usuário. Compilação/testes ainda não executados no sandbox (sem Java/Maven); rodar `mvn clean verify` antes do deploy.
