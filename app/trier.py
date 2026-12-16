"""Module 1 : Trier.

Pour chaque PDF, décider s'il s'agit d'une facture, d'une offre ou d'autre chose.
Technique : modèle de décision gpt-6-luna, API Decisions (POST /decisions),
question de type « choice ». En cas de doute, le document part « à trier à la main ».
Après le tri, chaque PDF est rangé dans un sous-dossier de documents/.
"""
import shutil
from dataclasses import dataclass, field, asdict
from pathlib import Path

import httpx

from . import config
from .pdf_texte import extraire_texte

A_TRIER = "à trier à la main"

INSTRUCTIONS = (
    "Tu reçois le texte d'un document arrivé dans la boîte de réception d'un hôtel. "
    "Indique de quel type de document il s'agit. Le document peut être en français, "
    "en allemand, en italien ou en anglais."
)

CHOIX = [
    {
        "value": "facture",
        "description": "Facture / Rechnung : demande de paiement pour des biens ou "
        "services déjà livrés, avec un numéro de facture, un total à payer et souvent "
        "un bulletin de paiement QR.",
    },
    {
        "value": "offre",
        "description": "Offre / devis / Angebot : proposition de prix pour un achat "
        "futur, avec une date de validité, que l'hôtel peut accepter ou refuser.",
    },
    {
        "value": "courrier",
        "description": "Tout autre courrier : invitation, lettre, information, "
        "publicité, rappel, etc. Un courrier qui mentionne seulement un montant "
        "sans le réclamer n'est pas une facture.",
    },
]


@dataclass
class ResultatTri:
    fichier: str
    categorie: str                 # facture | offre | courrier | à trier à la main
    choix_modele: str | None = None
    confiance: float | None = None
    probabilites: dict = field(default_factory=dict)
    motif: str = ""
    range_dans: str = ""

    def as_dict(self):
        return asdict(self)


def construire_requete(texte: str) -> dict:
    return {
        "model": config.DECISION_MODEL,
        "input": texte,
        "questions": [
            {
                "type": "choice",
                "name": "type_document",
                "instructions": INSTRUCTIONS,
                "choices": CHOIX,
            }
        ],
    }


def appeler_decisions(texte: str, client: httpx.Client | None = None) -> dict:
    if not config.OPENAI_API_KEY:
        raise RuntimeError("OPENAI_API_KEY manquante : renseignez-la dans le fichier .env")
    own = client is None
    client = client or httpx.Client(timeout=60)
    try:
        r = client.post(
            f"{config.OPENAI_BASE_URL}/decisions",
            headers={"Authorization": f"Bearer {config.OPENAI_API_KEY}"},
            json=construire_requete(texte),
        )
        r.raise_for_status()
        return r.json()
    finally:
        if own:
            client.close()


def interpreter(fichier: str, reponse: dict, seuil: float) -> ResultatTri:
    """Transforme la réponse de l'API en décision. Règle : en cas de doute → à trier à la main."""
    answers = reponse.get("answers") or []
    answer = next((a for a in answers if a.get("name") == "type_document"), None)
    if answer is None:
        return ResultatTri(fichier, A_TRIER, motif="réponse de l'API sans décision")
    if answer.get("type") == "refusal":
        return ResultatTri(fichier, A_TRIER, motif="le modèle a refusé de répondre")

    choix = answer.get("choice")
    confiance = answer.get("confidence")
    probas = {p["value"]: p["probability"] for p in answer.get("probabilities", [])}
    res = ResultatTri(fichier, A_TRIER, choix, confiance, probas)

    valeurs = {c["value"] for c in CHOIX}
    if choix not in valeurs:
        res.motif = f"choix inattendu : {choix!r}"
    elif confiance is None or confiance < seuil:
        res.motif = f"confiance {confiance} inférieure au seuil {seuil}"
    else:
        res.categorie = choix
        res.motif = "ok"
    return res


def trier_pdf(fichier: str, pdf_bytes: bytes, seuil: float | None = None,
              client: httpx.Client | None = None) -> ResultatTri:
    seuil = config.SEUIL_CONFIANCE if seuil is None else seuil
    try:
        texte = extraire_texte(pdf_bytes)
    except Exception as e:  # PDF illisible ou corrompu
        return ResultatTri(fichier, A_TRIER, motif=f"PDF illisible : {e}")
    if len(texte) < 30:
        return ResultatTri(fichier, A_TRIER, motif="pas de texte (PDF scanné ?)")
    try:
        reponse = appeler_decisions(texte, client)
    except Exception as e:
        return ResultatTri(fichier, A_TRIER, motif=f"erreur API : {e}")
    return interpreter(fichier, reponse, seuil)


# Sous-dossier de documents/ pour chaque catégorie
SOUS_DOSSIERS = {
    "facture": "factures",
    "offre": "offres",
    "courrier": "courrier",
    A_TRIER: "a_trier_a_la_main",
}


def chemin_libre(dossier: Path, nom: str) -> Path:
    """Évite d'écraser un fichier existant : facture.pdf → facture (2).pdf."""
    cible = dossier / nom
    n = 2
    while cible.exists():
        cible = dossier / f"{Path(nom).stem} ({n}){Path(nom).suffix}"
        n += 1
    return cible


def ranger(res: ResultatTri, racine: Path, pdf_bytes: bytes | None = None,
           source: Path | None = None) -> ResultatTri:
    """Range le PDF dans racine/<sous-dossier>. Déplace `source`, ou écrit `pdf_bytes`."""
    dossier = racine / SOUS_DOSSIERS[res.categorie]
    dossier.mkdir(parents=True, exist_ok=True)
    cible = chemin_libre(dossier, Path(res.fichier).name)
    if source is not None:
        shutil.move(str(source), cible)
    else:
        cible.write_bytes(pdf_bytes)
    res.range_dans = str(cible.relative_to(racine))
    return res


def trier_dossier(racine: Path, client: httpx.Client | None = None) -> list[ResultatTri]:
    """Trie les PDF posés à la racine de `racine` et les range dans ses sous-dossiers."""
    resultats = []
    for pdf in sorted(p for p in racine.iterdir() if p.is_file() and p.suffix.lower() == ".pdf"):
        res = trier_pdf(pdf.name, pdf.read_bytes(), client=client)
        resultats.append(ranger(res, racine, source=pdf))
    return resultats


if __name__ == "__main__":
    # usage : python -m app.trier documents   → trie et range les PDF du dossier
    import json, sys
    for r in trier_dossier(Path(sys.argv[1] if len(sys.argv) > 1 else config.DOSSIER_DOCUMENTS)):
        print(json.dumps(r.as_dict(), ensure_ascii=False))
