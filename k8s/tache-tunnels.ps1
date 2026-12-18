# Crée (ou supprime) une tâche planifiée Windows qui ouvre les tunnels (k8s\acces-local.ps1)
# à chaque ouverture de session : site 8002, n8n 5680 et Grafana 3001 restent limités à ce PC.
#   powershell -ExecutionPolicy Bypass -File k8s\tache-tunnels.ps1            (créer et lancer)
#   powershell -ExecutionPolicy Bypass -File k8s\tache-tunnels.ps1 -Supprimer (supprimer)
# Seuls les tunnels démarrent tout seuls ; les conteneurs, eux, ne sont pas relancés automatiquement.
param([switch]$Supprimer)
$nom = "BF IA - tunnels locaux"
if ($Supprimer) {
    Unregister-ScheduledTask -TaskName $nom -Confirm:$false -ErrorAction SilentlyContinue
    Write-Host "Tâche « $nom » supprimée."
    return
}
$script = Join-Path $PSScriptRoot "acces-local.ps1"
$action = New-ScheduledTaskAction -Execute "powershell.exe" `
    -Argument "-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$script`"" `
    -WorkingDirectory (Split-Path $PSScriptRoot -Parent)
# 1 minute après l'ouverture de session : Docker Desktop et Kubernetes ont le temps de démarrer
# (les tunnels réessaient de toute façon toutes les 10 secondes)
$declencheur = New-ScheduledTaskTrigger -AtLogOn -User "$env:USERDOMAIN\$env:USERNAME"
$declencheur.Delay = "PT1M"
$reglages = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
    -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew
$principal = New-ScheduledTaskPrincipal -UserId "$env:USERDOMAIN\$env:USERNAME" -LogonType Interactive -RunLevel Limited
Register-ScheduledTask -TaskName $nom -Action $action -Trigger $declencheur -Settings $reglages `
    -Principal $principal -Description "Ouvre les tunnels kubectl de BF IA Les Creas (127.0.0.1 seulement)" -Force | Out-Null
Start-ScheduledTask -TaskName $nom
Write-Host "Tâche « $nom » créée et lancée : les tunnels s'ouvriront à chaque ouverture de session."
