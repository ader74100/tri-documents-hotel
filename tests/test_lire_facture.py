"""Tests du module 2 : QR-facture réel (sans IA) et extraction avec un faux serveur."""
import json
import shutil
from pathlib import Path

import httpx
import pytest

from app import config
from app.lire_facture import SCHEMA, lire_dossier_factures, lire_facture
from app.qr_facture import lire_qr, parser_spc

EXEMPLES = Path(__file__).parent / "exemples"

QR_ATTENDUS = {
    "01-facture-laiterie.pdf": ("CH1900765000112233445", 1568.95, "RF89202612010871"),
    "02-facture-blanchisserie.pdf": ("CH1300765000876543210", 3072.20, "RF745530"),
    "03-rechnung-kaffee.pdf": ("CH8200790016000884120", 1469.10, "RF5088412"),
    "04-facture-electricien.pdf": ("CH1400900000198765432", None, "RF052026118"),
    "05-facture-menuiserie.pdf": ("CH4100765000441208937", 2932.65, "RF0712071"),
}


@pytest.mark.parametrize("nom, attendu", QR_ATTENDUS.items())
def test_qr_des_factures(nom, attendu):
    qr = lire_qr((EXEMPLES / nom).read_bytes())
    assert (qr.iban, qr.montant, qr.reference) == attendu


@pytest.mark.parametrize("nom", ["06-offre-cuisine.pdf", "08-invitation-association.pdf"])
def test_pas_de_qr_hors_factures(nom):
    assert lire_qr((EXEMPLES / nom).read_bytes()) is None


def test_parser_refuse_un_autre_qr():
    assert parser_spc("https://exemple.ch") is None


def faux_modele(champs):
    def serveur(request: httpx.Request):
        corps = json.loads(request.content)
        assert request.url.path.endswith("/responses")
        assert corps["model"] == "gpt-6-luna"
        contenu = corps["input"][0]["content"]
        assert contenu[0]["type"] == "input_file"
        assert contenu[0]["file_data"].startswith("data:application/pdf;base64,JVBER")  # %PDF
        fmt = corps["text"]["format"]
        assert fmt["type"] == "json_schema" and fmt["strict"] is True
        return httpx.Response(200, json={"output": [{"type": "message", "content": [
            {"type": "output_text", "text": json.dumps(champs)}]}]})
    return httpx.Client(transport=httpx.MockTransport(serveur))


CHAMPS_MENUISERIE = {
    "fournisseur": "Menuiserie Berthoud & Fils SA", "date": "2026-12-07", "numero": "MB-1207",
    "montant_ht": 2733.00, "montant_tva": 221.37, "montant_ttc": 2954.35,
}


def test_schema_strict_tous_les_champs_requis():
    assert set(SCHEMA["required"]) == set(SCHEMA["properties"])


def test_lire_facture_combine_qr_et_modele(monkeypatch):
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    pdf = (EXEMPLES / "05-facture-menuiserie.pdf").read_bytes()
    res = lire_facture("05-facture-menuiserie.pdf", pdf, faux_modele(CHAMPS_MENUISERIE))
    assert res["erreurs"] == []
    assert res["qr"]["montant"] == 2932.65            # lu dans le QR, sans IA
    assert res["extraction"]["montant_ttc"] == 2954.35  # lu par le modèle


def test_erreur_modele_garde_le_qr(monkeypatch):
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    client = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(500)))
    res = lire_facture("x.pdf", (EXEMPLES / "01-facture-laiterie.pdf").read_bytes(), client)
    assert res["qr"]["montant"] == 1568.95
    assert res["extraction"] is None and "extraction impossible" in res["erreurs"][0]


def test_dossier_factures_ecrit_un_json(monkeypatch, tmp_path):
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    (tmp_path / "factures").mkdir()
    shutil.copy(EXEMPLES / "05-facture-menuiserie.pdf", tmp_path / "factures")
    res = lire_dossier_factures(tmp_path, faux_modele(CHAMPS_MENUISERIE))
    sortie = tmp_path / "factures" / "05-facture-menuiserie.json"
    assert sortie.exists() and len(res) == 1
    # 2e passage : le JSON existant est réutilisé, sans rappeler le modèle
    bloque = httpx.Client(transport=httpx.MockTransport(lambda r: pytest.fail("appel inutile")))
    assert lire_dossier_factures(tmp_path, bloque)[0]["qr"]["montant"] == 2932.65


def test_date_au_format_suisse(monkeypatch):
    """Même si le modèle répond 2026-12-07, la date est enregistrée en 07.12.2026."""
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    pdf = (EXEMPLES / "05-facture-menuiserie.pdf").read_bytes()
    res = lire_facture("x.pdf", pdf, faux_modele(CHAMPS_MENUISERIE))
    assert res["extraction"]["date"] == "07.12.2026"
