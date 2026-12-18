# Ouvre l'accès à la version Kubernetes depuis CE PC seulement (127.0.0.1), par deux tunnels kubectl :
#   site : http://localhost:8002     n8n : http://localhost:5680     Grafana : http://localhost:3001
# Rien n'est ouvert au réseau local. Lancé à chaque ouverture de session par la tâche planifiée
# créée par k8s\tache-tunnels.ps1 ; sinon, à relancer à la main :
#   powershell -ExecutionPolicy Bypass -File k8s\acces-local.ps1
# Les tunnels tournent en arrière-plan (fenêtres cachées) et se rouvrent tout seuls quand l'application
# est mise à jour ou redémarre (vérification toutes les 10 secondes). Pour les fermer : powershell -ExecutionPolicy Bypass -File k8s\acces-local.ps1 -Arreter
param([switch]$Arreter)

$marque = "bf-ia-tunnel"
# arrête les tunnels déjà lancés par ce script
Get-CimInstance Win32_Process -Filter "Name = 'powershell.exe'" |
    Where-Object { $_.CommandLine -like "*$marque*" } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
# arrêter la boucle ne suffit pas : on arrête aussi les kubectl port-forward de bf-ia
Get-CimInstance Win32_Process -Filter "Name = 'kubectl.exe'" |
    Where-Object { $_.CommandLine -like "*port-forward*-n bf-ia*" } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
if ($Arreter) { Write-Host "Tunnels fermés."; return }

$script = Join-Path $PSScriptRoot "tunnel.ps1"
function Lancer($service, $local, $distant) {
    # chaque tunnel est surveillé et rouvert tout seul après une mise à jour de l'app (voir tunnel.ps1)
    Start-Process powershell -WindowStyle Hidden -ArgumentList "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "`"$script`"",
        "-Service", $service, "-Local", $local, "-Distant", $distant, "-Marque", $marque | Out-Null
}

Lancer "app" 8002 8000
Lancer "n8n" 5680 5678
Lancer "grafana" 3001 3000
Start-Sleep -Seconds 4
Write-Host "Site : http://localhost:8002   n8n : http://localhost:5680   Grafana : http://localhost:3001 (ce PC seulement)"
