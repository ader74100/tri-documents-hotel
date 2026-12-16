"""Application web : une seule page HTML + une API JSON."""
from pathlib import Path

from fastapi import FastAPI, File, UploadFile
from fastapi.responses import FileResponse

from . import config
from .lire_facture import lire_dossier_factures
from .lire_offre import lire_dossier_offres
from .trier import ranger, trier_dossier, trier_pdf

app = FastAPI(title="Tri des documents de l'hôtel")
STATIC = Path(__file__).parent / "static"


@app.get("/")
def page():
    return FileResponse(STATIC / "index.html")


@app.post("/api/trier")
async def trier(fichiers: list[UploadFile] = File(...)):
    racine = Path(config.DOSSIER_DOCUMENTS)
    resultats = []
    for f in fichiers:
        contenu = await f.read()
        res = trier_pdf(f.filename, contenu)
        resultats.append(ranger(res, racine, pdf_bytes=contenu).as_dict())
    return {"seuil": config.SEUIL_CONFIANCE, "resultats": resultats}


@app.post("/api/trier-dossier")
def trier_dossier():
    """Trie les PDF posés dans documents/ (monté par Docker) et les range dans ses sous-dossiers."""
    resultats = [r.as_dict() for r in trier_dossier(Path(config.DOSSIER_DOCUMENTS))]
    return {"seuil": config.SEUIL_CONFIANCE, "resultats": resultats}


@app.post("/api/lire-factures")
def lire_factures(relire: bool = False):
    """Module 2 : lit les PDF de documents/factures (QR + modèle) et écrit un JSON par facture."""
    return {"factures": lire_dossier_factures(Path(config.DOSSIER_DOCUMENTS), relire=relire)}


@app.post("/api/lire-offres")
def lire_offres(relire: bool = False):
    """Module 3 : lit les PDF de documents/offres et écrit un JSON par offre."""
    return {"offres": lire_dossier_offres(Path(config.DOSSIER_DOCUMENTS), relire=relire)}
