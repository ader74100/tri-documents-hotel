# Version Kubernetes (Docker Desktop, sur le PC)

La version Kubernetes tourne à côté de la version Docker, sur d'autres ports, tant qu'on la valide :

| | Docker (docker compose) | Kubernetes |
|---|---|---|
| Site | http://localhost:8001 | http://localhost:8002 |
| n8n | http://localhost:5679 | http://localhost:5680 |
| Grafana | http://localhost:3001 | http://localhost:3001 |
| MySQL, mail, Prometheus | ports 3307, 3025, 3143 | dans le cluster seulement |

Tout est dans l'espace de noms `bf-ia`. Les ports 8002 (site), 5680 (n8n) et 3001 (Grafana) sont ouverts sur ce PC seulement
(127.0.0.1), par des tunnels kubectl surveillés (k8s/tunnel.ps1) qui se rouvrent tout seuls après une mise à jour : rien n'est joignable depuis le réseau local.

## Accès au site et à n8n (après chaque redémarrage du PC)

```powershell
powershell -ExecutionPolicy Bypass -File k8s\acces-local.ps1            # ouvrir
powershell -ExecutionPolicy Bypass -File k8s\acces-local.ps1 -Arreter   # fermer
```

## Déployer ou mettre à jour

```powershell
powershell -ExecutionPolicy Bypass -File k8s\deployer.ps1
```

Le script construit l'image `tri-documents:local`, crée le secret `bf-ia-secrets` à partir de `.env`
(jamais écrit dans le dépôt), applique `kustomization.yaml` puis redémarre l'application sans coupure.

## Ce que Kubernetes apporte ici

- **Relance automatique** : si l'application, MySQL, n8n ou le mail ne répondent plus (sondes de vie), Kubernetes les redémarre.
- **Mise à jour sans coupure** : la nouvelle version de l'application démarre et doit être prête avant que l'ancienne s'arrête.
- **Données gardées** : base, documents, sauvegardes et n8n sont sur des volumes (PVC) qui survivent aux pods.

Limites, sur un seul PC : si le PC ou Docker Desktop s'arrête, tout s'arrête. L'application tourne en une seule
copie, parce que le dossier des documents et le suivi en direct ne sont pas encore partagés entre plusieurs copies.
La vraie haute disponibilité demande plusieurs machines (plusieurs nœuds), un stockage partagé et une base répliquée.

## Commandes utiles

```powershell
kubectl get pods -n bf-ia                 # état
kubectl logs deployment/app -n bf-ia      # journal de l'application
kubectl rollout undo deployment/app -n bf-ia   # revenir à la version précédente
```

Ne jamais supprimer l'espace de noms ni les PVC : ce sont les données.

## Supervision

Prometheus, mysqld-exporter, blackbox-exporter et Grafana tournent aussi dans `bf-ia`. Les mesures CPU,
mémoire et réseau des conteneurs viennent de cAdvisor intégré au nœud Kubernetes (lu par l'API, en lecture seule),
avec les mêmes étiquettes que dans Docker : le tableau de bord « Technique » est le même.

## Serveur MCP pour Claude Desktop (lecture seule)

L'application expose `http://localhost:8002/mcp` (protocole MCP, protégé par le jeton `MCP_JETON` de `.env`).
Outils : rechercher_documents, lire_document, documents_a_verifier, totaux_par_fournisseur, statistiques, regles_actives.
Aucun outil n'écrit dans la base ni n'appelle Claude.

```
powershell -ExecutionPolicy Bypass -File k8s\claude-desktop.ps1   # crée le jeton et branche Claude Desktop
powershell -ExecutionPolicy Bypass -File k8s\deployer.ps1         # l'app prend le jeton
```
Puis quitter et rouvrir Claude Desktop. Il faut Node.js (`npx`).

## Agent n8n « Assistant BF IA »

Workflow `n8n/assistant-agent.json`, importé au démarrage de n8n : un chat (bouton « Open chat » dans n8n,
http://localhost:5680) relié à un nœud AI Agent, au modèle Claude et aux outils en lecture seule du
serveur MCP de l'application (http://app:8000/mcp). Les identifiants « Jeton MCP application » et
« Claude (clé de l'application) » sont recréés à chaque démarrage depuis MCP_JETON et ANTHROPIC_API_KEY
du secret ; ils ne sont jamais écrits dans le dépôt. Chaque question est un appel Claude payant.
