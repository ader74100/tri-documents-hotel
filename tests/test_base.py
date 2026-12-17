"""Tests de la V2 (base de données) avec SQLite en mémoire, à la place de MySQL."""
import shutil
from datetime import date
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, func, select
from sqlalchemy.pool import StaticPool

from app import base, claude, config, controler, main

from .faux_claude import FauxClient

EXEMPLES = Path(__file__).parent / "exemples"


@pytest.fixture
def v2(tmp_path, monkeypatch):
    monkeypatch.setattr(config, "DOSSIER_DOCUMENTS", str(tmp_path))
    monkeypatch.setattr(config, "DATABASE_URL", "sqlite://")
    engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
    base.reinitialiser(engine)
    monkeypatch.setattr(claude, "nouveau_client", lambda: FauxClient())
    monkeypatch.setattr(controler, "date", type("D", (), {"today": staticmethod(lambda: date(2026, 12, 16))}))
    for p in EXEMPLES.glob("*.pdf"):
        shutil.copy(p, tmp_path / p.name)
    yield tmp_path, engine
    base.reinitialiser(None)


def compter(engine, table):
    with engine.connect() as cx:
        return cx.execute(select(func.count()).select_from(table)).scalar()


def test_tout_traiter_enregistre_dans_la_base(v2):
    dossier, engine = v2
    r = TestClient(main.app).post("/api/tout-traiter").json()
    assert r["base"] == "mysql"
    assert compter(engine, base.documents) == 8
    assert compter(engine, base.lignes_offre) == 8          # 4 lignes par offre
    docs = {Path(d["fichier"]).name: d for d in r["documents"]}
    m = docs["05-facture-menuiserie.pdf"]
    assert m["statut"] == "à vérifier" and m["montant_ttc"] == 2954.35 and m["montant_qr"] == 2932.65
    assert m["date"] == "07.12.2026"
    o = docs["07-offre-informatique.pdf"]
    assert o["validite"] == "31.12.2026" and o["nb_lignes"] == 4
    assert o["lignes"][1] == {"designation": "Paramétrage et reprise des données", "quantite": 16, "prix": 2240.0}
    with engine.connect() as cx:
        d = cx.execute(select(base.documents).where(base.documents.c.numero == "MB-1207")).mappings().one()
    assert d["date_document"] == date(2026, 12, 7) and d["type"] == "facture"


def test_relancer_ne_cree_pas_de_doublons(v2):
    dossier, engine = v2
    client = TestClient(main.app)
    client.post("/api/tout-traiter")
    client.post("/api/tout-traiter")
    client.get("/api/tableau")
    assert compter(engine, base.documents) == 8
    assert compter(engine, base.lignes_offre) == 8


def test_la_base_suit_le_dossier(v2):
    """Un document retiré du dossier documents/ disparaît aussi de la base."""
    dossier, engine = v2
    client = TestClient(main.app)
    client.post("/api/tout-traiter")
    (dossier / "offres" / "06-offre-cuisine.pdf").unlink()
    client.get("/api/tableau")
    assert compter(engine, base.documents) == 7
    assert compter(engine, base.lignes_offre) == 4


def test_sans_base_comme_en_v1(tmp_path, monkeypatch):
    monkeypatch.setattr(config, "DOSSIER_DOCUMENTS", str(tmp_path))
    monkeypatch.setattr(config, "DATABASE_URL", "")
    assert TestClient(main.app).get("/api/tableau").json() == {"documents": [], "base": "fichiers"}
