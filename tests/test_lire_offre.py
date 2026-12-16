"""Tests du module 3, avec un faux client Claude."""
import shutil
from pathlib import Path

from app.extraction import date_suisse
from app.lire_offre import SCHEMA, lire_dossier_offres, lire_offre

from .faux_claude import FauxClient, _reponse

EXEMPLES = Path(__file__).parent / "exemples"


def test_schema():
    assert set(SCHEMA["required"]) == set(SCHEMA["properties"])
    ligne = SCHEMA["properties"]["lignes"]["items"]
    assert set(ligne["required"]) == {"designation", "quantite", "prix"}
    assert "Montant de la ligne" in ligne["properties"]["prix"]["description"]


def test_lire_offre():
    res = lire_offre("07-offre-informatique.pdf", (EXEMPLES / "07-offre-informatique.pdf").read_bytes(),
                     FauxClient())
    e = res["extraction"]
    assert res["erreurs"] == []
    assert e["fournisseur"] == "Alpinfo Sàrl" and e["validite"] == "31.12.2026"
    assert e["lignes"][1] == {"designation": "Paramétrage et reprise des données",
                              "quantite": 16, "prix": 2240.00}


def test_validite_remise_au_format_suisse():
    rep = _reponse({"fournisseur": "Y", "date": "2026-12-02", "validite": "2027-01-31",
                    "total_ht": 1, "lignes": []})
    res = lire_offre("x.pdf", (EXEMPLES / "06-offre-cuisine.pdf").read_bytes(), FauxClient(reponse_fixe=rep))
    assert res["extraction"]["validite"] == "31.01.2027"


def test_dossier_offres_ecrit_un_json(tmp_path):
    (tmp_path / "offres").mkdir()
    shutil.copy(EXEMPLES / "06-offre-cuisine.pdf", tmp_path / "offres")
    lire_dossier_offres(tmp_path, FauxClient())
    assert (tmp_path / "offres" / "06-offre-cuisine.json").exists()


def test_erreur_api():
    res = lire_offre("x.pdf", (EXEMPLES / "07-offre-informatique.pdf").read_bytes(),
                     FauxClient(erreur=RuntimeError("panne")))
    assert res["extraction"] is None and res["erreurs"]


def test_date_suisse():
    assert date_suisse("2026-12-07") == "07.12.2026"
    assert date_suisse("7.12.2026") == "07.12.2026"
    assert date_suisse(None) is None
