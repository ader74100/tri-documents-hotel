"""Tests du module Trier, sans appeler la vraie API (réponses simulées)."""
import json
from pathlib import Path

import httpx
import pytest

from app import config
from app.pdf_texte import extraire_texte
import shutil

from app.trier import A_TRIER, interpreter, trier_dossier, trier_pdf

EXEMPLES = Path(__file__).parent / "exemples"


def reponse(choix, confiance, typ="choice"):
    if typ == "refusal":
        return {"answers": [{"type": "refusal", "name": "type_document"}]}
    return {"answers": [{"type": "choice", "name": "type_document", "choice": choix,
                         "confidence": confiance,
                         "probabilities": [{"value": choix, "probability": confiance}]}]}


def test_texte_extrait_de_chaque_exemple():
    for pdf in EXEMPLES.glob("*.pdf"):
        assert len(extraire_texte(pdf.read_bytes())) > 100, pdf.name


@pytest.mark.parametrize("rep, attendu", [
    (reponse("facture", 0.97), "facture"),
    (reponse("offre", 0.91), "offre"),
    (reponse("courrier", 0.88), "courrier"),
    (reponse("autre", 0.99), A_TRIER),            # ancienne catégorie
    (reponse("facture", 0.55), A_TRIER),          # doute
    (reponse(None, None, "refusal"), A_TRIER),    # refus
    (reponse("rappel", 0.99), A_TRIER),           # choix inconnu
    ({"answers": []}, A_TRIER),                   # réponse vide
])
def test_regle_du_doute(rep, attendu):
    assert interpreter("x.pdf", rep, seuil=0.80).categorie == attendu


def test_requete_envoyee_et_bout_en_bout(monkeypatch):
    """Vérifie la requête POST /decisions et le tri des 8 exemples avec un faux serveur."""
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    recues = []

    def faux_serveur(request: httpx.Request):
        corps = json.loads(request.content)
        recues.append(corps)
        assert request.url.path.endswith("/decisions")
        assert corps["model"] == "gpt-6-luna"
        q = corps["questions"][0]
        assert q["type"] == "choice"
        assert [c["value"] for c in q["choices"]] == ["facture", "offre", "courrier"]
        t = corps["input"].upper()
        if "OFFRE" in t:
            return httpx.Response(200, json=reponse("offre", 0.95))
        if "FACTURE" in t or "RECHNUNG" in t:
            return httpx.Response(200, json=reponse("facture", 0.96))
        return httpx.Response(200, json=reponse("courrier", 0.90))

    client = httpx.Client(transport=httpx.MockTransport(faux_serveur))
    res = {p.name: trier_pdf(p.name, p.read_bytes(), client=client).categorie
           for p in sorted(EXEMPLES.glob("*.pdf"))}
    assert len(recues) == 8
    assert res["06-offre-cuisine.pdf"] == "offre"
    assert res["08-invitation-association.pdf"] == "courrier"
    assert res["03-rechnung-kaffee.pdf"] == "facture"


def test_erreur_api_part_a_trier(monkeypatch):
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    client = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(500)))
    pdf = next(EXEMPLES.glob("*.pdf"))
    assert trier_pdf(pdf.name, pdf.read_bytes(), client=client).categorie == A_TRIER


def test_pdf_illisible():
    assert trier_pdf("casse.pdf", b"pas un pdf").categorie == A_TRIER


def test_rangement_en_sous_dossiers(monkeypatch, tmp_path):
    """Les PDF posés dans documents/ sont déplacés dans le bon sous-dossier."""
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    for p in EXEMPLES.glob("*.pdf"):
        shutil.copy(p, tmp_path / p.name)
    (tmp_path / "scan.pdf").write_bytes(b"pas un pdf")

    def faux_serveur(request):
        t = json.loads(request.content)["input"].upper()
        if "OFFRE" in t:
            return httpx.Response(200, json=reponse("offre", 0.95))
        if "FACTURE" in t or "RECHNUNG" in t:
            return httpx.Response(200, json=reponse("facture", 0.96))
        return httpx.Response(200, json=reponse("courrier", 0.90))

    client = httpx.Client(transport=httpx.MockTransport(faux_serveur))
    trier_dossier(tmp_path, client=client)
    noms = lambda d: sorted(f.name for f in (tmp_path / d).glob("*.pdf"))
    assert len(noms("factures")) == 5
    assert noms("offres") == ["06-offre-cuisine.pdf", "07-offre-informatique.pdf"]
    assert noms("courrier") == ["08-invitation-association.pdf"]
    assert noms("a_trier_a_la_main") == ["scan.pdf"]
    assert not list(tmp_path.glob("*.pdf"))  # la boîte de réception est vide

    # un 2e fichier du même nom n'écrase pas le premier
    shutil.copy(EXEMPLES / "06-offre-cuisine.pdf", tmp_path / "06-offre-cuisine.pdf")
    trier_dossier(tmp_path, client=client)
    assert "06-offre-cuisine (2).pdf" in noms("offres")
