# Déploie (ou met à jour) la version Kubernetes de l'application sur Docker Desktop.
# À lancer depuis le dossier du projet :  powershell -ExecutionPolicy Bypass -File k8s\deployer.ps1
# Ne touche pas à la version Docker (docker compose) ni à ses données.
$ErrorActionPreference = "Stop"
Set-Location (Split-Path $PSScriptRoot -Parent)

if ((kubectl config current-context) -ne "docker-desktop") {
    throw "Le contexte kubectl n'est pas docker-desktop : rien n'est déployé."
}

Write-Host "1/4 Construction de l'image tri-documents:local"
docker build -t tri-documents:local .
if ($LASTEXITCODE -ne 0) { throw "construction de l'image impossible" }

Write-Host "2/4 Espace de noms bf-ia"
kubectl apply -f k8s/namespace.yaml

Write-Host "3/4 Secret bf-ia-secrets depuis .env (les valeurs ne sont pas affichées)"
kubectl create secret generic bf-ia-secrets -n bf-ia --from-env-file=.env --dry-run=client -o yaml |
    kubectl apply -f - | Out-Null

Write-Host "4/4 Application des fichiers Kubernetes"
$avant = kubectl get deployment app -n bf-ia -o jsonpath='{.metadata.generation}' 2>$null
kubectl apply -k .
$apres = kubectl get deployment app -n bf-ia -o jsonpath='{.metadata.generation}'
# anciens services publiés sur toutes les interfaces : remplacés par le tunnel local (k8s/acces-local.ps1)
kubectl delete service app-navigateur n8n-navigateur -n bf-ia --ignore-not-found
# nouvelle image avec le même nom : redémarrage seulement si apply n'a pas déjà remplacé le pod
# (sinon deux nouveaux pods démarreraient l'un après l'autre)
if ($avant -eq $apres) { kubectl rollout restart deployment/app -n bf-ia }
kubectl rollout status deployment/app -n bf-ia --timeout=600s
kubectl get pods,svc -n bf-ia
# Les tunnels se rouvrent tout seuls après le changement de pod : on ne les relance que s'ils ne tournent pas.
# On passe alors par la tâche planifiée, pour qu'ils ne dépendent pas de la fenêtre qui a lancé ce script
# (sinon ils s'arrêtent avec elle, par exemple quand Claude Desktop redémarre).
$tunnels = Get-CimInstance Win32_Process -Filter "Name = 'powershell.exe'" |
    Where-Object { $_.CommandLine -like "*bf-ia-tunnel*" }
$tache = Get-ScheduledTask -TaskName "BF IA - tunnels locaux" -ErrorAction SilentlyContinue
if ($tunnels) {
    Write-Host "Tunnels déjà ouverts : ils suivent le nouveau pod tout seuls."
} elseif ($tache) {
    Start-ScheduledTask -TaskName "BF IA - tunnels locaux"
    Write-Host "Tunnels relancés par la tâche planifiée."
} else {
    & (Join-Path $PSScriptRoot "acces-local.ps1")
}
