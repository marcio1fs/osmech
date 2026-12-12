# Deploy pelo GitHub (Actions → VPS Hostinger)

Sim, dá para publicar no VPS direto do GitHub. O workflow `deploy.yml` faz isso
**sem guardar segredo no código**: o runner entra por SSH com uma chave de
deploy, atualiza `/opt/osmech` para o commit escolhido e roda o mesmo
`scripts/vps-deploy-completo.sh` que você rodaria à mão.

```
Actions > Deploy (produção) > Run workflow
        │  (aprovação do environment "production")
        ▼
runner do GitHub  ──SSH──▶  VPS
                             ├─ git reset --hard <sha>
                             ├─ scripts/check-production-env.sh .env.prod
                             ├─ scripts/vps-deploy-completo.sh   (build + containers)
                             └─ health check (falha se o backend não subir)
        │
        └── smoke test público (https://www.osmech.com.br)
```

## O que o deploy **não** faz

- Não envia `.env.prod` nem segredo nenhum: eles continuam só no VPS.
- Não roda em `push`/`pull_request`: só `workflow_dispatch` (manual, auditável).
- Não roda `git clean`: `.env.prod`, `acme.json`, `nginx/ssl` e backups ficam
  intactos.
- Não faz rollback de banco: Flyway é *forward-only* (veja §6).

---

## 1. Preparar o VPS (uma vez, como root)

### 1.1 Usuário de deploy

```bash
adduser --disabled-password --gecos "" deploy
install -d -m 700 -o deploy -g deploy /home/deploy/.ssh
```

### 1.2 Chave SSH (gere no seu computador, não no VPS)

```bash
ssh-keygen -t ed25519 -C "github-actions-osmech" -f ~/.ssh/osmech_deploy -N ""
cat ~/.ssh/osmech_deploy.pub
```

Cole a saída no VPS:

```bash
echo "ssh-ed25519 AAAA... github-actions-osmech" >> /home/deploy/.ssh/authorized_keys
chmod 600 /home/deploy/.ssh/authorized_keys
chown -R deploy:deploy /home/deploy/.ssh
```

### 1.3 Sudo restrito ao comando do deploy

O deploy precisa de root (instala pacotes, escreve em `/var/www`, sobe
containers). Em vez de dar root livre, autorize **só** a execução do script:

```bash
cat > /etc/sudoers.d/osmech-deploy <<'EOF'
deploy ALL=(root) NOPASSWD: /usr/bin/bash -s -- *
EOF
chmod 440 /etc/sudoers.d/osmech-deploy
visudo -c
```

> Isso equivale a root **na prática** (o script roda como root e recebe stdin).
> Trate a chave como credencial de root: ambiente protegido, rotação periódica,
> `authorized_keys` com `restrict` e, se quiser, `from=` com os ranges do
> GitHub (eles mudam; teste antes).

### 1.4 Projeto e permissões

```bash
# o clone precisa ser do Git (não cópia por scp) e ficar em /opt/osmech
ls -d /opt/osmech/.git

# rode um deploy manual uma vez para garantir que tudo funciona
cd /opt/osmech && sudo bash scripts/vps-deploy-completo.sh
```

### 1.5 Host key (recomendado)

Evita MITM na primeira conexão. Guarde a saída num secret:

```bash
ssh-keyscan -H 148.230.79.103
```

---

## 2. Configurar o GitHub

### 2.1 Environment `production` (aprovação humana)

Settings → Environments → **New environment** → `production`:

- **Required reviewers**: você mesmo (ou quem aprova deploy);
- **Deployment branches and tags**: `main` (ou "Protected branches only");
- (opcional) **Wait timer** de 1–5 min.

O workflow já referencia `environment: production`; sem esse environment
configurado ele ainda funciona, mas **sem** aprovação.

### 2.2 Secrets (Settings → Secrets and variables → Actions)

| Tipo | Nome | Valor |
|------|------|-------|
| Secret | `VPS_HOST` | IP ou host do VPS (`148.230.79.103`) |
| Secret | `VPS_USER` | `deploy` |
| Secret | `VPS_SSH_KEY` | conteúdo de `~/.ssh/osmech_deploy` (**privada**) |
| Secret | `VPS_KNOWN_HOSTS` | saída do `ssh-keyscan -H` (recomendado) |
| Variable | `VPS_PROJECT_DIR` | `/opt/osmech` (opcional) |
| Variable | `SMOKE_BASE_URL` | `https://www.osmech.com.br` (opcional) |

Pelo CLI (prefira secrets **de environment**, que só o job aprovado vê):

