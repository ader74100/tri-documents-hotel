"""Tests du module 4 : contrôles calculés par le programme, et chaîne complète sur les 8 exemples."""
import shutil
from datetime import date
from pathlib import Path

import httpx
import pytest
from fastapi.testclient import TestClient

from app import config, controler, extraction, main, trier
from app.controler import A_VERIFIER, OK, construire_tableau, controler_facture, controler_offre

from . import faux_openai

EXEMPLES = Path(__file__).parent / "exemples"
AUJOURDHUI = date(2026, 12, 16)


def facture(ht=100.0, tva=8.10, ttc=108.10, qr=108.10):
    return {"erreurs": [], "qr": {"iban": "CH00", "montant": qr, "reference": "RF00"},
            "extraction": {"fournisseur": "X", "date": "01.12.2026", "numero": "1",
                           "montant_ht": ht, "montant_tva": tva, "montant_ttc": ttc}}


def test_facture_ok():
    assert controler_facture(facture()) == []


def test_arrondi_5_centimes_tolere():
    assert controler_facture(facture(ht=1451.40, tva=117.56, ttc=1568.95, qr=1568.95)) == []


def test_qr_different_du_total():
    m = controler_facture(facture(qr=100.00))
    assert len(m) == 1 and "montant du QR" in m[0]


def test_qr_sans_montant():
    assert "montant absent du QR" in controler_facture(facture(qr=None))[0]


def test_ht_plus_tva_different_du_ttc():
    assert "HT + TVA" in controler_facture(facture(ttc=120.00, qr=120.00))[0]


def test_champ_manquant_et_erreur():
    f = facture(); f["extraction"]["numero"] = None; f["erreurs"] = ["QR-facture introuvable"]
    assert controler_facture(f) == ["QR-facture introuvable", "numéro manquant"]


def offre(validite="31.01.2027", total=300.0, lignes=((1, 100.0), (2, 200.0))):
    return {"erreurs": [], "extraction": {"fournisseur": "Y", "date": "01.12.2026", "validite": validite,
            "total_ht": total, "lignes": [{"designation": "a", "quantite": q, "prix": p} for q, p in lignes]}}


def test_offre_ok():
    assert controler_offre(offre(), AUJOURDHUI) == []


def test_offre_expiree():
    assert "expirée" in controler_offre(offre(validite="15.12.2026"), AUJOURDHUI)[0]


def test_offre_valable_le_jour_meme():
    assert controler_offre(offre(validite="16.12.2026"), AUJOURDHUI) == []


def test_offre_somme_des_lignes():
    assert "somme des lignes" in controler_offre(offre(total=350.0), AUJOURDHUI)[0]


@pytest.fixture
def documents(tmp_path, monkeypatch):
    """Boîte de réception remplie avec les 8 exemples + un PDF illisible, faux serveur OpenAI."""
    monkeypatch.setattr(config, "OPENAI_API_KEY", "test")
    monkeypatch.setattr(config, "DOSSIER_DOCUMENTS", str(tmp_path))
    for p in EXEMPLES.glob("*.pdf"):
        shutil.copy(p, tmp_path / p.name)
    (tmp_path / "scan.pdf").write_bytes(b"pas un pdf")
    fabrique = lambda *a, **k: faux_openai.client()
    monkeypatch.setattr(trier.httpx, "Client", fabrique)
    monkeypatch.setattr(extraction.httpx, "Client", fabrique)
    return tmp_path


def test_chaine_complete_sur_les_exemples(documents, monkeypatch):
    monkeypatch.setattr(controler, "date", type("D", (), {"today": staticmethod(lambda: AUJOURDHUI)}))
    r = TestClient(main.app).post("/api/tout-traiter")
    assert r.status_code == 200
    docs = {Path(d["fichier"]).name: d for d in r.json()["documents"]}
    statut = {n: d["statut"] for n, d in docs.items()}
    assert statut == {
        "01-facture-laiterie.pdf": OK,
        "02-facture-blanchisserie.pdf": OK,
        "03-rechnung-kaffee.pdf": OK,
        "04-facture-electricien.pdf": A_VERIFIER,   # pas de montant dans le QR
        "05-facture-menuiserie.pdf": A_VERIFIER,    # QR 2'932.65 ≠ total 2'954.35
        "06-offre-cuisine.pdf": OK,
        "07-offre-informatique.pdf": OK,
        "08-invitation-association.pdf": OK,
        "scan.pdf": A_VERIFIER,                     # à trier à la main
    }
    assert "2'932.65" in docs["05-facture-menuiserie.pdf"]["motifs"][0]
    assert docs["08-invitation-association.pdf"]["type"] == "courrier"
    # la fiche ouvre le PDF, et rien en dehors de documents/
    client = TestClient(main.app)
    assert client.get("/documents/factures/05-facture-menuiserie.pdf").status_code == 200
    assert client.get("/documents/../tests/test_controler.py").status_code == 404
