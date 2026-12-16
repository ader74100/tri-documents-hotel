"""Module 3 : Lire une offre.

Le fournisseur, la date, la validité, et chaque ligne : désignation, quantité, prix
(prix = montant de la ligne ; une reprise ou un rabais a un prix négatif),
et le total hors TVA imprimé, pour que le module 4 le compare à la somme des lignes.
Technique : gpt-6-luna, API Responses, PDF en input_file, schéma JSON strict.
Le résultat est enregistré à côté du PDF : documents/offres/<nom>.json
"""
import json
from datetime import datetime, timezone
from pathlib import Path

import httpx

from . import config
from .extraction import date_suisse, extraire, lire_dossier

INSTRUCTIONS = (
    "Voici une offre (devis) reçue par un hôtel. Extrais le fournisseur, la date de l'offre, "
    "sa date de validité, le total hors TVA imprimé, et chaque ligne du tableau des prix dans l'ordre (désignation, "
    "quantité, prix = montant total de la ligne, c'est-à-dire la colonne Montant). "
    "Une ligne de reprise ou de rabais a un prix négatif. "
    "N'ajoute pas les lignes de total, de TVA ou de sous-total."
)

SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "properties": {
        "fournisseur": {"type": "string", "description": "Raison sociale de l'émetteur"},
        "date": {"type": ["string", "null"], "description": "Date de l'offre, JJ.MM.AAAA"},
        "validite": {"type": ["string", "null"],
                     "description": "Date jusqu'à laquelle l'offre est valable, JJ.MM.AAAA"},
        "total_ht": {"type": ["number", "null"],
                     "description": "Total hors TVA de l'offre, tel qu'imprimé"},
        "lignes": {
            "type": "array",
            "items": {
                "type": "object",
                "additionalProperties": False,
                "properties": {
                    "designation": {"type": "string"},
                    "quantite": {"type": ["number", "null"]},
                    "prix": {"type": ["number", "null"],
                             "description": "Montant de la ligne (quantité × prix unitaire)"},
                },
                "required": ["designation", "quantite", "prix"],
            },
        },
    },
    "required": ["fournisseur", "date", "validite", "total_ht", "lignes"],
}


def lire_offre(nom: str, pdf_bytes: bytes, client: httpx.Client | None = None) -> dict:
    resultat = {"fichier": nom, "type": "offre",
                "lu_le": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                "extraction": None, "erreurs": []}
    try:
        ext = extraire(nom, pdf_bytes, INSTRUCTIONS, SCHEMA, "offre", client)
        ext["date"] = date_suisse(ext.get("date"))
        ext["validite"] = date_suisse(ext.get("validite"))
        resultat["extraction"] = ext
    except Exception as e:
        resultat["erreurs"].append(f"extraction impossible : {e}")
    return resultat


def lire_dossier_offres(racine: Path, client: httpx.Client | None = None,
                        relire: bool = False) -> list[dict]:
    return lire_dossier(racine / "offres", lambda n, b: lire_offre(n, b, client), relire)


if __name__ == "__main__":  # usage : python -m app.lire_offre documents [--relire]
    import sys
    racine = Path(next((a for a in sys.argv[1:] if not a.startswith("--")), config.DOSSIER_DOCUMENTS))
    for r in lire_dossier_offres(racine, relire="--relire" in sys.argv):
        print(json.dumps(r, ensure_ascii=False))
