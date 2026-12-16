"""Tests du module 2 : QR-facture réel (librairie, sans IA) et extraction avec un faux Claude."""
import shutil
from pathlib import Path

import pytest

from app.lire_facture import SCHEMA, lire_dossier_factures, lire_facture
from app.qr_facture import lire_qr, parser_spc

from .faux_claude import FauxClient, _reponse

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


def test_schema_tous_les_champs_requis():
    assert set(SCHEMA["required"]) == set(SCHEMA["properties"])
    assert set(SCHEMA["properties"]) == {"fournisseur", "date", "numero",
                                         "montant_ht", "montant_tva", "montant_ttc"}


def test_lire_facture_combine_qr_et_claude():
    client = FauxClient()
    pdf = (EXEMPLES / "05-facture-menuiserie.pdf").read_bytes()
    res = lire_facture("05-facture-menuiserie.pdf", pdf, client)
    assert res["erreurs"] == []
    assert res["qr"]["montant"] == 2932.65            # lu dans le QR, sans IA
    assert res["extraction"]["montant_ttc"] == 2954.35  # lu par Claude
    bloc = client.requetes[0]["messages"][0]["content"][0]
    assert bloc["type"] == "document" and bloc["source"]["media_type"] == "application/pdf"


def test_date_au_format_suisse():
    """Même si Claude répond 2026-12-07, la date est enregistrée en 07.12.2026."""
    rep = _reponse({"fournisseur": "X", "date": "2026-12-07", "numero": "1",
                    "montant_ht": 1, "montant_tva": 0, "montant_ttc": 1})
    res = lire_facture("x.pdf", (EXEMPLES / "05-facture-menuiserie.pdf").read_bytes(),
                       FauxClient(reponse_fixe=rep))
    assert res["extraction"]["date"] == "07.12.2026"


def test_erreur_claude_garde_le_qr():
    res = lire_facture("x.pdf", (EXEMPLES / "01-facture-laiterie.pdf").read_bytes(),
                       FauxClient(erreur=RuntimeError("panne")))
    assert res["qr"]["montant"] == 1568.95
    assert res["extraction"] is None and "extraction impossible" in res["erreurs"][0]


def test_dossier_factures_ecrit_un_json(tmp_path):
    (tmp_path / "factures").mkdir()
    shutil.copy(EXEMPLES / "05-facture-menuiserie.pdf", tmp_path / "factures")
    res = lire_dossier_factures(tmp_path, FauxClient())
    assert (tmp_path / "factures" / "05-facture-menuiserie.json").exists() and len(res) == 1
    # 2e passage : le JSON existant est réutilisé, sans rappeler Claude
    bloque = FauxClient(erreur=AssertionError("appel inutile"))
    assert lire_dossier_factures(tmp_path, bloque)[0]["qr"]["montant"] == 2932.65
