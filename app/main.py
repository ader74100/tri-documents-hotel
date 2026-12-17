"""Application web : une seule page HTML servie par Python, et une API JSON."""
from pathlib import Path

from fastapi import FastAPI, File, HTTPException, UploadFile
from fastapi.responses import FileResponse

from . import base, config
from .controler import construire_tableau
from .lire_facture import lire_dossier_factures
from .lire_offre import lire_dossier_offres
from .trier import ranger, trier_dossier, trier_pdf

app = FastAPI(title="Tri des documents de l'hôtel")
STATIC = Path(__file__).parent / "static"


def racine() -> Path:
    return Path(config.DOSSIER_DOCUMENTS)


@app.get("/")
def page():
    return FileResponse(STATIC / "index.html")


# Module 1 : Trier
@app.post("/api/trier")
async def trier(fichiers: list[UploadFile] = File(...)):
    resultats = []
    for f in fichiers:
        contenu = await f.read()
        res = trier_pdf(f.filename, contenu)
        resultats.append(ranger(res, racine(), pdf_bytes=contenu).as_dict())
    return {"seuil": config.SEUIL_CONFIANCE, "resultats": resultats}


@app.post("/api/trier-dossier")
def trier_tout_le_dossier():
    """Trie les PDF posés dans documents/ (monté par Docker) et les range dans ses sous-dossiers."""
    return {"seuil": config.SEUIL_CONFIANCE,
            "resultats": [r.as_dict() for r in trier_dossier(racine())]}


# Module 2 : Lire une facture
@app.post("/api/lire-factures")
def lire_factures(relire: bool = False):
    return {"factures": lire_dossier_factures(racine(), relire=relire)}


# Module 3 : Lire une offre
@app.post("/api/lire-offres")
def lire_offres(relire: bool = False):
    return {"offres": lire_dossier_offres(racine(), relire=relire)}


# Module 4 : Structurer et contrôler
def tableau_a_jour(historique: bool = False) -> list[dict]:
    """Recalcule le tableau depuis les fichiers et, en V2, l'enregistre dans MySQL puis le relit."""
    docs = construire_tableau(racine())
    if not base.actif():
        return docs
    base.enregistrer(docs)
    return base.lire_tableau(historique)


@app.get("/api/tableau")
def tableau(historique: bool = False):
    return {"documents": tableau_a_jour(historique), "base": "mysql" if base.actif() else "fichiers"}


@app.post("/api/tout-traiter")
def tout_traiter():
    """Enchaîne les 4 modules : trier la boîte de réception, lire, contrôler, enregistrer."""
    tries = trier_dossier(racine())
    lire_dossier_factures(racine())
    lire_dossier_offres(racine())
    return {"tries": len(tries), "documents": tableau_a_jour(),
            "base": "mysql" if base.actif() else "fichiers"}


@app.get("/documents/{chemin:path}")
def ouvrir_pdf(chemin: str):
    """Ouvre un PDF rangé (pour la fiche). Refuse tout chemin hors de documents/."""
    base = racine().resolve()
    cible = (base / chemin).resolve()
    if base not in cible.parents or cible.suffix.lower() != ".pdf" or not cible.is_file():
        raise HTTPException(404)
    return FileResponse(cible, media_type="application/pdf")
