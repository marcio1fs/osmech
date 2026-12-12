#!/usr/bin/env bash
# Prepara (NUNCA publica) a purga de segredos do histórico do Git.
#
# O que ele faz, em ordem:
#   1. clona o repositório em modo espelho (--mirror) num diretório de trabalho;
#   2. guarda um bundle completo + checksum (rollback);
#   3. roda o gitleaks no histórico completo (ou usa um relatório já existente);
#   4. gera o arquivo de substituição do git-filter-repo (sem imprimir valores);
#   5. reescreve o histórico do clone espelho;
#   6. confere que os segredos sumiram e re-escaneia.
#
# O force-push é MANUAL e está documentado em PURGE_HISTORY.md. Este script
# nunca fala com o remoto.
set -Eeuo pipefail

usage() {
  cat <<'EOF'
Uso: scripts/prepare-history-purge.sh --repo <url-ou-caminho> [opções]

  --repo URL|PATH   repositório a purgar (obrigatório; ex.: git@github.com:org/repo.git)
  --workdir DIR     diretório de trabalho (padrão: ~/osmech-purge-<timestamp>)
  --report ARQUIVO  usa um relatório JSON do gitleaks já gerado (sem --redact)
  --extra VALOR     valor extra a remover (senha curta que o gitleaks não pega); repetível
  --allow-short     permite remover valores com menos de 8 caracteres
  -h, --help        esta ajuda

Exemplo:
  gitleaks git --report-format json --report-path /tmp/full.json || true
  scripts/prepare-history-purge.sh --repo git@github.com:marcio1fs/osmech.git \
      --report /tmp/full.json --extra 'senha-curta-do-admin'
EOF
}

die() { printf 'erro: %s\n' "$*" >&2; exit 2; }
info() { printf '\n== %s ==\n' "$*"; }

REPO=""
WORKDIR=""
REPORT=""
ALLOW_SHORT=0
EXTRA_ARGS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --repo) REPO="${2:-}"; shift 2 ;;
    --workdir) WORKDIR="${2:-}"; shift 2 ;;
    --report) REPORT="${2:-}"; shift 2 ;;
    --extra) EXTRA_ARGS+=(--include "${2:-}"); shift 2 ;;
    --allow-short) ALLOW_SHORT=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) usage; die "opção desconhecida: $1" ;;
  esac
done

[[ -n "$REPO" ]] || { usage; die "--repo é obrigatório"; }
command -v git >/dev/null || die "git não encontrado"
command -v python3 >/dev/null || die "python3 não encontrado"

HELPER="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/ci/gitleaks-to-replacements.py"
[[ -f "$HELPER" ]] || die "helper não encontrado: $HELPER"

if command -v git-filter-repo >/dev/null 2>&1; then
  FILTER=(git-filter-repo)
elif python3 -c 'import git_filter_repo' >/dev/null 2>&1; then
  FILTER=(python3 -m git_filter_repo)
else
  die "instale o git-filter-repo (pipx install git-filter-repo) e tente de novo"
fi

[[ $ALLOW_SHORT -eq 1 ]] && EXTRA_ARGS+=(--allow-short)

TIMESTAMP="$(date +%Y%m%d-%H%M%S)"
WORKDIR="${WORKDIR:-$HOME/osmech-purge-$TIMESTAMP}"
mkdir -p "$WORKDIR"
chmod 700 "$WORKDIR"
MIRROR="$WORKDIR/repo.git"
BUNDLE="$WORKDIR/pre-purge.bundle"

info "1/6 clone espelho"
[[ -e "$MIRROR" ]] && die "$MIRROR já existe; use outro --workdir"
git clone --mirror "$REPO" "$MIRROR"

COMMITS="$(git -C "$MIRROR" rev-list --all --count)"
if [[ "$COMMITS" -lt 2 ]]; then
  die "o clone espelho tem $COMMITS commit(s); verifique a URL/permissão"
fi
printf 'commits no clone espelho: %s\n' "$COMMITS"

info "2/6 backup completo (rollback)"
git -C "$MIRROR" bundle create "$BUNDLE" --all
( cd "$WORKDIR" && sha256sum "$(basename "$BUNDLE")" > "$(basename "$BUNDLE").sha256" )
chmod 600 "$BUNDLE" "$BUNDLE.sha256"
printf 'bundle: %s\n' "$BUNDLE"

info "3/6 relatório de segredos"
if [[ -n "$REPORT" ]]; then
  [[ -f "$REPORT" ]] || die "relatório não encontrado: $REPORT"
  printf 'usando relatório existente: %s\n' "$REPORT"
else
  command -v gitleaks >/dev/null 2>&1 || \
    die "gitleaks não encontrado; instale ou passe --report <arquivo.json>"
  REPORT="$WORKDIR/gitleaks-full.json"
  # Sem --redact: precisamos do valor exato para substituir. O arquivo fica 600.
  gitleaks git --source "$MIRROR" --report-format json --report-path "$REPORT" \
    --no-banner --verbose || true
  chmod 600 "$REPORT" 2>/dev/null || true
  printf 'relatório: %s (contém valores em claro — apague depois)\n' "$REPORT"
fi

info "4/6 arquivo de substituições"
REPLACEMENTS="$WORKDIR/replacements.txt"
python3 "$HELPER" --report "$REPORT" --replacements "$REPLACEMENTS" "${EXTRA_ARGS[@]}"

info "5/6 reescrevendo o histórico do clone espelho"
( cd "$MIRROR" && "${FILTER[@]}" --force --replace-text "$REPLACEMENTS" )
# o git-filter-repo remove o remote; recolocamos para o push manual do runbook
git -C "$MIRROR" remote add origin "$REPO" 2>/dev/null || \
  git -C "$MIRROR" remote set-url origin "$REPO"
git -C "$MIRROR" reflog expire --expire=now --all
git -C "$MIRROR" gc --prune=now --quiet

info "6/6 verificação"
if ! python3 "$HELPER" --report "$REPORT" --verify "$MIRROR"; then
  die "ainda há segredos no clone reescrito; ajuste o relatório/--extra e repita"
fi

if command -v gitleaks >/dev/null 2>&1; then
  if gitleaks git --source "$MIRROR" --redact --no-banner --exit-code 1 >/dev/null 2>&1; then
    printf 'gitleaks: histórico reescrito está limpo\n'
  else
    printf 'ATENÇÃO: o gitleaks ainda encontra algo que não estava no relatório.\n'
    printf 'Rode manualmente para ver regra/arquivo:\n'
    printf '  gitleaks git --source %q --redact --verbose\n' "$MIRROR"
  fi
fi

cat <<EOF

Pronto. Nada foi publicado.

  clone reescrito : $MIRROR
  rollback        : git clone --mirror $BUNDLE repo-restaurado.git

Próximos passos (manuais — leia PURGE_HISTORY.md antes):
  1. permita force-push na branch protegida (Settings > Branches)
  2. cd "$MIRROR"
     git push --force origin 'refs/heads/*:refs/heads/*'
     git push --force origin 'refs/tags/*:refs/tags/*'   # se houver tags
  3. reative a proteção da main
  4. limpe caches/runs do Actions e abra ticket no GitHub Support para
     purgar refs/pull e objetos em cache
  5. todos precisam re-clonar (git clone novo, não git pull)
  6. apague os artefatos com segredo: shred -u "$REPLACEMENTS" "$BUNDLE" ${REPORT:+"$REPORT"}
EOF