```bash
gh secret set --env production VPS_HOST --body "148.230.79.103"
gh secret set --env production VPS_USER --body "deploy"
gh secret set --env production VPS_SSH_KEY < ~/.ssh/osmech_deploy
ssh-keyscan -H 148.230.79.103 | gh secret set --env production VPS_KNOWN_HOSTS
gh variable set --env production SMOKE_BASE_URL --body "https://www.osmech.com.br"
```

### 2.3 Proteger a `main`

Settings → Branches → regra para `main`: PR obrigatório, checks do `ci.yml`
obrigatórios, sem force push. Assim o deploy sempre publica algo que passou no
CI.

---

## 3. Rodar

Actions → **Deploy (produção)** → *Run workflow*:

- `ref`: `main` (ou uma tag/SHA específico);
- `run_smoke`: ligado.

Acompanhe os passos: *Resolver commit* → *Conferir secrets* → *Configurar SSH*
→ *Deploy remoto* (log do VPS aparece no runner) → *Smoke test*.

Se o backend não ficar `UP` em 150 s, o job falha e os últimos 60 logs do
container são impressos — o deploy não é considerado concluído.

---

## 4. Antes de rodar (checklist)

- [ ] `.env.prod` no VPS atualizado (o deploy **não** mexe nele).
- [ ] `bash scripts/check-production-env.sh /opt/osmech/.env.prod` passa no VPS.
- [ ] `VPS_SSH_KEY` é a chave **privada** (sem passphrase — o runner não digita).
- [ ] Espaço em disco (`df -h /`) e swap ≥ 2 GB (o build do Flutter é pesado).
- [ ] Você sabe qual commit está no ar (`ssh ... "cd /opt/osmech && git log -1"`).

---

## 5. Deploy manual (fallback)

Se o Actions estiver fora do ar:

```bash
ssh deploy@148.230.79.103
sudo bash -s -- "$(git -C /opt/osmech rev-parse origin/main)" /opt/osmech \
  < scripts/ci/remote-deploy.sh
```

ou, direto no VPS: `cd /opt/osmech && sudo bash scripts/vps-deploy-completo.sh`.

---

## 6. Rollback

**Código:** rode o workflow de novo com `ref` = SHA/tag anterior. O
`git reset --hard` volta o checkout e o build é refeito.

**Banco:** Flyway não faz *down*. Se a release nova aplicou migração
incompatível, restaure o dump (veja `PRODUCTION_READINESS.md` §11) e só então
volte o código — nunca rode código antigo contra schema novo sem conferir.

**Traefik/ACME:** intactos (o deploy não toca em `acme.json`, `nginx/ssl` nem no
stack `osmech-edge`).

---

## 7. Diagnóstico

```bash
# no VPS, somente leitura e sem imprimir segredo
bash scripts/vps-diagnose.sh            # ou: ... > diagnostico.txt
```

Mostra disco, memória, containers/reinícios, health local e público, erros
recentes de backend/nginx, validade do certificado, último backup + checksum,
cron, firewall e SSH (`PasswordAuthentication`/`PermitRootLogin`).

---

## 8. Segurança e manutenção

- A chave de deploy é **root-equivalent**: rotacione a cada 90 dias
  (`ssh-keygen` novo → troque `authorized_keys` → atualize o secret).
- Nunca cole `.env.prod`, token ou chave em issue/PR/chat. Para dúvida, use
  `vps-diagnose.sh`, que não imprime segredo.
- O workflow só existe em `workflow_dispatch`; não adicione `pull_request_target`
  nem `push` nele sem revisar.
- Mantenha `VPS_KNOWN_HOSTS` preenchido (sem ele o runner aceita host key
  desconhecida, com aviso no log).
- Se migrar para múltiplos servidores, troque o SSH por um runner self-hosted
  ou por imagens no GHCR (próximo passo natural: buildar backend/landing no
  runner e só `docker compose pull` no VPS).

---

## 9. Troubleshooting

| Sintoma | Causa provável | Correção |
|---------|----------------|----------|
| `sudo: a password is required` | falta o arquivo em `/etc/sudoers.d` ou comando diferente do autorizado | confira `visudo -c` e o comando exato |
| `Permission denied (publickey)` | chave errada/`authorized_keys` com permissão frouxa | `chmod 700 ~/.ssh`, `chmod 600 authorized_keys`, dono `deploy` |
| `Host key verification failed` | `VPS_KNOWN_HOSTS` desatualizado (VPS recriado) | rode `ssh-keyscan -H` de novo e atualize o secret |
| `dubious ownership` no git | `/opt/osmech` com dono diferente | já tratado no script (`safe.directory`); confira o dono |
| Build do Flutter morto por OOM | pouca RAM/swap | adicione swap (`fallocate -l 2G /swapfile`) |
| `smoke test` falha depois do deploy | backend ainda subindo ou CSP/nginx | veja o log do job e `vps-diagnose.sh` |
