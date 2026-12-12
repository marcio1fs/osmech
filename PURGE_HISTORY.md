# Purga do histórico do Git — OSMECH

> **Leia a §1 antes de qualquer comando.** Purga de histórico é uma operação
> destrutiva e irreversível do ponto de vista dos SHAs: todo commit a partir do
> primeiro segredo trocado muda de hash, e todos os clones/branches/PRs passam a
> divergir. Ela **não** substitui a rotação de credenciais.

Ferramentas deste repositório:

- `scripts/prepare-history-purge.sh` — faz clone espelho, backup, relatório,
  reescrita e verificação. **Nunca dá push.**
- `scripts/ci/gitleaks-to-replacements.py` — converte o relatório JSON do
  gitleaks em `replacements.txt` (valores nunca vão para o terminal) e confere
  blob por blob se sobrou algo.
- CI: job `Secrets (histórico — informativo)` — continua vermelho enquanto o
  histórico tiver segredo; deve ficar verde no fim deste processo.

---

## 1. O que a purga resolve — e o que não resolve

| Resolve | **Não** resolve |
|---------|-----------------|
| Tira o valor dos blobs/commits do repositório | Chaves já copiadas: forks, clones, caches do GitHub, backups, imagens Docker antigas |
| Faz o gitleaks/GitGuardian do repositório ficarem verdes | `refs/pull/*` (só o GitHub Support remove) |
| Evita que alguém "reaproveite" uma chave velha no futuro | Acesso de quem já leu o repositório enquanto ele era público |

**Ordem obrigatória: rotacionar primeiro, purgar depois.** Se você purgar antes
de rotacionar, os segredos continuam válidos em qualquer cache externo.

---

## 2. Inventário conhecido (sem valores)

Duas fontes, ambas importantes:

