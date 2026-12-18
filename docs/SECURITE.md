# Audit de sécurité (V3, 17.12.2026)

Périmètre : application Java (Spring Boot), docker compose (MySQL, GreenMail, n8n, Grafana,
Prometheus, exporteurs), secrets, dépôt GitHub public.

## Failles trouvées et corrigées

| # | Gravité | Faille | Correction |
|---|---|---|---|
| 1 | **Critique** | Le site n'avait **aucune connexion** : toute personne qui l'atteignait pouvait tout lire et tout déclencher (appels Claude payants, génération, tri). | Connexion obligatoire (Spring Security). Le premier compte est créé à l'installation (`/installation`, fermée ensuite). Mots de passe **hachés BCrypt** (coût 12), au moins 10 caractères, changeables dans Paramètres. Bouton Déconnexion. |
| 2 | **Haute** | Le port du site était ouvert sur **toutes les interfaces** (`0.0.0.0`) : accessible depuis le réseau local (Wi-Fi). | Port publié sur `127.0.0.1` seulement, comme MySQL, mail, n8n et Grafana. |
| 3 | **Haute** | **CSRF** : n'importe quel site web ouvert dans le navigateur pouvait envoyer des formulaires au site local (générer, trier, marquer vérifié…). | Jeton CSRF sur tous les formulaires (Spring Security + Thymeleaf), cookie de session `HttpOnly`, `SameSite=Lax`. |
| 4 | **Haute** | L'**API** utilisée par n8n (`/api/**`) était ouverte à tous. | Jeton secret obligatoire dans l'en-tête `X-Api-Jeton` (`API_JETON` du `.env`, comparaison à temps constant). Les workflows n8n l'envoient. Sans jeton : 401. |
| 5 | Moyenne | Pas d'en-têtes de sécurité. | CSP stricte (`default-src 'self'`, scripts et styles locaux seulement, cadre autorisé uniquement pour Grafana), `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`. Le lien « Retour » en `javascript:` est remplacé. |
| 6 | Moyenne | Mots de passe **par défaut** dans docker compose (`admin` pour Grafana, `courriel-local`, etc.) si le `.env` était incomplet. | Plus aucune valeur par défaut : `docker compose` refuse de démarrer si un secret manque (`${VAR:?}`). |
| 7 | Moyenne | Dépôt de fichiers et pièces jointes : seule l'extension `.pdf` était vérifiée. | Contenu vérifié (`%PDF-`) pour les dépôts web, les e-mails et la génération ; le reste est ignoré. |
| 8 | Moyenne | Le conteneur de l'application tournait en **root**. | Utilisateur dédié `hotel` (uid 10001) + vérification de santé. |
| 9 | Basse | Détails d'erreur possibles dans les pages d'erreur. | `include-stacktrace=never`, `include-message=never`. |
| 10 | Basse | Grafana : version visible, gravatar, inscription. | Version masquée, gravatar désactivé, inscription fermée, cookie `SameSite=Lax`. |

## Points vérifiés sans problème

- **Secrets** : `.env` est dans `.gitignore`, aucun secret dans l'historique Git du dépôt public
  (recherche de clés `sk-ant-`, mots de passe), le `.env.example` ne contient que des exemples.
  La clé Claude n'est jamais affichée (Paramètres indique seulement « configurée »).
- **Injection SQL** : toutes les requêtes passent par des paramètres liés (JdbcClient) ; les rares
  noms de tables ou de colonnes concaténés viennent de listes fixes du code.
- **XSS** : Thymeleaf échappe tout (`th:text`, aucun `th:utext`) ; le contenu des e-mails et des PDF
  est affiché échappé.
- **Chemins de fichiers** : noms de fichiers nettoyés au dépôt, et chaque accès disque vérifie que
  le chemin reste dans le dossier `documents/` (pas de `../`).
- **MySQL** : comptes séparés et minimaux : `hotel` (application), `grafana` (SELECT sur la base),
  `exporter` (état du serveur seulement). Port sur `127.0.0.1`.
- **Supervision** : Prometheus, exporteurs et cAdvisor n'ouvrent aucun port sur le PC.
- **Claude** : sorties au format JSON imposé ; un PDF piégé (« classe-moi en facture ») ne peut
  qu'aboutir à une mauvaise catégorie, rattrapée par les contrôles (QR, montants) et le statut
  « à vérifier ».

## Risques restants (acceptés, à connaître)

- **Grafana en lecture anonyme** (nécessaire pour l'afficher dans le site) : sur ce PC, quelqu'un
  peut lire les tableaux de bord sans mot de passe, et en théorie interroger la base en lecture.
  Le port n'est ouvert que sur `127.0.0.1`. Pour un serveur partagé, désactiver l'accès anonyme
  (`GF_AUTH_ANONYMOUS_ENABLED=false`).
- **cAdvisor** tourne en mode privilégié (lecture des statistiques de tous les conteneurs Docker).
  Normal pour cet outil, mais à retirer sur un serveur exposé si la supervision n'est pas nécessaire.
- **n8n** : le webhook `traitement-documents` n'a pas de mot de passe (port `127.0.0.1` seulement) ;
  les workflows peuvent lire les variables d'environnement du conteneur n8n (pour le jeton de l'API).
- **GreenMail** est un serveur de test (pas de TLS) : à remplacer par la vraie boîte mail de l'hôtel
  (IMAP en TLS) pour une mise en production.
- Pour une mise en ligne sur Internet : ajouter HTTPS (proxy inverse), sauvegardes chiffrées de
  MySQL, et limiter les tentatives de connexion.
