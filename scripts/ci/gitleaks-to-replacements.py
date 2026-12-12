#!/usr/bin/env python3
"""Converte o relatório JSON do gitleaks em insumos para a purga do histórico.

Nunca imprime valores de segredo: no máximo regra, arquivo, commit e o
tamanho do valor. Serve para três coisas:

1. ``--summary``        -> publica cada achado como anotação do GitHub Actions
                           (``::warning file=...,line=...::``), sem valor.
2. ``--replacements``   -> grava o arquivo ``literal:SEGREDO==>***REMOVIDO***``
                           consumido por ``git filter-repo --replace-text``.
                           Exige relatório SEM ``--redact`` e cria o arquivo
                           com permissão 600.
3. ``--verify REPO``    -> confere, blob por blob, se algum segredo do
                           relatório ainda existe no repositório reescrito.
                           Sai com código 1 se sobrar qualquer um.

Exemplos:

    # no CI (relatório redigido) — só anotações:
    gitleaks git --redact --report-format json --report-path /tmp/h.json || true
    python3 scripts/ci/gitleaks-to-replacements.py --report /tmp/h.json --summary

    # no clone completo (relatório com valores) — gera e confere:
    gitleaks git --report-format json --report-path /tmp/full.json || true
    python3 scripts/ci/gitleaks-to-replacements.py --report /tmp/full.json \
        --replacements /tmp/replacements.txt
    python3 scripts/ci/gitleaks-to-replacements.py --report /tmp/full.json \
        --verify /tmp/osmech-purge/repo.git
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from pathlib import Path
from typing import Iterable

REDACTED = "REDACTED"
PLACEHOLDER_REPLACEMENT = "***REMOVIDO***"
MIN_SAFE_LENGTH = 8
CHUNK = 200


def warn(message: str) -> None:
    print(f"aviso: {message}", file=sys.stderr)


def fail(message: str) -> "NoReturn":  # type: ignore[name-defined]
    print(f"erro: {message}", file=sys.stderr)
    raise SystemExit(2)


def load_findings(report: Path) -> list[dict]:
    try:
        data = json.loads(report.read_text(encoding="utf-8"))
    except FileNotFoundError:
        fail(f"relatório não encontrado: {report}")
    except json.JSONDecodeError as exc:
        fail(f"relatório inválido ({exc})")
    if data is None:
        return []
    if isinstance(data, dict):  # algumas versões embrulham em {"findings": [...]}
        data = data.get("findings") or data.get("Findings") or []
    if not isinstance(data, list):
        fail("formato de relatório inesperado")
    return [item for item in data if isinstance(item, dict)]


def field(finding: dict, *names: str) -> str:
    for name in names:
        value = finding.get(name)
        if value not in (None, ""):
            return str(value)
    return ""


def unique_secrets(findings: Iterable[dict]) -> list[str]:
    seen: dict[str, None] = {}
    for finding in findings:
        secret = field(finding, "Secret", "secret")
        if not secret or secret == REDACTED:
            continue
        seen.setdefault(secret, None)
    return list(seen)


def mask(secret: str) -> str:
    if len(secret) <= 4:
        return "*" * len(secret)
    return f"{secret[0]}***({len(secret)} caracteres)"


# --------------------------------------------------------------------------
# leitura de blobs do repositório
# --------------------------------------------------------------------------
def _object_paths(repo: str) -> dict[str, set[str]]:
    listing = subprocess.run(
        ["git", "-C", repo, "rev-list", "--objects", "--all"],
        capture_output=True,
        text=True,
        check=True,
    ).stdout
    blobs: dict[str, set[str]] = {}
    for line in listing.splitlines():
        parts = line.split(" ", 1)
        if len(parts) != 2:
            continue
        sha, path = parts
        blobs.setdefault(sha, set()).add(path)
    return blobs


def _blob_contents(repo: str, shas: list[str]) -> Iterable[tuple[str, bytes]]:
    process = subprocess.run(
        ["git", "-C", repo, "cat-file", "--batch"],
        input=("\n".join(shas) + "\n").encode(),
        capture_output=True,
        check=True,
    )
    data = process.stdout
    offset = 0
    while offset < len(data):
        newline = data.index(b"\n", offset)
        header = data[offset:newline].decode("utf-8", "replace").split(" ")
        if len(header) < 3:
            break
        size = int(header[2])
        start = newline + 1
        yield header[0], data[start : start + size]
        offset = start + size + 1


def verify(repo: str, findings: list[dict], extras: list[str] | None = None) -> int:
    secrets = unique_secrets(findings)
    for extra in extras or []:
        if extra and extra not in secrets:
            secrets.append(extra)
    if not secrets:
        warn("relatório redigido ou vazio: nada para conferir")
        return 0
    blobs = _object_paths(repo)
    shas = list(blobs)
    needles = [(secret, secret.encode()) for secret in secrets]
    remaining: dict[str, set[str]] = {secret: set() for secret in secrets}

    for index in range(0, len(shas), CHUNK):
        for sha, content in _blob_contents(repo, shas[index : index + CHUNK]):
            for secret, needle in needles:
                if needle in content:
                    remaining[secret].update(blobs.get(sha, {"?"}))

    leftovers = {secret: paths for secret, paths in remaining.items() if paths}
    if not leftovers:
        print(f"OK: nenhum dos {len(secrets)} segredos do relatório permanece no repositório")
        return 0
    for secret, paths in leftovers.items():
        sample = ", ".join(sorted(paths)[:3])
        print(f"FALHA: {mask(secret)} ainda aparece em {len(paths)} arquivo(s) — ex.: {sample}")
    return 1


def write_replacements(report: Path, output: Path, extras: list[str], allow_short: bool) -> int:
    findings = load_findings(report)
    secrets = unique_secrets(findings)
    if not secrets and not extras:
        fail("relatório sem valores (foi gerado com --redact?) e nenhum --include informado")
    if secrets and field(findings[0], "Secret", "secret") == REDACTED:
        fail("relatório redigido: gere novamente sem --redact para poder substituir")

    unique: dict[str, None] = {}
    for secret in secrets + extras:
        if not secret:
            continue
        if len(secret) < MIN_SAFE_LENGTH and not allow_short:
            warn(f"ignorando valor curto ({mask(secret)}); use --allow-short se for intencional")
            continue
        if "==>" in secret or "\n" in secret:
            warn(f"ignorando valor com '==>' ou quebra de linha ({mask(secret)})")
            continue
        unique.setdefault(secret, None)

    if not unique:
        fail("nenhum valor elegível para substituição")

    lines = [f"literal:{secret}==>{PLACEHOLDER_REPLACEMENT}" for secret in unique]
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text("\n".join(lines) + "\n", encoding="utf-8")
    os.chmod(output, 0o600)
    print(f"arquivo de substituições: {output} ({len(lines)} literais, permissão 600)")
    print("valores incluídos (mascarados): " + ", ".join(mask(s) for s in unique))
    print("apague com 'shred -u' depois do uso: ele contém os segredos em claro")
    return 0


def summary(report: Path) -> int:
    findings = load_findings(report)
    if not findings:
        print("gitleaks: nenhum achado no histórico")
        return 0
    print(f"::warning title=gitleaks-histórico::{len(findings)} achado(s) — ver PURGE_HISTORY.md")
    for finding in findings[:30]:
        rule = field(finding, "RuleID", "ruleId", "rule")
        path = field(finding, "File", "file")
        line = field(finding, "StartLine", "startLine") or "1"
        commit = field(finding, "Commit", "commit")[:7]
        print(f"::warning file={path},line={line},title=gitleaks:{rule}::commit {commit}")
    if len(findings) > 30:
        print(f"::warning title=gitleaks-histórico::{len(findings) - 30} achado(s) omitido(s)")
    return 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--report", required=True, type=Path, help="relatório JSON do gitleaks")
    parser.add_argument("--summary", action="store_true", help="publica anotações (GitHub Actions)")
    parser.add_argument("--replacements", type=Path, help="grava o arquivo literal:...==>...")
    parser.add_argument("--verify", metavar="REPO", help="confere que os segredos sumiram do repo")
    parser.add_argument("--include", action="append", default=[], metavar="VALOR",
                        help="valor extra a remover (senha curta, ex.); pode repetir")
    parser.add_argument("--allow-short", action="store_true", help="permite valores < 8 caracteres")
    args = parser.parse_args(argv)

    if not (args.summary or args.replacements or args.verify):
        parser.error("escolha ao menos um modo: --summary, --replacements ou --verify")

    exit_code = 0
    if args.summary:
        exit_code |= summary(args.report)
    if args.replacements:
        exit_code |= write_replacements(args.report, args.replacements, args.include, args.allow_short)
    if args.verify:
        exit_code |= verify(args.verify, load_findings(args.report), args.include)
    return exit_code


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
