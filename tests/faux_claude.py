"""Faux client Claude pour les tests : répond comme le ferait Claude sur les 8 exemples,
sans appel réseau ni clé API. Il enregistre aussi chaque requête pour la vérifier."""
import base64
import json
from types import SimpleNamespace

from app.pdf_texte import extraire_texte

FACTURES = {
    "Laiterie du Val-d'Illiez SA": ("01.12.2026", "LV-2026-0871", 1451.40, 117.56, 1568.95),
    "Blanchisserie du Chablais SA": ("30.11.2026", "BC-5530", 2842.00, 230.20, 3072.20),
    "Kaffeerösterei Aare GmbH": ("04.12.2026", "R-88412", 1359.00, 110.08, 1469.10),
    "Électricité Gex-Collet Sàrl": ("03.12.2026", "2026/118", 2418.40, 195.89, 2614.30),
    "Menuiserie Berthoud & Fils SA": ("07.12.2026", "MB-1207", 2733.00, 221.37, 2954.35),
}

OFFRES = {
    "Équipements Pro-Cuisine SA": {"date": "02.12.2026", "validite": "31.01.2027", "total_ht": 10430.00,
        "lignes": [("Lave-vaisselle à capot Hobart AMX", 1, 8900.00), ("Adoucisseur d’eau intégré", 1, 1250.00),
                   ("Installation et mise en service", 1, 680.00), ("Reprise de l’ancienne machine", 1, -400.00)]},
    "Alpinfo Sàrl": {"date": "08.12.2026", "validite": "31.12.2026", "total_ht": 6298.00,
        "lignes": [("Licence logiciel de réservation, 12 mois", 1, 2400.00),
                   ("Paramétrage et reprise des données", 16, 2240.00),
                   ("Formation du personnel de réception, heures", 4, 560.00), ("Tablette de réception", 2, 1098.00)]},
}


def _reponse(obj, stop_reason="end_turn"):
    return SimpleNamespace(stop_reason=stop_reason,
                           content=[SimpleNamespace(type="text", text=json.dumps(obj, ensure_ascii=False))])


class FauxClient:
    def __init__(self, reponse_fixe=None, erreur=None):
        self.requetes = []
        self.reponse_fixe, self.erreur = reponse_fixe, erreur
        self.beta = SimpleNamespace(messages=SimpleNamespace(create=self._create))

    def _create(self, **kw):
        self.requetes.append(kw)
        if self.erreur:
            raise self.erreur
        if self.reponse_fixe is not None:
            return self.reponse_fixe
        contenu = kw["messages"][0]["content"]
        proprietes = kw["output_config"]["format"]["schema"]["properties"]
        if contenu[0]["type"] == "text":  # tri : le texte du document
            texte = contenu[0]["text"]
            if any(f in texte for f in FACTURES):
                return _reponse({"categorie": "facture", "confiance": 0.97, "raison": "facture avec QR"})
            if any(o in texte for o in OFFRES):
                return _reponse({"categorie": "offre", "confiance": 0.95, "raison": "offre avec validité"})
            return _reponse({"categorie": "courrier", "confiance": 0.92, "raison": "invitation"})
        texte = extraire_texte(base64.b64decode(contenu[0]["source"]["data"]))
        if "numero" in proprietes:
            for f, (d, n, ht, tva, ttc) in FACTURES.items():
                if f in texte:
                    return _reponse({"fournisseur": f, "date": d, "numero": n,
                                     "montant_ht": ht, "montant_tva": tva, "montant_ttc": ttc})
        for o, v in OFFRES.items():
            if o in texte:
                return _reponse({"fournisseur": o, "date": v["date"], "validite": v["validite"],
                                 "total_ht": v["total_ht"],
                                 "lignes": [{"designation": d, "quantite": q, "prix": p} for d, q, p in v["lignes"]]})
        raise AssertionError("document inattendu")