**(a) O que o gitleaks encontra no histórico completo** (job `Secrets (histórico)`
do CI, `fetch-depth: 0`, execução de 10/12/2026 no PR #9):

| Arquivo (versão antiga) | Regra | Observação |
|-------------------------|-------|------------|
| `SECURITY_VULNERABILITY_REPORT.md` (commit `c866f2f`) | `generic-api-key` | duas linhas com **valores reais** que o próprio relatório da auditoria citou antes de serem redigidos |
| `.env.prod.example` (commit `3383901`) | `generic-api-key` | falso positivo: `JWT_SECRET=` vazio; corrigido depois, mas ficou no commit |

Nenhum achado em arquivo `.env` — o `.env` de produção **não** está no histórico
deste repositório (o que existe são valores citados em documentação). Ainda
assim, rotacione tudo que já foi usado nesses ambientes.

**(b) O que o gitleaks *não* pega** (senhas curtas/óbvias) e está no histórico:

| Onde | O que era | Situação no código atual |
|------|-----------|--------------------------|
| `check_logo.py` | Senha do **root do VPS** (SSH) e o IP do servidor | **Removido**: lê `OSMECH_VPS_HOST`/`OSMECH_VPS_USER`/`OSMECH_VPS_KEY`/`OSMECH_VPS_PASSWORD` do ambiente e recusa host key desconhecida por padrão |
| `test_mp_pos_pagamento.ps1` | Senha do usuário admin usado no teste de POS | **Removido**: exige `OSMECH_TEST_PASSWORD` e aborta se estiver vazio |
| `test_api.ps1` | A mesma senha do admin, no corpo do login | **Removido**: lê `OSMECH_TEST_EMAIL`/`OSMECH_TEST_PASSWORD` e aborta se faltar |
| `scripts/vault/seed-vault.ps1`, `devops/vault/docker-compose.vault.yml` | `dev-root-token` (token padrão do Vault **em modo dev**) | Mantido de propósito; token de desenvolvimento, sem acesso a produção. Já na allowlist do `.gitleaks.toml` |

> Esses itens estão em **todos** os commits anteriores a esta correção. A senha
> do root do VPS é o achado mais grave: trate-a como comprometida e troque-a
> **antes** de tudo. A senha dos scripts de teste é a mesma nos dois arquivos.
> Como o gitleaks não as detecta, elas entram na purga por `--extra` (§5) e não
> aparecem automaticamente no `replacements.txt`.

## 3. Pré-requisitos

- [ ] Chaves rotacionadas e em produção (veja `ROTATION_GUIDE.md`), incluindo:
  - [ ] senha do **root do VPS** trocada e login por **chave SSH** habilitado
        (`PasswordAuthentication no` no `sshd_config`), portas/firewall revisados;
  - [ ] token e webhook secret do Mercado Pago;
  - [ ] SMTP, IA, backup offsite;
  - [ ] JWT, senha do Postgres e senha do admin (`scripts/rotate-secrets.sh`);
  - [ ] tokens/chaves de deploy do GitHub revogados.
- [ ] Permissão de **admin** no repositório (para mexer em branch protection).
- [ ] Janela combinada; **nenhum PR/branch aberto** e ninguém trabalhando no
      repositório durante a operação.
- [ ] `git`, `python3` e `git-filter-repo` instalados
      (`pipx install git-filter-repo`) e `gitleaks` (v8.19+).
- [ ] Faça isso na sua máquina ou no VPS — **não** no clone raso desta sessão.
- [ ] Tenha em mãos os valores exatos de §2(b) (senha do root e do admin de
      teste): eles vão em `--extra`, porque o gitleaks não os detecta.

---

## 4. Backup e descoberta

```bash
mkdir -p ~/osmech-purge && cd ~/osmech-purge

# 1. cópia espelho + bundle (rollback do §9)
git clone --mirror git@github.com:marcio1fs/osmech.git repo-original.git
cd repo-original.git
git bundle create ../osmech-pre-purge.bundle --all
sha256sum ../osmech-pre-purge.bundle > ../osmech-pre-purge.bundle.sha256
cd ..

# 2. relatório completo (SEM --redact: precisamos dos valores para remover)
gitleaks git --source repo-original.git \
  --report-format json --report-path gitleaks-full.json --verbose || true
chmod 600 gitleaks-full.json
```

Leia o relatório **sem imprimir valores**:

```bash
python3 - <<'PY'
import json
for f in json.load(open('gitleaks-full.json')):
    print(f"{f['RuleID']:<24} {f['File']:<45} linha {f.get('StartLine','?'):<5} commit {f['Commit'][:7]}")
PY
```

O que olhar:

- `check_logo.py` e `test_mp_pos_pagamento.ps1` devem aparecer;
- qualquer outro arquivo/regra que você não reconheça — investigue **antes** de
  reescrever;
- achados em `node_modules/`, `build/`, `.next/` (se algum dia foram
  commitados) podem ser ignorados na substituição (ruído).

O gitleaks **não pega** senhas curtas e óbvias (ex.: a senha do admin de teste e
a do root do VPS). Para essas, use `--extra` no script da §5 (uma vez por valor)
ou acrescente linhas `literal:` no arquivo de substituições. Confira o inventário
da §2(b) antes de rodar.

---

## 5. Preparar a reescrita (sem publicar)

O script faz clone espelho novo, backup, gera `replacements.txt`, roda o
`git-filter-repo`, confere e re-escaneia:

```bash
cd /caminho/para/osmech
bash scripts/prepare-history-purge.sh \
  --repo git@github.com:marcio1fs/osmech.git \
  --workdir ~/osmech-purge/trabalho \
  --report ~/osmech-purge/gitleaks-full.json \
  --extra 'SENHA_CURTA_DO_ADMIN_DE_TESTE' \
  --extra 'SENHA_DO_ROOT_DO_VPS'
```

Saída esperada (resumo):

```text
== 4/6 arquivo de substituições ==
arquivo de substituições: .../replacements.txt (N literais, permissão 600)
valores incluídos (mascarados): A***(40 caracteres), s***(10 caracteres), ...
== 5/6 reescrevendo o histórico do clone espelho ==
== 6/6 verificação ==
OK: nenhum dos N segredos do relatório permanece no repositório
gitleaks: histórico reescrito está limpo
```

Se a verificação falhar, **pare**: ajuste o relatório/`--extra` e repita em um
`--workdir` novo. Nada foi publicado ainda.

Arquivos sensíveis gerados no `--workdir` (todos 600): `replacements.txt`,
`gitleaks-full.json` e `pre-purge.bundle`. Apague com `shred -u` no fim.

### Se precisar fazer à mão

```bash
cd trabalho/repo.git
git filter-repo --force --replace-text ../replacements.txt
git remote add origin git@github.com:marcio1fs/osmech.git   # o filter-repo remove o remote
```

O formato de `replacements.txt` é uma linha por segredo:

```text
literal:VALOR_EXATO==>***REMOVIDO***
```

---

## 6. Publicar (force-push)

1. GitHub → **Settings → Branches** → na regra da `main`:
   - desmarque **Require a pull request before merging** (temporariamente);
   - permita force push (ou remova a regra por alguns minutos).
2. Publique:

```bash
cd ~/osmech-purge/trabalho/repo.git

git push --force origin 'refs/heads/*:refs/heads/*'
git push --force origin 'refs/tags/*:refs/tags/*'   # se existirem tags
```

3. Reative a proteção da `main` imediatamente (PR obrigatório, sem force push,
   checks obrigatórios).

4. Confira no GitHub que a `main` está no commit novo e que o `git log` do
   remoto não tem mais o commit antigo:

```bash
git ls-remote origin | head
```

---

## 7. Limpar resquícios

| Resquício | Comando / ação |
|-----------|----------------|
| `refs/pull/*` (commits de PRs antigos) | Abra ticket em <https://support.github.com> pedindo remoção de *cached views* e *unreachable objects* que contenham os dados sensíveis, citando o repositório e os SHAs antigos |
| Caches do Actions | `gh cache delete --all` |
| Runs/artefatos antigos | `gh run list --limit 200` e `gh run delete <id>` |
| Forks | Não são reescritos. Se houver fork público, o segredo continua lá: peça remoção ou recrie o fork |
| Imagens Docker com `.env` embutido | Apague a tag no registry e reconstrua |
| Clones locais (sua máquina, VPS, CI self-hosted) | **Re-clone** (`git clone` novo); `git pull` não remove objetos antigos |
| Backups do repositório | Os que você mesmo criou (inclusive o bundle do §4) continuam com os segredos — guarde cifrado ou destrua |

---

## 8. Validar

- [ ] `gitleaks` local no clone novo: sem achados (`gitleaks git --redact`).
- [ ] CI do `main` verde — o job `Secrets (histórico)` deve passar.
- [ ] Painel do **GitGuardian**: re-scan sem achados (se ainda apontar, é
      `refs/pull` → Support).
- [ ] Deploy do `main` reescrito no VPS: `bash scripts/vps-deploy-completo.sh`
      ou `docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build`.
- [ ] `bash scripts/smoke-test.sh` e login real no app.
- [ ] `PRODUCTION_READINESS.md` §8: remover a linha "Histórico do Git com chaves
      antigas" dos riscos aceitos.

---

## 9. Rollback

O bundle do §4 é a única forma de voltar atrás:

```bash
cd ~/osmech-purge
git clone --mirror osmech-pre-purge.bundle repo-restaurado.git
cd repo-restaurado.git
git remote add origin git@github.com:marcio1fs/osmech.git
git push --force --mirror origin
```

Isso **reintroduz os segredos** no repositório. Só faça se a reescrita tiver
quebrado algo que você não consegue corrigir de outra forma — e rotacione
novamente depois.

---

## 10. Efeitos colaterais esperados

- Todos os SHAs a partir do primeiro segredo mudam: links de commits em issues,
  PRs antigos e comentários param de resolver.
- PRs abertos precisam ser **recriados** (a base antiga não existe mais); branches
  de trabalho precisam ser rebaseadas ou clonadas de novo.
- Sessões de agente/branches automáticas criadas antes da purga ficam órfãs —
  finalize-as antes de começar.
- O `git filter-repo` também reescreve a mensagem de commits e o conteúdo de
  arquivos de documentação que citavam o valor (isso é desejado).

---

## 11. Se você decidir não purgar agora

Alternativa legítima, mas pior:

- manter o repositório **privado**;
- rotação completa já feita;
- registrar em `PRODUCTION_READINESS.md` §8 como risco aceito.

Custo: o job `Secrets (histórico)` e o GitGuardian ficam vermelhos para sempre,
o que treina a equipe a ignorar alerta de segredo — exatamente o comportamento
que a auditoria de 04/12 apontou como causa raiz.
