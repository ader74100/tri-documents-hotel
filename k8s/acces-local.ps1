# Ouvre l'accès à la version Kubernetes depuis CE PC seulement (127.0.0.1), par deux tunnels kubectl :
#   site : http://localhost:8002     n8n : http://localhost:5680     Grafana : http://localhost:3001
# Rien n'est ouvert au réseau local. À relancer après chaque redémarrage du PC :
#   powershell -ExecutionPolicy Bypass -File k8s\acces-local.ps1
# Les tunnels tournent en arrière-plan (fenêtres cachées) et se rouvrent tout seuls si l'application
# redémarre. Pour les fermer : powershell -ExecutionPolicy Bypass -File k8s\acces-local.ps1 -Arreter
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

function Lancer($service, $local, $distant) {
    # boucle : si le tunnel tombe (pod redémarré), il est rouvert après 2 secondes
    $boucle = "`$null = '$marque'; while (`$true) { kubectl port-forward --address 127.0.0.1 -n bf-ia service/$service ${local}:${distant}; Start-Sleep -Seconds 2 }"
    Start-Process powershell -WindowStyle Hidden -ArgumentList "-NoProfile", "-Command", $boucle | Out-Null
}

Lancer "app" 8002 8000
Lancer "n8n" 5680 5678
Lancer "grafana" 3001 3000
Start-Sleep -Seconds 4
Write-Host "Site : http://localhost:8002   n8n : http://localhost:5680   Grafana : http://localhost:3001 (ce PC seulement)"
