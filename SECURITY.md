# Política de Segurança — OSMECH

Esta documentação descreve a política de segurança, os controles implementados e
como reportar vulnerabilidades no projeto OSMECH.

## Versões Suportadas

| Versão | Suporte |
| ------- | ------- |
| main (mais recente) | :white_check_mark: |
| < versão anterior | :x: |

## Reporte de Vulnerabilidades

Para reportar uma vulnerabilidade de segurança, **não abra issue pública**.

Use um dos canais privados:

- E-mail de segurança: `seguridade@osmech.com.br`
- Ou, se habilitado no repositório: GitHub Security Advisories
  (**Security → Report a vulnerability**).

Inclua:

1. Descreva o problema e o impacto esperado.
2. Caminho completo (rota HTTP, parâmetros) para reprodução, se possível.
3. Contexto (versão do backend, plano, usuário).
4. Se houver, uma proposta de correção (opcional).

Nossa resposta:

- Agradecimento e confirmação de recebimento em até **48 horas**.
- Análise e classificação do impacto em até **5 dias úteis**.
- Prazo de correção: **crítica em até 7 dias**, alta em 30 dias, média/baixa conforme planejamento.
- Divulgação responsável: divulgamos após a correção e rotação de segredos afetados.

## Controles de Segurança Implementados

### Autenticação e Autorização
- JWT com `secret` obrigatório (≥ 32 bytes) configurado via variável de ambiente.
- Tokens expiram em 8h em produção; revogação imediata por usuário via
  `token_version` (claim `tv`) ao trocar/redefinir a senha.
- Refresh token com rotação está na roadmap (sessões longas exigem relogin).
- `anyRequest().authenticated()` + `@PreAuthorize("hasRole('ADMIN')")` em endpoints admin.
- Multi-tenancy: todas as queries filtradas por `usuarioId` do token (anti-IDOR).
- Login com hash SHA-256 de tentativas e mensagens anti-enumeração.
- Upload de logo restrito a JPG/PNG (magic bytes + 2 MB + redimensionamento).

### Transporte e Headers
- TLS via Traefik/Nginx em produção.
- Headers de segurança (HSTS, CSP, X-Content-Type-Options, X-Frame-Options,
  Referrer-Policy, Permissions-Policy) no Spring e no Nginx
  (`nginx/security-headers*.conf`). CSP separada para o app (estrita) e para a
  landing (necessita `'unsafe-inline'` pela hidratação do Next).

### Pagamentos
- Webhook do Mercado Pago com verificação HMAC + idempotência por `eventKey`.
- Preço de assinatura sempre revalidado contra o banco (anti-manipulação).
- Confirmação manual de assinatura bloqueada sem pagamento validado.

### Auditoria e Monitoramento
- `AuditService` assíncrono registrando login, registro, senha, e-mail, OS,
  transação, pagamento, assinatura e plano.
- Purga mensal de logs de auditoria com > 365 dias.
- Rate limiting na camada Nginx (10 r/s) e Spring.

### Infraestrutura
- Docker multi-stage não-root com healthchecks.
- Flyway em produção com `ddl-auto: validate`.
- `docker.sock` não exposto.
- Backup de PostgreSQL via script cron (`scripts/backup-postgres.sh`).
- CI com build + testes (backend Java, frontend Flutter, landing Next.js).

## Checklist de Rotação de Segredos

Se um segredo for exposto (commit, log, relatório versionado):

1. Rotacionar imediatamente no provedor (Vault, Mercado Pago, banco, JWT).
2. Remover o valor do repositório e do histórico (`git filter-repo`).
3. Forçar invalidação de tokens JWT se o secret foi comprometido.
4. Revisar logs de auditoria por acesso inusitado.
5. Reescrever relatórios com `[REDACTED — ROTACIONAR]`.

## Notas

- `docker.sock` e dashboard do Traefik não devem ser expostos publicamente.
- Em produção, segredos devem vir do Vault (`application-vault.yml`), não de `.env` no disco.
