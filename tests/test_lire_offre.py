"""Tests du module 3, avec un faux serveur pour l'API Responses."""
import json
import shutil
from pathlib import Path

import httpx

from app import config
from app.extraction import date_suisse
from app.lire_offre import SCHEMA, lire_dossier_offres, lire_offre

EXEMPLES = Path(__file__).parent / "exemples"

# 07-offre-informatique : le prix est le montant de la ligne (16 × 140.00 = 2 240.00)
OFFRE_INFO_LIGNE = {"designation": "Paramétrage et reprise des données", "quantite": 16, "prix": 2240.00}

OFFRE_CUISINE = {
    "fournisseur": "Équipements Pro-Cuisine SA", "date": "02.12.2026", "validite": "2027-01-31", "total_ht": 10430.00,
    "lignes": [
        {"designation": "Lave-vaisselle à capot Hobart AMX", "quantite": 1, "prix": 8900.00},
        {"designation": "Adoucisseur d’eau intégré", "quantite": 1, "prix": 1250.00},
        {"designation": "Installation et mise en service", "quantite": 1, "prix": 680.00},
        {"designation": "Reprise de l’ancienne machine", "quantite": 1, "prix": -400.00},
    ],
}


def faux_modele(champs):
    def serveur(request):
        corps = json.loads(request.content)
        assert request.url.path.endswith("/responses")
        assert corps["input"][0]["content"][0]["type"] == "input_file"
        fmt = corps["text"]["format"]
        assert fmt["name"] == "offre" and fmt["strict"] is True
        return httpx.Response(200, json={"output": [{"type": "message", "content": [
            {"type": "output_text", "text": json.dumps(champs)}]}]})
    return httpx.Client(transport=httpx.MockTransport(serveur))


def test_schema_strict():
    assert set(SCHEMA["required"]) == set(SCHEMA["properties"])
    ligne = SCHEMA["properties"]["lignes"]["items"]
    assert set(ligne["required"]) == {"designation", "quantite", "prix"}


def test_lire_offre(monkeypatch):
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    pdf = (EXEMPLES / "06-offre-cuisine.pdf").read_bytes()
    res = lire_offre("06-offre-cuisine.pdf", pdf, faux_modele(OFFRE_CUISINE))
    e = res["extraction"]
    assert res["erreurs"] == []
    assert e["validite"] == "31.01.2027"  # remis au format suisse
    assert len(e["lignes"]) == 4 and e["lignes"][3]["prix"] == -400.00


def test_dossier_offres_ecrit_un_json(monkeypatch, tmp_path):
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    (tmp_path / "offres").mkdir()
    shutil.copy(EXEMPLES / "06-offre-cuisine.pdf", tmp_path / "offres")
    lire_dossier_offres(tmp_path, faux_modele(OFFRE_CUISINE))
    assert (tmp_path / "offres" / "06-offre-cuisine.json").exists()


def test_erreur_api(monkeypatch):
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    client = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(500)))
    res = lire_offre("x.pdf", (EXEMPLES / "07-offre-informatique.pdf").read_bytes(), client)
    assert res["extraction"] is None and res["erreurs"]


def test_date_suisse():
    assert date_suisse("2026-12-07") == "07.12.2026"
    assert date_suisse("7.12.2026") == "07.12.2026"
    assert date_suisse(None) is None


def test_prix_est_le_montant_de_la_ligne():
    desc = SCHEMA["properties"]["lignes"]["items"]["properties"]["prix"]["description"]
    assert "Montant de la ligne" in desc
