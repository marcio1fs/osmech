# Guia de Rotação de Chaves — OSMECH

> **Contexto (C2 da auditoria 2026-12-04):** segredos reais foram expostos em um
> relatório versionado (`SECURITY_VULNERABILITY_REPORT.md`), e o histórico do Git
> ainda contém os valores originais. Mesmo após a remoção dos valores do arquivo
> (substituídos por `[REDACTED — ROTACIONAR]`), **todas as chaves expostas
> devem ser rotacionadas** — o histórico do Git é público/comprometido.

## 0. Prioridade e ordem

Rotacione na seguinte ordem, invalidando tokens/sessões no caminho:

1. **JWT_SECRET** → invalida todos os tokens em vigor (exige relogin).
2. **MERCADOPAGO_ACCESS_TOKEN / PUBLIC_KEY** → payment keys.
3. **MERCADOPAGO_WEBHOOK_SECRET** → evita falsificação de webhooks.
4. **DB_PASSWORD** → credenciais do banco.
5. **AI_OPENAI_API_KEY** → chave de IA.
6. **Senha do admin** (hash exposto na V10) → via `AdminInitializer`.

## 1. JWT_SECRET

O segredo atual foi exposto. Gere um novo com pelo menos 256 bits (32 bytes):

```bash
openssl rand -base64 64
```

> **Atalho seguro:** `sudo bash scripts/rotate-secrets.sh` rotaciona
> JWT_SECRET, a senha do Postgres e a senha do admin de uma vez, recria o
> backend e valida o health (com backup automático do `.env.prod`).

Atualize em `.env.prod` (e no Vault, se usar):

```bash
JWT_SECRET=<novo valor de 64 bytes>
```

**Impacto:** todos os tokens JWT existentes ficam inválidos. Usuários precisam
fazer login novamente. O `JwtUtil` valida que o secret tem ≥32 bytes no startup
e falha se estiver ausente/curto (fail-safe).

**Revogação por usuário:** além do secret global, cada JWT carrega `tv`
(token_version). Trocar ou redefinir a senha incrementa a versão no banco e
invalida na hora as sessões antigas daquele usuário (V13).

## 2. Mercado Pago

Acesse o [Painel do Mercado Pago](https://www.mercadopago.com.br/mlb/account) →
**Credenciais**:

- **Access Token (APP_USR-...)**: clique em "Regenerar" ou crie uma nova
  credencial de produção.
- **Public Key (APP_USR-...)**: atualize o valor público correspondente.
- **Webhook Secret**: redefina o segredo de assinatura do webhook.

Atualize no `.env.prod`:

```bash
MERCADOPAGO_ACCESS_TOKEN=<novo>
MERCADOPAGO_PUBLIC_KEY=<novo>
MERCADOPAGO_WEBHOOK_SECRET=<novo>
```

**Verificação:** após a rotação, faça um teste de assinatura (checkout) e
confirme que o webhook assinado com o novo secret é validado (HMAC).

## 3. DB_PASSWORD

Altere a senha do usuário do banco no PostgreSQL:

```bash
sudo -u postgres psql
ALTER USER osmech WITH PASSWORD '<nova senha forte>';
```

Atualize `.env.prod`:

```bash
DB_PASSWORD=<nova senha>
```

**Verificação:** reinicie o backend e confirme que ele conecta no banco.

## 4. AI_OPENAI_API_KEY

No provedor de IA (Gemini/OpenAI), revogue a chave atual e crie uma nova.
Atualize:

```bash
AI_OPENAI_API_KEY=<nova chave>
```

## 5. Senha do admin (hash exposto na V10)

A migration `V10` tinha um hash bcrypt real da senha do admin versionado no
repositório. **Não confie mais nesse hash.** O repositório agora usa o
`AdminInitializer`, que define a senha do admin via variáveis de ambiente:

```bash
ADMIN_EMAIL=seu@email.com
ADMIN_INITIAL_PASSWORD=<senha forte>
```

O `AdminInitializer` cria o admin no primeiro boot e **não reescreve a senha a
cada restart**. A senha só é alterada quando:

- o usuário ainda não existe;
- o hash no banco é um placeholder (V10/V12);
- `ADMIN_FORCE_PASSWORD_RESET=true` (use uma vez, depois volte para `false`).

A migration `V14` remove o registro legado `marciofs426@gmail.com` **apenas**
se a senha dele ainda for o placeholder (nunca teve login utilizável).

## 6. Purga do histórico do Git (opcional, mas recomendado)

Os valores reais ainda existem no histórico do Git. Para remover permanentemente:

```bash
# 1. Clone fresco do repositório
git clone <url-do-repo> repo-limpo
cd repo-limpo

# 2. Purgue os valores do histórico (install: pip install git-filter-repo)
git filter-repo --replace-text <(echo "SENHA_REAL->REMOVIDO")

# 3. Force-push (coordene com a equipe — reescrita de histórico)
git push origin --force --all
git push origin --force --tags
```

> **Atenção:** a reescrita de histórico invalida links/commits anteriores e
> exige que todos façam `git pull --rebase`. Faça em um momento de baixa atividade.
> Se o repositório for público, considere notar a comunidade.

## 6.1 Depois de rotacionar

```bash
bash scripts/smoke-test.sh
bash scripts/test-restore.sh
```

## 7. Verificação final

Após a rotação, confirme:

- [ ] Backend reinicia sem erros de startup (`JwtUtil`, `MercadoPagoInitializer`).
- [ ] Login de um usuário comum funciona (novo JWT emitido).
- [ ] Webhook do Mercado Pago é validado (novo secret).
- [ ] Checkout/assinatura funciona (novas chaves de pagamento).
- [ ] Acesso ao banco funciona (nova senha).
- [ ] IA responde (nova chave).
- [ ] Admin loga com a senha definida via `AdminInitializer`.
- [ ] Nenhum dos valores antigos aparece em `grep -r <valor> .` (fora histórico).

## 8. Prevenção futura

- **Nunca versionar** `.env` com valores reais — use `.env.prod.example` como
  template e o Vault para segredos em produção.
- Configure `.gitignore` para `.env*` (exceto o `.example`).
- Evite hardcodear hashes/senhas em migrations — prefira seed via env
  (`AdminInitializer`).
- Use `git filter-repo` regularmente em sistemas críticos, ou gitie o
  repositório inicial para limpeza.
