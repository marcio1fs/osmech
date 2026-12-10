#!/usr/bin/env python3
"""Diagnóstico de uploads/logo no VPS.

Credenciais **nunca** ficam no código. Configure por ambiente:

    export OSMECH_VPS_HOST=203.0.113.10          # obrigatório
    export OSMECH_VPS_USER=root                  # opcional (padrão: root)
    export OSMECH_VPS_KEY=~/.ssh/id_ed25519      # preferível (chave SSH)
    export OSMECH_VPS_PASSWORD=...               # alternativa à chave
    export OSMECH_VPS_INSECURE_HOST_KEY=1        # só em rede confiável: aceita
                                                 # host key desconhecida

Uso:
    OSMECH_VPS_HOST=... python3 check_logo.py
"""

import os
import sys
from pathlib import Path

import paramiko


def main() -> int:
    host = os.environ.get("OSMECH_VPS_HOST", "").strip()
    user = os.environ.get("OSMECH_VPS_USER", "root").strip()
    password = os.environ.get("OSMECH_VPS_PASSWORD") or None
    key_path = Path(os.environ.get("OSMECH_VPS_KEY", "~/.ssh/id_ed25519")).expanduser()
    insecure = os.environ.get("OSMECH_VPS_INSECURE_HOST_KEY") == "1"

    if not host:
        print("erro: defina OSMECH_VPS_HOST (ex.: export OSMECH_VPS_HOST=203.0.113.10)", file=sys.stderr)
        return 2
    if password is None and not key_path.exists():
        print(
            f"erro: sem OSMECH_VPS_PASSWORD e sem chave em {key_path}. "
            "Use chave SSH ou defina OSMECH_VPS_PASSWORD.",
            file=sys.stderr,
        )
        return 2

    ssh = paramiko.SSHClient()
    ssh.load_system_host_keys()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy() if insecure else paramiko.RejectPolicy())

    try:
        connect_kwargs = {"hostname": host, "username": user, "timeout": 10}
        if password is not None:
            connect_kwargs["password"] = password
        else:
            connect_kwargs["key_filename"] = str(key_path)
        ssh.connect(**connect_kwargs)

        checks = [
            ("/var/www/osmech.com.br directory",
             "ls -la /var/www/osmech.com.br/ | grep -i 'logo\\|upload\\|assets'"),
            ("Found logos/uploads",
             "find /app/uploads -name '*.png' -o -name '*.jpg' -o -name '*.webp' 2>/dev/null | head -20"),
            ("Nginx errors on uploads/logo",
             "docker exec osmech-nginx tail -100 /var/log/nginx/error.log | grep -i 'uploads\\|logo' || echo 'No errors found'"),
            ("Backend auth/uploads errors",
             "docker logs osmech-backend 2>&1 | tail -50 | grep -i '401\\|unauthorized\\|uploads' || echo 'No auth errors found'"),
        ]

        for title, command in checks:
            _, stdout, _ = ssh.exec_command(command)
            print(f"\n=== {title} ===")
            print(stdout.read().decode(errors="replace"))

        ssh.close()
        print("\n✅ Connection successful!")
        return 0
    except Exception as exc:  # noqa: BLE001 - script de diagnóstico
        print(f"❌ Connection failed: {exc}")
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
