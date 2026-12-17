"""V2 : enregistrement du tableau final dans une base de données MySQL.

Après chaque traitement, chaque document du tableau est enregistré (ou mis à jour) dans la
table `documents`, et les lignes des offres dans la table `lignes_offre`. La page web lit
ensuite le tableau depuis la base.

Historique : rien n'est jamais effacé. Un document qui n'est plus dans le dossier
documents/ (retiré, ou déplacé à la main vers un autre sous-dossier) reste dans la base,
marqué avec sa date de retrait (`retire_le`). Il réapparaît s'il revient.

Connexion : variable DATABASE_URL (ex. mysql+pymysql://hotel:motdepasse@mysql:3306/hotel).
Sans DATABASE_URL, l'application fonctionne comme en V1 (tableau lu depuis les fichiers).
"""
from datetime import date, datetime
from decimal import Decimal

from sqlalchemy import (JSON, inspect, text, Column, Date, DateTime, ForeignKey, Integer, MetaData, Numeric,
                        String, Table, create_engine, delete, insert, select, update)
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
    Column("cree_le", DateTime),          # premier traitement
    Column("mis_a_jour_le", DateTime, nullable=False),
    Column("retire_le", DateTime),                         # NULL = encore dans le dossier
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
        migrer(_engine)
    return _engine


# Colonnes ajoutées après la première version de la base : (nom, définition SQL)
COLONNES_AJOUTEES = [
    ("cree_le", "DATETIME"),
    ("retire_le", "DATETIME"),
]


def migrer(engine: Engine) -> None:
    """Ajoute aux tables existantes les colonnes qui leur manquent (aucune donnée n'est perdue)."""
    existantes = {c["name"] for c in inspect(engine).get_columns("documents")}
    with engine.begin() as cx:
        for nom, definition in COLONNES_AJOUTEES:
            if nom not in existantes:
                cx.execute(text(f"ALTER TABLE documents ADD COLUMN {nom} {definition}"))
        if "cree_le" not in existantes:
            cx.execute(text("UPDATE documents SET cree_le = mis_a_jour_le WHERE cree_le IS NULL"))


def reinitialiser(engine: Engine | None = None) -> None:
    """Pour les tests : remplace la connexion."""
    global _engine
    _engine = engine
    if engine is not None:
        metadata.create_all(engine)
        migrer(engine)


def _vers_date(v: str | None) -> date | None:
    try:
        return datetime.strptime(v, "%d.%m.%Y").date()
    except (TypeError, ValueError):
        return None


def _depuis_date(v: date | None) -> str | None:
    return v.strftime("%d.%m.%Y") if v else None


def _nombre(v):
    return float(v) if isinstance(v, Decimal) else v


def _valeurs(d: dict) -> dict:
    return dict(
        type=d["type"], statut=d["statut"], motifs=d["motifs"],
        fournisseur=d.get("fournisseur"), date_document=_vers_date(d.get("date")),
        numero=d.get("numero"), montant_ht=d.get("montant_ht"),
        montant_tva=d.get("montant_tva"), montant_ttc=d.get("montant_ttc"),
        iban=d.get("iban"), montant_qr=d.get("montant_qr"), reference=d.get("reference"),
        validite=_vers_date(d.get("validite")),
        date_reception=_vers_date(d.get("date_reception")), fiche=d.get("fiche"))


def enregistrer(tableau: list[dict]) -> None:
    """Enregistre le tableau dans la base, sans rien effacer : met à jour chaque document
    présent et marque comme retirés ceux qui ne sont plus dans le dossier."""
    maintenant = datetime.now()
    with moteur().begin() as cx:
        existants = dict(cx.execute(select(documents.c.fichier, documents.c.id)).all())
        presents = {d["fichier"] for d in tableau}
        cx.execute(update(documents)
                   .where(documents.c.fichier.not_in(presents) if presents else True)
                   .where(documents.c.retire_le.is_(None))
                   .values(retire_le=maintenant))
        for d in tableau:
            valeurs = _valeurs(d) | {"mis_a_jour_le": maintenant, "retire_le": None}
            if d["fichier"] in existants:
                doc_id = existants[d["fichier"]]
                cx.execute(update(documents).where(documents.c.id == doc_id).values(**valeurs))
                cx.execute(delete(lignes_offre).where(lignes_offre.c.document_id == doc_id))
            else:
                doc_id = cx.execute(insert(documents).values(
                    fichier=d["fichier"], cree_le=maintenant, **valeurs)).inserted_primary_key[0]
            fiche = d.get("fiche") or {}
            lignes = ((fiche.get("extraction") or {}).get("lignes") or []) if d["type"] == "offre" else []
            if lignes:
                cx.execute(insert(lignes_offre), [
                    {"document_id": doc_id, "position": i, "designation": l.get("designation") or "",
                     "quantite": l.get("quantite"), "prix": l.get("prix")}
                    for i, l in enumerate(lignes, 1)])


def _horodatage(v: datetime | None) -> str | None:
    return v.strftime("%d.%m.%Y %H:%M") if v else None


def lire_tableau(historique: bool = False) -> list[dict]:
    """Relit le tableau depuis la base, dans le même format que construire_tableau().
    Avec historique=True, ajoute les documents retirés du dossier."""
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
        requete = select(documents)
        if not historique:
            requete = requete.where(documents.c.retire_le.is_(None))
        for r in cx.execute(requete).mappings().all():
            d = {"type": r["type"], "fichier": r["fichier"], "statut": r["statut"],
                 "motifs": r["motifs"] or [], "fiche": r["fiche"], "id": r["id"],
                 "traite_le": _horodatage(r["cree_le"]), "retire_le": _horodatage(r["retire_le"])}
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
    return sorted(resultat, key=lambda d: (d["retire_le"] is not None, ordre.get(d["type"], 3), d["fichier"]))
