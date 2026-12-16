"""Extraction par le modèle, commune aux modules 2 et 3.

Technique : gpt-6-luna avec l'API Responses (POST /responses). Le PDF est envoyé tel quel
(input_file) et la réponse est imposée par un schéma JSON (structured outputs).
"""
import base64
import json
import re
from pathlib import Path
from typing import Callable

import httpx

from . import config

REGLES = (
    "Recopie les informations telles qu'elles sont imprimées dans le document. "
    "Dates au format JJ.MM.AAAA (ex. 07.12.2026). Montants et quantités en nombres "
    "décimaux, sans séparateur de milliers. Si une information est absente, mets null. "
    "N'invente rien."
)


def construire_requete(nom: str, pdf_bytes: bytes, instructions: str,
                       schema: dict, nom_schema: str) -> dict:
    b64 = base64.b64encode(pdf_bytes).decode()
    return {
        "model": config.EXTRACTION_MODEL,
        "input": [{
            "role": "user",
            "content": [
                {"type": "input_file", "filename": nom,
                 "file_data": f"data:application/pdf;base64,{b64}"},
                {"type": "input_text", "text": f"{instructions} {REGLES}"},
            ],
        }],
        "text": {"format": {"type": "json_schema", "name": nom_schema,
                            "strict": True, "schema": schema}},
    }


def texte_de_sortie(reponse: dict) -> str:
    """Récupère le texte JSON produit par le modèle dans la réponse de l'API Responses."""
    for item in reponse.get("output", []):
        if item.get("type") != "message":
            continue
        for part in item.get("content", []):
            if part.get("type") == "refusal":
                raise ValueError(f"refus du modèle : {part.get('refusal')}")
            if part.get("type") == "output_text":
                return part["text"]
    raise ValueError("aucun texte dans la réponse du modèle")


def extraire(nom: str, pdf_bytes: bytes, instructions: str, schema: dict, nom_schema: str,
             client: httpx.Client | None = None) -> dict:
    if not config.OPENAI_API_KEY:
        raise RuntimeError("OPENAI_API_KEY manquante : renseignez-la dans le fichier .env")
    own = client is None
    client = client or httpx.Client(timeout=120)
    try:
        r = client.post(f"{config.OPENAI_BASE_URL}/responses",
                        headers={"Authorization": f"Bearer {config.OPENAI_API_KEY}"},
                        json=construire_requete(nom, pdf_bytes, instructions, schema, nom_schema))
        r.raise_for_status()
        return json.loads(texte_de_sortie(r.json()))
    finally:
        if own:
            client.close()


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
