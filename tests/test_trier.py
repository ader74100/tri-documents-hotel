"""Tests du module Trier, sans appeler la vraie API (faux client Claude)."""
import shutil
from pathlib import Path

import pytest

from app import config
from app.pdf_texte import extraire_texte
from app import trier
from app.trier import A_TRIER, SCHEMA, deplacer, interpreter, trier_dossier, trier_pdf

from .faux_claude import FauxClient, _reponse

EXEMPLES = Path(__file__).parent / "exemples"


def test_texte_extrait_de_chaque_exemple():
    for pdf in EXEMPLES.glob("*.pdf"):
        assert len(extraire_texte(pdf.read_bytes())) > 100, pdf.name


@pytest.mark.parametrize("rep, attendu", [
    ({"categorie": "facture", "confiance": 0.97}, "facture"),
    ({"categorie": "offre", "confiance": 0.91}, "offre"),
    ({"categorie": "courrier", "confiance": 0.88}, "courrier"),
    ({"categorie": "facture", "confiance": 0.55}, A_TRIER),   # doute
    ({"categorie": "incertain", "confiance": 0.90}, A_TRIER), # Claude ne tranche pas
    ({"categorie": "rappel", "confiance": 0.99}, A_TRIER),    # choix inconnu
    ({}, A_TRIER),                                            # réponse vide
])
def test_regle_du_doute(rep, attendu):
    assert interpreter("x.pdf", rep, seuil=0.80).categorie == attendu


def test_requete_envoyee_a_claude():
    client = FauxClient()
    pdf = EXEMPLES / "03-rechnung-kaffee.pdf"
    assert trier_pdf(pdf.name, pdf.read_bytes(), client=client).categorie == "facture"
    kw = client.requetes[0]
    assert kw["model"] == "claude-opus-5-5"
    assert kw["fallbacks"] == "default"
    assert kw["output_config"]["format"] == {"type": "json_schema", "schema": SCHEMA}
    assert SCHEMA["properties"]["categorie"]["enum"] == ["facture", "offre", "courrier", "incertain"]
    assert "Kaffeerösterei" in kw["messages"][0]["content"][0]["text"]


def test_tri_des_8_exemples():
    client = FauxClient()
    res = {p.name: trier_pdf(p.name, p.read_bytes(), client=client).categorie
           for p in sorted(EXEMPLES.glob("*.pdf"))}
    assert list(res.values()).count("facture") == 5
    assert res["06-offre-cuisine.pdf"] == "offre"
    assert res["08-invitation-association.pdf"] == "courrier"


def test_refus_ou_erreur_part_a_trier():
    pdf = next(EXEMPLES.glob("*.pdf"))
    refus = FauxClient(reponse_fixe=_reponse({}, stop_reason="refusal"))
    assert trier_pdf(pdf.name, pdf.read_bytes(), client=refus).categorie == A_TRIER
    panne = FauxClient(erreur=RuntimeError("réseau"))
    assert trier_pdf(pdf.name, pdf.read_bytes(), client=panne).categorie == A_TRIER


def test_pdf_illisible():
    assert trier_pdf("casse.pdf", b"pas un pdf").categorie == A_TRIER


def test_rangement_en_sous_dossiers(tmp_path):
    """Les PDF posés dans documents/ sont déplacés dans le bon sous-dossier."""
    for p in EXEMPLES.glob("*.pdf"):
        shutil.copy(p, tmp_path / p.name)
    (tmp_path / "scan.pdf").write_bytes(b"pas un pdf")
    client = FauxClient()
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


def test_deplacement_tolerant_onedrive(tmp_path, monkeypatch):
    """Cas vu sur un dossier OneDrive : le fichier est déplacé mais shutil.move lève FileNotFoundError."""
    src, dst = tmp_path / "a.pdf", tmp_path / "b.pdf"
    src.write_bytes(b"x")
    vrai_move = trier.shutil.move

    def move_capricieux(a, b):
        vrai_move(a, b)
        raise FileNotFoundError(a)

    monkeypatch.setattr(trier.shutil, "move", move_capricieux)
    deplacer(src, dst)
    assert dst.read_bytes() == b"x" and not src.exists()
