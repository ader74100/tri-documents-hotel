# Un tunnel kubectl vers un service de bf-ia, sur 127.0.0.1 seulement, lancé par acces-local.ps1.
# kubectl port-forward reste accroché à un pod précis : quand une mise à jour remplace ce pod, le tunnel
# ne répond plus mais kubectl ne s'arrête pas. On le surveille donc toutes les 10 secondes et on le
# relance dès que le site ne répond plus.
param([string]$Service, [int]$Local, [int]$Distant, [string]$Marque)

function Repond($port) {
    try {
        $req = [System.Net.HttpWebRequest]::Create("http://127.0.0.1:$port/")
        $req.AllowAutoRedirect = $false
        $req.Timeout = 5000
        $rep = $req.GetResponse(); $rep.Close(); return $true
    } catch [System.Net.WebException] {
        # une réponse HTTP (même 302, 401 ou 404) prouve que le tunnel fonctionne
        if ($_.Exception.Response) { $_.Exception.Response.Close(); return $true }
        return $false
    } catch { return $false }
}

while ($true) {
    $kubectl = Start-Process kubectl -WindowStyle Hidden -PassThru -ArgumentList `
        "port-forward", "--address", "127.0.0.1", "-n", "bf-ia", "service/$Service", "${Local}:${Distant}"
    Start-Sleep -Seconds 5
    # Sur un PC chargé (sortie de veille, antivirus), un nouveau tunnel peut mettre plus d'une minute
    # à répondre : tant qu'il n'a jamais répondu, on lui laisse 90 secondes avant de le relancer.
    # Ensuite, deux échecs de suite suffisent (pod remplacé par une mise à jour).
    $debut = Get-Date
    $aRepondu = $false
    $echecs = 0
    while (-not $kubectl.HasExited) {
        if (Repond $Local) { $echecs = 0; $aRepondu = $true } else { $echecs++ }
        $trop = if ($aRepondu) { $echecs -ge 2 } else { ((Get-Date) - $debut).TotalSeconds -ge 90 }
        if ($trop) { Stop-Process -Id $kubectl.Id -Force -ErrorAction SilentlyContinue; break }
        Start-Sleep -Seconds 10
    }
    Start-Sleep -Seconds 2
}
