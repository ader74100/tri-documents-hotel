# Prospection des hôtels

Petite app **séparée** du site BF IA Les Creas : l'agent qui démarche les hôtels pour proposer
le service de tri des documents. Elle a sa propre base (fichier H2 dans le volume `prospection-donnees`)
et son propre compte. Elle ne lit ni n'écrit rien dans la base de l'hôtel.

**Règle d'or : l'agent prépare, vous décidez.** Aucun e-mail ne part sans votre clic, message par message.

Conception complète (cadre légal LCD / nLPD, parcours, plan) : voir le document de conception partagé dans le projet.

## Étapes

| Étape | Contenu | État |
|---|---|---|
| 1. Fichier des prospects | liste des hôtels, ajout à la main, import CSV, statuts, STOP et « ne plus contacter » | **en validation** |
| 2. Lire un hôtel | Claude lit le site public d'un hôtel, remplit sa fiche, donne un score | à faire |
| 3. Trouver des hôtels | Claude cherche des hôtels d'une région selon le ciblage, vous cochez | à faire |
| 4. Brouillon et envoi | e-mail personnalisé, relu et envoyé par vous, 10 par jour au plus | à faire |
| 5. Suivi | relance unique à J+10 (à valider), compteurs | à faire |

## Lancer

```
cd prospection
copy .env.example .env      (puis remplir PROSPECTION_UTILISATEUR et PROSPECTION_MOT_DE_PASSE)
docker compose up -d --build
```

Puis ouvrir http://localhost:8010 (votre PC seulement).

## Étape 1 : le fichier des prospects

- **Ajouter un hôtel** : nom (obligatoire), ville, canton, langue, site, adresse e-mail **publiée** par l'hôtel,
  chambres, restaurant, note. Seulement des informations publiques de l'hôtel, pas de nom de personne (nLPD).
- **Importer un CSV** (UTF-8, `;` ou `,`), première ligne :
  `nom;ville;canton;langue;site;courriel;chambres;restaurant;note`. Exemple : `exemples/hotels-exemple.csv`.
  Chaque ligne est traitée seule ; les doublons (même domaine, ou même nom et ville) et les hôtels bloqués sont ignorés.
- **Statuts** : à étudier, retenu, écarté, contacté, intéressé, pas intéressé, clos.
- **STOP** : la fiche est effacée (droit d'opposition) et le domaine et l'adresse de l'hôtel entrent dans
  « ne plus contacter ». Cette liste n'est jamais vidée : l'hôtel ne peut plus être ajouté, ni à la main ni par import,
  même avec une autre adresse du même domaine.

## Tests

`mvn test` (base H2 en mémoire, aucun appel réseau).
