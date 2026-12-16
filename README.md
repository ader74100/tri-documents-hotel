# Tri des documents de l'hôtel

L'hôtel reçoit tout dans la même boîte : factures, offres, courrier.
Cette application trie les PDF, en tire les informations utiles et les range dans un tableau.
Elle est construite module par module :

| Module | État |
|---|---|
| 1. Trier (facture / offre / courrier / à trier à la main) | validé |
| 2. Lire une facture (QR-facture + extraction) | validé |
| 3. Lire une offre | validé |
| 4. Structurer et contrôler | **en validation** |

## Module 1 : Trier

1. Le texte du PDF est lu avec `pypdfium2` (l'API Decisions lit du texte, pas un PDF).
2. Le texte est envoyé au modèle de décision `gpt-6-luna` via `POST /v1/decisions`,
   avec une question de type `choice` : `facture`, `offre` ou `courrier`.
3. Règle du doute : le document part « à trier à la main » si la confiance du modèle est
   sous le seuil (`SEUIL_CONFIANCE`, 0.80 par défaut), si le modèle refuse, si le PDF n'a
   pas de texte (scan) ou si l'API est en erreur.
4. Chaque PDF est rangé dans un sous-dossier, pour les modules suivants :

```
documents/
├── factures/            ← lu par le module 2
├── offres/              ← lu par le module 3
├── courrier/
└── a_trier_a_la_main/
```

Les PDF posés à la racine de `documents/` sont **déplacés** dans leur sous-dossier.
Un fichier du même nom n'est jamais écrasé (`facture (2).pdf`).

## Module 2 : Lire une facture

Pour chaque PDF de `documents/factures/` :

1. **QR-facture, par une librairie, sans IA** : la page est rendue en image (`pypdfium2`)
   et le QR est décodé (`zxing-cpp`). On en tire l'**IBAN**, le **montant** et la **référence**.
   Un QR sans montant (cas prévu par la norme) donne `montant: null`.
2. **Le reste par le modèle** : le PDF est envoyé tel quel à `gpt-6-luna` via
   `POST /v1/responses` (`input_file`), avec un schéma JSON strict (structured outputs) :
   **fournisseur, date, numéro, montants HT, TVA et TTC**. Dates au format JJ.MM.AAAA.
3. Le résultat est écrit à côté du PDF : `documents/factures/<nom>.json`.
   Une facture déjà lue n'est pas relue (sauf avec « relire »).

Les deux sources sont gardées séparément : le module 4 les comparera
(ex. montant du QR ≠ total de la facture → « à vérifier »).

En ligne de commande : `docker compose run --rm app python -m app.lire_facture documents`

## Module 3 : Lire une offre

Pour chaque PDF de `documents/offres/`, `gpt-6-luna` (API Responses, PDF en `input_file`,
schéma JSON strict) extrait : **fournisseur, date, validité**, et **chaque ligne :
désignation, quantité, prix** (prix = montant de la ligne ; une reprise ou un rabais a un prix négatif).
Résultat : `documents/offres/<nom>.json`.

En ligne de commande : `docker compose run --rm app python -m app.lire_offre documents`

## Module 4 : Structurer et contrôler

Le tableau final et la fiche de chaque document sont sur la même page web.
Le bouton **« Tout traiter »** enchaîne les 4 modules : trier la boîte de réception,
lire les factures et les offres, puis contrôler. Cliquer sur une ligne ouvre sa fiche
(avec un lien vers le PDF).

Le statut est calculé par le programme, sans IA : **« ok »** ou **« à vérifier »** si…

| Document | Contrôle |
|---|---|
| Facture | le montant du QR-facture ≠ le total TTC |
| Facture | le QR-facture n'a pas de montant |
| Facture | HT + TVA ≠ TTC (tolérance 0.05, arrondi suisse) |
| Offre | la somme des lignes ≠ le total HT imprimé |
| Offre | la date de validité est dépassée |
| Tous | un champ manque, une erreur de lecture, ou un document « à trier à la main » |

Le courrier apparaît dans le tableau avec sa date de réception (statut « ok »).

Résultat attendu sur les 8 exemples : 6 « ok » ; l'électricien (pas de montant dans le QR)
et la menuiserie (QR 2'932.65 ≠ total 2'954.35) sont « à vérifier ».

## Lancer avec Docker (Windows, macOS, Linux)

```bash
copy .env.example .env        # Windows (ou : cp .env.example .env)
# ouvrir .env et mettre votre clé OPENAI_API_KEY
docker compose up --build
```

Puis ouvrir http://localhost:8000 et déposer des PDF, ou les copier dans le dossier
`documents/` et cliquer sur « Trier le dossier ».

En ligne de commande : `docker compose run --rm app python -m app.trier documents`

## Tests (sans appeler l'API)

```bash
docker compose run --rm app python -m pytest -q
```

Les tests utilisent les 8 PDF d'exemple (`tests/exemples/`) et des réponses simulées de l'API.

## Bibliothèques

- `pypdfium2` : lecture du texte et rendu des pages en image
- `zxing-cpp` : lecture du QR-facture (installée dès maintenant, utilisée au module 2)
- `fastapi` + `uvicorn` : la page web et l'API
- `httpx` : appel à l'API OpenAI
