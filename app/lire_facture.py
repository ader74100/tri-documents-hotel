"""Module 2 : Lire une facture.

1. D'abord le QR-facture : IBAN, montant, référence, lus par une librairie, sans IA.
2. Puis le reste par le modèle : fournisseur, date, numéro, montants HT, TVA et TTC
   (gpt-6-luna, API Responses, PDF en input_file, schéma JSON strict).
Le résultat est enregistré à côté du PDF : documents/factures/<nom>.json
"""
import json
from datetime import datetime, timezone
from pathlib import Path

import httpx

from . import config
from .extraction import date_suisse, extraire, lire_dossier
from .qr_facture import lire_qr

INSTRUCTIONS = (
    "Voici une facture reçue par un hôtel. Extrais les informations demandées depuis le "
    "corps de la facture (pas depuis le bulletin de paiement)."
)

SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "properties": {
        "fournisseur": {"type": "string", "description": "Raison sociale de l'émetteur"},
        "date": {"type": ["string", "null"], "description": "Date de la facture, JJ.MM.AAAA"},
        "numero": {"type": ["string", "null"], "description": "Numéro de la facture"},
        "montant_ht": {"type": ["number", "null"], "description": "Total hors TVA"},
        "montant_tva": {"type": ["number", "null"], "description": "Montant de la TVA"},
        "montant_ttc": {"type": ["number", "null"], "description": "Total à payer TTC"},
    },
    "required": ["fournisseur", "date", "numero", "montant_ht", "montant_tva", "montant_ttc"],
}


def lire_facture(nom: str, pdf_bytes: bytes, client: httpx.Client | None = None) -> dict:
    resultat = {"fichier": nom, "type": "facture",
                "lu_le": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                "qr": None, "extraction": None, "erreurs": []}
    try:
        qr = lire_qr(pdf_bytes)
        if qr:
            resultat["qr"] = qr.as_dict()
        else:
            resultat["erreurs"].append("QR-facture introuvable")
    except Exception as e:
        resultat["erreurs"].append(f"lecture du QR impossible : {e}")
    try:
        ext = extraire(nom, pdf_bytes, INSTRUCTIONS, SCHEMA, "facture", client)
        ext["date"] = date_suisse(ext.get("date"))
        resultat["extraction"] = ext
    except Exception as e:
        resultat["erreurs"].append(f"extraction impossible : {e}")
    return resultat


def lire_dossier_factures(racine: Path, client: httpx.Client | None = None,
                          relire: bool = False) -> list[dict]:
    return lire_dossier(racine / "factures", lambda n, b: lire_facture(n, b, client), relire)


if __name__ == "__main__":  # usage : python -m app.lire_facture documents [--relire]
    import sys
    racine = Path(next((a for a in sys.argv[1:] if not a.startswith("--")), config.DOSSIER_DOCUMENTS))
    for r in lire_dossier_factures(racine, relire="--relire" in sys.argv):
        print(json.dumps(r, ensure_ascii=False))
