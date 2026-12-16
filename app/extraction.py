"""Extraction par Claude, commune aux modules 2 et 3.

Le PDF est envoyé tel quel à Claude (bloc document) et la réponse est imposée par un
schéma JSON (structured outputs).
"""
import base64
import json
import re
from pathlib import Path
from typing import Callable

from .claude import bloc_pdf, demander_json

REGLES = (
    "Recopie les informations telles qu'elles sont imprimées dans le document. "
    "Dates au format JJ.MM.AAAA (ex. 07.12.2026). Montants et quantités en nombres "
    "décimaux, sans séparateur de milliers. Si une information est absente, mets null. "
    "N'invente rien."
)


def extraire(nom: str, pdf_bytes: bytes, instructions: str, schema: dict, client=None) -> dict:
    contenu = [bloc_pdf(base64.b64encode(pdf_bytes).decode()),
               {"type": "text", "text": f"{instructions} {REGLES}"}]
    return demander_json(contenu, schema, effort="medium", max_tokens=16000, client=client)


def date_suisse(valeur: str | None) -> str | None:
    """Ramène une date au format JJ.MM.AAAA (filet de sécurité si le modèle répond en ISO)."""
    if not valeur:
        return valeur
    v = valeur.strip()
    if m := re.fullmatch(r"(\d{4})-(\d{1,2})-(\d{1,2})", v):
        a, mo, j = m.groups()
        return f"{int(j):02d}.{int(mo):02d}.{a}"
    if m := re.fullmatch(r"(\d{1,2})[./](\d{1,2})[./](\d{4})", v):
        j, mo, a = m.groups()
        return f"{int(j):02d}.{int(mo):02d}.{a}"
    return v


def lire_dossier(dossier: Path, lire: Callable[[str, bytes], dict],
                 relire: bool = False) -> list[dict]:
    """Applique `lire` à chaque PDF du dossier et écrit <nom>.json à côté (sauf s'il existe)."""
    resultats = []
    for pdf in sorted(dossier.glob("*.pdf")) if dossier.exists() else []:
        sortie = pdf.with_suffix(".json")
        if sortie.exists() and not relire:
            resultats.append(json.loads(sortie.read_text(encoding="utf-8")))
            continue
        res = lire(pdf.name, pdf.read_bytes())
        sortie.write_text(json.dumps(res, ensure_ascii=False, indent=2), encoding="utf-8")
        resultats.append(res)
    return resultats
