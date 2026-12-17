"""V2 : enregistrement du tableau final dans une base de données MySQL.

La base est un miroir du dossier documents/ : après chaque traitement, chaque document
du tableau est enregistré (ou mis à jour) dans la table `documents`, et les lignes des
offres dans la table `lignes_offre`. La page web lit ensuite le tableau depuis la base.

Connexion : variable DATABASE_URL (ex. mysql+pymysql://hotel:motdepasse@mysql:3306/hotel).
Sans DATABASE_URL, l'application fonctionne comme en V1 (tableau lu depuis les fichiers).
"""
from datetime import date, datetime
from decimal import Decimal

from sqlalchemy import (JSON, Column, Date, DateTime, ForeignKey, Integer, MetaData, Numeric,
                        String, Table, create_engine, delete, insert, select)
from sqlalchemy.engine import Engine

from . import config

metadata = MetaData()

documents = Table(
    "documents", metadata,
    Column("id", Integer, primary_key=True, autoincrement=True),
    Column("fichier", String(255), nullable=False, unique=True),
    Column("type", String(30), nullable=False),          # facture | offre | courrier | à trier à la main
    Column("statut", String(20), nullable=False),        # ok | à vérifier
    Column("motifs", JSON, nullable=False),
    Column("fournisseur", String(255)),
    Column("date_document", Date),
    Column("numero", String(100)),
    Column("montant_ht", Numeric(12, 2)),
    Column("montant_tva", Numeric(12, 2)),
    Column("montant_ttc", Numeric(12, 2)),
    Column("iban", String(34)),
    Column("montant_qr", Numeric(12, 2)),
    Column("reference", String(40)),
    Column("validite", Date),
    Column("date_reception", Date),
    Column("fiche", JSON),                                # lecture complète (QR + extraction)
    Column("mis_a_jour_le", DateTime, nullable=False),
    mysql_charset="utf8mb4",
)

lignes_offre = Table(
    "lignes_offre", metadata,
    Column("id", Integer, primary_key=True, autoincrement=True),
    Column("document_id", Integer, ForeignKey("documents.id", ondelete="CASCADE"), nullable=False),
    Column("position", Integer, nullable=False),
    Column("designation", String(500), nullable=False),
    Column("quantite", Numeric(12, 3)),
    Column("prix", Numeric(12, 2)),
    mysql_charset="utf8mb4",
)

_engine: Engine | None = None


def actif() -> bool:
    return bool(config.DATABASE_URL)


def moteur() -> Engine:
    """Connexion à la base (créée une fois) ; crée les tables si elles n'existent pas."""
    global _engine
    if _engine is None:
        _engine = create_engine(config.DATABASE_URL, pool_pre_ping=True)
        metadata.create_all(_engine)
    return _engine


def reinitialiser(engine: Engine | None = None) -> None:
    """Pour les tests : remplace la connexion."""
    global _engine
    _engine = engine
    if engine is not None:
        metadata.create_all(engine)


def _vers_date(v: str | None) -> date | None:
    try:
        return datetime.strptime(v, "%d.%m.%Y").date()
    except (TypeError, ValueError):
        return None


def _depuis_date(v: date | None) -> str | None:
    return v.strftime("%d.%m.%Y") if v else None


def _nombre(v):
    return float(v) if isinstance(v, Decimal) else v


def enregistrer(tableau: list[dict]) -> None:
    """Enregistre le tableau dans la base, en miroir du dossier documents/ :
    met à jour chaque document et retire ceux qui ne sont plus dans le dossier."""
    maintenant = datetime.now()
    with moteur().begin() as cx:
        existants = dict(cx.execute(select(documents.c.fichier, documents.c.id)).all())
        presents = {d["fichier"] for d in tableau}
        anciens = [i for f, i in existants.items() if f not in presents]
        if anciens:
            cx.execute(delete(lignes_offre).where(lignes_offre.c.document_id.in_(anciens)))
            cx.execute(delete(documents).where(documents.c.id.in_(anciens)))
        for d in tableau:
            if d["fichier"] in existants:
                ancien_id = existants[d["fichier"]]
                cx.execute(delete(lignes_offre).where(lignes_offre.c.document_id == ancien_id))
                cx.execute(delete(documents).where(documents.c.id == ancien_id))
            fiche = d.get("fiche") or {}
            doc_id = cx.execute(insert(documents).values(
                fichier=d["fichier"], type=d["type"], statut=d["statut"], motifs=d["motifs"],
                fournisseur=d.get("fournisseur"), date_document=_vers_date(d.get("date")),
                numero=d.get("numero"), montant_ht=d.get("montant_ht"),
                montant_tva=d.get("montant_tva"), montant_ttc=d.get("montant_ttc"),
                iban=d.get("iban"), montant_qr=d.get("montant_qr"), reference=d.get("reference"),
                validite=_vers_date(d.get("validite")),
                date_reception=_vers_date(d.get("date_reception")),
                fiche=d.get("fiche"), mis_a_jour_le=maintenant,
            )).inserted_primary_key[0]
            lignes = ((fiche.get("extraction") or {}).get("lignes") or []) if d["type"] == "offre" else []
            if lignes:
                cx.execute(insert(lignes_offre), [
                    {"document_id": doc_id, "position": i, "designation": l.get("designation") or "",
                     "quantite": l.get("quantite"), "prix": l.get("prix")}
                    for i, l in enumerate(lignes, 1)])


def lire_tableau() -> list[dict]:
    """Relit le tableau depuis la base, dans le même format que construire_tableau()."""
    ordre = {"facture": 0, "offre": 1, "courrier": 2}
    with moteur().connect() as cx:
        lignes = cx.execute(select(lignes_offre).order_by(lignes_offre.c.document_id,
                                                          lignes_offre.c.position)).mappings().all()
        par_doc: dict[int, list] = {}
        for l in lignes:
            par_doc.setdefault(l["document_id"], []).append(
                {"designation": l["designation"], "quantite": _nombre(l["quantite"]),
                 "prix": _nombre(l["prix"])})
        resultat = []
        for r in cx.execute(select(documents)).mappings().all():
            d = {"type": r["type"], "fichier": r["fichier"], "statut": r["statut"],
                 "motifs": r["motifs"] or [], "fiche": r["fiche"], "id": r["id"]}
            if r["type"] == "facture":
                d.update(fournisseur=r["fournisseur"], date=_depuis_date(r["date_document"]),
                         numero=r["numero"], montant_ht=_nombre(r["montant_ht"]),
                         montant_tva=_nombre(r["montant_tva"]), montant_ttc=_nombre(r["montant_ttc"]),
                         iban=r["iban"], montant_qr=_nombre(r["montant_qr"]), reference=r["reference"])
            elif r["type"] == "offre":
                d.update(fournisseur=r["fournisseur"], date=_depuis_date(r["date_document"]),
                         validite=_depuis_date(r["validite"]), montant_ht=_nombre(r["montant_ht"]),
                         nb_lignes=len(par_doc.get(r["id"], [])), lignes=par_doc.get(r["id"], []))
            else:
                d.update(date_reception=_depuis_date(r["date_reception"]))
            resultat.append(d)
    return sorted(resultat, key=lambda d: (ordre.get(d["type"], 3), d["fichier"]))
