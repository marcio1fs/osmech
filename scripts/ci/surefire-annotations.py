#!/usr/bin/env python3
"""Publica falhas do Surefire como anotações do GitHub Actions.

O log de um job não é acessível por todas as integrações; anotações são.
Uso: surefire-annotations.py <diretório-dos-relatórios>
"""
from __future__ import annotations

import glob
import os
import sys
import xml.etree.ElementTree as ET


def main() -> int:
    directory = sys.argv[1] if len(sys.argv) > 1 else "target/surefire-reports"
    found = 0
    for path in sorted(glob.glob(os.path.join(directory, "*.xml"))):
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError:
            continue
        for case in root.iter("testcase"):
            problem = case.find("failure")
            if problem is None:
                problem = case.find("error")
            if problem is None:
                continue
            message = problem.get("message") or problem.get("type") or "falhou"
            message = " ".join(message.split())[:350]
            name = f"{case.get('classname', '?')}.{case.get('name', '?')}"
            print(f"::error title={name}::{message}")
            found += 1
    print(f"::notice title=surefire::falhas reportadas: {found}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
