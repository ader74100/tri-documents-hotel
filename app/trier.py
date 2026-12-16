"""Module 1 : Trier.

Pour chaque PDF, décider s'il s'agit d'une facture, d'une offre ou d'un courrier.
Technique : le texte du PDF est envoyé à Claude, qui répond par un choix imposé
(schéma JSON) et une confiance. En cas de doute, le document part « à trier à la main ».
Après le tri, chaque PDF est rangé dans un sous-dossier de documents/.
"""
import shutil
import time
from dataclasses import dataclass, asdict
from pathlib import Path

from . import config
from .claude import demander_json
from .pdf_texte import extraire_texte

A_TRIER = "à trier à la main"
CATEGORIES = ["facture", "offre", "courrier"]

INSTRUCTIONS = """Tu reçois le texte d'un document arrivé dans la boîte de réception d'un hôtel.
Le document peut être en français, en allemand, en italien ou en anglais.
Classe-le dans une seule catégorie :
- facture : demande de paiement (Facture, Rechnung, Fattura, Invoice) pour des biens ou services déjà livrés, avec un numéro de facture et un total à payer, souvent un bulletin de paiement QR.
- offre : proposition de prix (offre, devis, Angebot, Offerta, quote) pour un achat futur, avec une date de validité.
- courrier : tout le reste (invitation, lettre, information, publicité, rappel...). Un courrier qui mentionne un montant sans le réclamer n'est pas une facture.
- incertain : si tu ne peux pas trancher.
Donne aussi ta confiance entre 0 et 1, et une raison courte en français.

Texte du document :
"""

SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "properties": {
        "categorie": {"type": "string", "enum": CATEGORIES + ["incertain"]},
        "confiance": {"type": "number", "description": "Entre 0 et 1"},
        "raison": {"type": "string", "description": "Une phrase courte"},
    },
    "required": ["categorie", "confiance", "raison"],
}


@dataclass
class ResultatTri:
    fichier: str
    categorie: str                 # facture | offre | courrier | à trier à la main
    choix_modele: str | None = None
    confiance: float | None = None
    raison: str = ""
    motif: str = ""
    range_dans: str = ""

    def as_dict(self):
        return asdict(self)


def interpreter(fichier: str, reponse: dict, seuil: float) -> ResultatTri:
    """Transforme la réponse de Claude en décision. Règle : en cas de doute → à trier à la main."""
    choix = reponse.get("categorie")
    confiance = reponse.get("confiance")
    res = ResultatTri(fichier, A_TRIER, choix, confiance, reponse.get("raison", ""))
    if choix not in CATEGORIES:
        res.motif = "Claude n'a pas pu trancher" if choix == "incertain" else f"choix inattendu : {choix!r}"
    elif not isinstance(confiance, (int, float)) or confiance < seuil:
        res.motif = f"confiance {confiance} inférieure au seuil {seuil}"
    else:
        res.categorie = choix
        res.motif = "ok"
    return res


def trier_pdf(fichier: str, pdf_bytes: bytes, seuil: float | None = None, client=None) -> ResultatTri:
    seuil = config.SEUIL_CONFIANCE if seuil is None else seuil
    try:
        texte = extraire_texte(pdf_bytes)
    except Exception as e:  # PDF illisible ou corrompu
        return ResultatTri(fichier, A_TRIER, motif=f"PDF illisible : {e}")
    if len(texte) < 30:
        return ResultatTri(fichier, A_TRIER, motif="pas de texte (PDF scanné ?)")
    try:
        reponse = demander_json([{"type": "text", "text": INSTRUCTIONS + texte}], SCHEMA,
                                effort="low", max_tokens=4096, client=client)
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


def deplacer(source: Path, cible: Path, essais: int = 5) -> None:
    """Déplace un fichier de façon tolérante (dossiers synchronisés OneDrive, volumes Docker).

    Sous Windows, un dossier OneDrive partagé avec Docker peut faire échouer le renommage
    alors que le fichier a bien été copié. On réessaie, puis on accepte le résultat si la
    copie est complète ; la source restante est supprimée si possible.
    """
    for essai in range(essais):
        try:
            shutil.move(str(source), cible)
            return
        except FileNotFoundError:
            if cible.exists():          # le déplacement a eu lieu malgré l'erreur
                return
            raise
        except OSError:
            if essai == essais - 1:
                raise
            time.sleep(0.2 * (essai + 1))
    if cible.exists() and source.exists():
        source.unlink(missing_ok=True)


def ranger(res: ResultatTri, racine: Path, pdf_bytes: bytes | None = None,
           source: Path | None = None) -> ResultatTri:
    """Range le PDF dans racine/<sous-dossier>. Déplace `source`, ou écrit `pdf_bytes`."""
    dossier = racine / SOUS_DOSSIERS[res.categorie]
    dossier.mkdir(parents=True, exist_ok=True)
    cible = chemin_libre(dossier, Path(res.fichier).name)
    if source is not None:
        deplacer(source, cible)
    else:
        cible.write_bytes(pdf_bytes)
    res.range_dans = str(cible.relative_to(racine))
    return res


def trier_dossier(racine: Path, client=None) -> list[ResultatTri]:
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
