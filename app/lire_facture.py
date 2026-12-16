"""Module 2 : Lire une facture.

1. D'abord le QR-facture : IBAN, montant, référence, lus par une librairie, sans IA.
2. Puis le reste par le modèle : fournisseur, date, numéro, montants HT, TVA et TTC.
   Technique : gpt-6-luna avec l'API Responses (POST /responses). Le PDF est envoyé tel
   quel (input_file) et la réponse est imposée par un schéma JSON (structured outputs).
Le résultat est enregistré à côté du PDF : documents/factures/<nom>.json
"""
import base64
import json
from datetime import datetime, timezone
from pathlib import Path

import httpx

from . import config
from .qr_facture import lire_qr

INSTRUCTIONS = (
    "Voici une facture reçue par un hôtel. Extrais les informations demandées, telles "
    "qu'elles sont imprimées dans le corps de la facture (pas dans le bulletin de paiement). "
    "Dates au format AAAA-MM-JJ. Montants en nombres décimaux, sans séparateur de milliers. "
    "Si une information est absente, mets null. N'invente rien."
)

SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "properties": {
        "fournisseur": {"type": "string", "description": "Raison sociale de l'émetteur"},
        "numero_facture": {"type": ["string", "null"]},
        "date_facture": {"type": ["string", "null"], "description": "AAAA-MM-JJ"},
        "echeance": {"type": ["string", "null"],
                     "description": "Condition ou date d'échéance telle qu'écrite"},
        "numero_tva": {"type": ["string", "null"], "description": "N° TVA / MWST-Nr. CHE-…"},
        "devise": {"type": ["string", "null"]},
        "montant_ht": {"type": ["number", "null"], "description": "Total hors TVA"},
        "taux_tva": {"type": ["number", "null"], "description": "Taux en %, ex. 8.1"},
        "montant_tva": {"type": ["number", "null"]},
        "montant_ttc": {"type": ["number", "null"], "description": "Total à payer TTC"},
    },
    "required": ["fournisseur", "numero_facture", "date_facture", "echeance", "numero_tva",
                 "devise", "montant_ht", "taux_tva", "montant_tva", "montant_ttc"],
}


def construire_requete(nom: str, pdf_bytes: bytes) -> dict:
    b64 = base64.b64encode(pdf_bytes).decode()
    return {
        "model": config.EXTRACTION_MODEL,
        "input": [{
            "role": "user",
            "content": [
                {"type": "input_file", "filename": nom,
                 "file_data": f"data:application/pdf;base64,{b64}"},
                {"type": "input_text", "text": INSTRUCTIONS},
            ],
        }],
        "text": {"format": {"type": "json_schema", "name": "facture",
                            "strict": True, "schema": SCHEMA}},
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


def extraire_avec_modele(nom: str, pdf_bytes: bytes, client: httpx.Client | None = None) -> dict:
    if not config.OPENAI_API_KEY:
        raise RuntimeError("OPENAI_API_KEY manquante : renseignez-la dans le fichier .env")
    own = client is None
    client = client or httpx.Client(timeout=120)
    try:
        r = client.post(f"{config.OPENAI_BASE_URL}/responses",
                        headers={"Authorization": f"Bearer {config.OPENAI_API_KEY}"},
                        json=construire_requete(nom, pdf_bytes))
        r.raise_for_status()
        return json.loads(texte_de_sortie(r.json()))
    finally:
        if own:
            client.close()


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
        resultat["extraction"] = extraire_avec_modele(nom, pdf_bytes, client)
    except Exception as e:
        resultat["erreurs"].append(f"extraction impossible : {e}")
    return resultat


def lire_dossier_factures(racine: Path, client: httpx.Client | None = None,
                          relire: bool = False) -> list[dict]:
    """Lit chaque PDF de racine/factures et écrit <nom>.json à côté (sauf s'il existe déjà)."""
    dossier = racine / "factures"
    resultats = []
    for pdf in sorted(dossier.glob("*.pdf")) if dossier.exists() else []:
        sortie = pdf.with_suffix(".json")
        if sortie.exists() and not relire:
            resultats.append(json.loads(sortie.read_text(encoding="utf-8")))
            continue
        res = lire_facture(pdf.name, pdf.read_bytes(), client)
        sortie.write_text(json.dumps(res, ensure_ascii=False, indent=2), encoding="utf-8")
        resultats.append(res)
    return resultats


if __name__ == "__main__":  # usage : python -m app.lire_facture documents [--relire]
    import sys
    racine = Path(next((a for a in sys.argv[1:] if not a.startswith("--")), config.DOSSIER_DOCUMENTS))
    for r in lire_dossier_factures(racine, relire="--relire" in sys.argv):
        print(json.dumps(r, ensure_ascii=False))
