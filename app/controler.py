"""Module 4 : Structurer et contrôler.

Un tableau final, une fiche par document, avec un statut « ok » ou « à vérifier »
calculé par le programme (aucune IA ici). Il lit les sous-dossiers de documents/ et les
fichiers JSON écrits par les modules 2 et 3.
"""
import json
from datetime import date, datetime
from pathlib import Path

from . import config

OK = "ok"
A_VERIFIER = "à vérifier"
TOLERANCE = 0.05  # arrondi suisse aux 5 centimes

CHAMPS_FACTURE = {"fournisseur": "fournisseur", "date": "date", "numero": "numéro",
                  "montant_ht": "montant HT", "montant_tva": "TVA", "montant_ttc": "TTC"}
CHAMPS_OFFRE = {"fournisseur": "fournisseur", "date": "date", "validite": "validité",
                "total_ht": "total HT"}


def _manquants(donnees: dict, champs: dict) -> list[str]:
    return [f"{libelle} manquant" for cle, libelle in champs.items()
            if donnees.get(cle) in (None, "")]


def _date(valeur: str | None) -> date | None:
    try:
        return datetime.strptime(valeur, "%d.%m.%Y").date()
    except (TypeError, ValueError):
        return None


def chf(v: float) -> str:
    return f"{v:,.2f}".replace(",", "'")


def controler_facture(fiche: dict) -> list[str]:
    motifs = list(fiche.get("erreurs") or [])
    e = fiche.get("extraction") or {}
    q = fiche.get("qr") or {}
    if fiche.get("extraction"):
        motifs += _manquants(e, CHAMPS_FACTURE)
    if fiche.get("qr"):
        if not q.get("iban"):
            motifs.append("IBAN absent du QR")
        if not q.get("reference"):
            motifs.append("référence absente du QR")
    ht, tva, ttc, montant_qr = (e.get("montant_ht"), e.get("montant_tva"),
                                e.get("montant_ttc"), q.get("montant"))
    if fiche.get("qr") and montant_qr is None:
        motifs.append("montant absent du QR-facture : reporter le total à la main")
    if montant_qr is not None and ttc is not None and abs(montant_qr - ttc) > 0.005:
        motifs.append(f"montant du QR ({chf(montant_qr)}) ≠ total de la facture ({chf(ttc)})")
    if None not in (ht, tva, ttc) and abs(ht + tva - ttc) > TOLERANCE:
        motifs.append(f"HT + TVA ({chf(ht + tva)}) ≠ TTC ({chf(ttc)})")
    return motifs


def controler_offre(fiche: dict, aujourd_hui: date) -> list[str]:
    motifs = list(fiche.get("erreurs") or [])
    e = fiche.get("extraction") or {}
    if not fiche.get("extraction"):
        return motifs
    motifs += _manquants(e, CHAMPS_OFFRE)
    lignes = e.get("lignes") or []
    if not lignes:
        motifs.append("aucune ligne lue")
    for i, l in enumerate(lignes, 1):
        if l.get("quantite") is None or l.get("prix") is None:
            motifs.append(f"ligne {i} incomplète")
    somme = sum(l.get("prix") or 0 for l in lignes)
    if e.get("total_ht") is not None and lignes and abs(somme - e["total_ht"]) > TOLERANCE:
        motifs.append(f"somme des lignes ({chf(somme)}) ≠ total HT ({chf(e['total_ht'])})")
    validite = _date(e.get("validite"))
    if e.get("validite") and validite is None:
        motifs.append(f"date de validité illisible : {e['validite']}")
    elif validite and validite < aujourd_hui:
        motifs.append(f"offre expirée le {e['validite']}")
    return motifs


def _lire_json(pdf: Path) -> dict | None:
    j = pdf.with_suffix(".json")
    return json.loads(j.read_text(encoding="utf-8")) if j.exists() else None


def _date_reception(pdf: Path) -> str:
    return datetime.fromtimestamp(pdf.stat().st_mtime).strftime("%d.%m.%Y")


def construire_tableau(racine: Path | None = None, aujourd_hui: date | None = None) -> list[dict]:
    """Une ligne par document, avec son statut et sa fiche complète."""
    racine = Path(racine or config.DOSSIER_DOCUMENTS)
    aujourd_hui = aujourd_hui or date.today()
    lignes = []

    def pdfs(sous_dossier):
        d = racine / sous_dossier
        return sorted(d.glob("*.pdf")) if d.exists() else []

    for pdf in pdfs("factures"):
        fiche = _lire_json(pdf)
        e, q = ((fiche or {}).get("extraction") or {}), ((fiche or {}).get("qr") or {})
        motifs = controler_facture(fiche) if fiche else ["facture pas encore lue (module 2)"]
        lignes.append({
            "type": "facture", "fichier": f"factures/{pdf.name}",
            "fournisseur": e.get("fournisseur"), "date": e.get("date"), "numero": e.get("numero"),
            "montant_ht": e.get("montant_ht"), "montant_tva": e.get("montant_tva"),
            "montant_ttc": e.get("montant_ttc"), "iban": q.get("iban"),
            "montant_qr": q.get("montant"), "reference": q.get("reference"),
            "statut": A_VERIFIER if motifs else OK, "motifs": motifs, "fiche": fiche})

    for pdf in pdfs("offres"):
        fiche = _lire_json(pdf)
        e = (fiche or {}).get("extraction") or {}
        motifs = controler_offre(fiche, aujourd_hui) if fiche else ["offre pas encore lue (module 3)"]
        lignes.append({
            "type": "offre", "fichier": f"offres/{pdf.name}",
            "fournisseur": e.get("fournisseur"), "date": e.get("date"),
            "validite": e.get("validite"), "montant_ht": e.get("total_ht"),
            "nb_lignes": len(e.get("lignes") or []),
            "statut": A_VERIFIER if motifs else OK, "motifs": motifs, "fiche": fiche})

    for pdf in pdfs("courrier"):
        lignes.append({"type": "courrier", "fichier": f"courrier/{pdf.name}",
                       "date_reception": _date_reception(pdf), "statut": OK, "motifs": [],
                       "fiche": None})

    for pdf in pdfs("a_trier_a_la_main"):
        lignes.append({"type": "à trier à la main", "fichier": f"a_trier_a_la_main/{pdf.name}",
                       "date_reception": _date_reception(pdf), "statut": A_VERIFIER,
                       "motifs": ["le tri automatique n'était pas sûr : à classer à la main"],
                       "fiche": None})
    return lignes
