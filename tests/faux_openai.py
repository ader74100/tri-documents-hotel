"""Faux serveur OpenAI pour les tests : répond comme le ferait gpt-6-luna sur les 8 exemples."""
import json

import httpx

_VRAI_CLIENT = httpx.Client  # gardé avant que les tests ne remplacent httpx.Client

TRI = {"01": "facture", "02": "facture", "03": "facture", "04": "facture", "05": "facture",
       "06": "offre", "07": "offre", "08": "courrier"}

FACTURES = {
    "01": ("Laiterie du Val-d'Illiez SA", "01.12.2026", "LV-2026-0871", 1451.40, 117.56, 1568.95),
    "02": ("Blanchisserie du Chablais SA", "30.11.2026", "BC-5530", 2842.00, 230.20, 3072.20),
    "03": ("Kaffeerösterei Aare GmbH", "04.12.2026", "R-88412", 1359.00, 110.08, 1469.10),
    "04": ("Électricité Gex-Collet Sàrl", "03.12.2026", "2026/118", 2418.40, 195.89, 2614.30),
    "05": ("Menuiserie Berthoud & Fils SA", "07.12.2026", "MB-1207", 2733.00, 221.37, 2954.35),
}

OFFRES = {
    "06": {"fournisseur": "Équipements Pro-Cuisine SA", "date": "02.12.2026",
           "validite": "31.01.2027", "total_ht": 10430.00, "lignes": [
               {"designation": "Lave-vaisselle à capot Hobart AMX", "quantite": 1, "prix": 8900.00},
               {"designation": "Adoucisseur d’eau intégré", "quantite": 1, "prix": 1250.00},
               {"designation": "Installation et mise en service", "quantite": 1, "prix": 680.00},
               {"designation": "Reprise de l’ancienne machine", "quantite": 1, "prix": -400.00}]},
    "07": {"fournisseur": "Alpinfo Sàrl", "date": "08.12.2026", "validite": "31.12.2026",
           "total_ht": 6298.00, "lignes": [
               {"designation": "Licence logiciel de réservation, 12 mois", "quantite": 1, "prix": 2400.00},
               {"designation": "Paramétrage et reprise des données", "quantite": 16, "prix": 2240.00},
               {"designation": "Formation du personnel de réception, heures", "quantite": 4, "prix": 560.00},
               {"designation": "Tablette de réception", "quantite": 2, "prix": 1098.00}]},
}


def _choice(valeur):
    return {"answers": [{"type": "choice", "name": "type_document", "choice": valeur,
                         "confidence": 0.95, "probabilities": [{"value": valeur, "probability": 0.95}]}]}


def _sortie(obj):
    return {"output": [{"type": "message", "content": [
        {"type": "output_text", "text": json.dumps(obj, ensure_ascii=False)}]}]}


def serveur(request: httpx.Request) -> httpx.Response:
    corps = json.loads(request.content)
    if request.url.path.endswith("/decisions"):
        texte = corps["input"]
        for num, (fournisseur, *_ ) in FACTURES.items():
            if fournisseur in texte:
                return httpx.Response(200, json=_choice("facture"))
        if "OFFRE" in texte:
            return httpx.Response(200, json=_choice("offre"))
        return httpx.Response(200, json=_choice("courrier"))
    nom = corps["input"][0]["content"][0]["filename"]
    num = nom[:2]
    if corps["text"]["format"]["name"] == "facture":
        f, d, n, ht, tva, ttc = FACTURES[num]
        return httpx.Response(200, json=_sortie({"fournisseur": f, "date": d, "numero": n,
                                                 "montant_ht": ht, "montant_tva": tva, "montant_ttc": ttc}))
    return httpx.Response(200, json=_sortie(OFFRES[num]))


def client() -> httpx.Client:
    return _VRAI_CLIENT(transport=httpx.MockTransport(serveur))
