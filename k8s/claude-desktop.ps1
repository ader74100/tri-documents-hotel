# Branche Claude Desktop sur le serveur MCP de l'application (lecture seule), sur CE PC.
#   powershell -ExecutionPolicy Bypass -File k8s\claude-desktop.ps1
# - crée MCP_JETON dans .env s'il n'existe pas (jeton aléatoire, jamais affiché) ;
# - ajoute « bf-ia-les-creas » dans la configuration de Claude Desktop, classique et Microsoft Store
#   (copie de sauvegarde à côté) ;
# Ensuite : relancer k8s\deployer.ps1 (pour que l'app connaisse le jeton), puis quitter et rouvrir Claude Desktop.
# Il faut Node.js (npx) : Claude Desktop passe par « mcp-remote » pour joindre http://localhost:8002/mcp.
$racine = Split-Path $PSScriptRoot -Parent
$envFichier = Join-Path $racine ".env"
$lignes = if (Test-Path $envFichier) { Get-Content $envFichier } else { @() }
$ligne = $lignes | Where-Object { $_ -match '^MCP_JETON=.+' } | Select-Object -First 1
if (-not $ligne) {
    $octets = New-Object byte[] 32
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($octets)
    $jeton = -join ($octets | ForEach-Object { $_.ToString("x2") })
    Add-Content -Path $envFichier -Value "MCP_JETON=$jeton"
    Write-Host "MCP_JETON ajouté à .env (non affiché)."
} else {
    $jeton = $ligne.Substring("MCP_JETON=".Length).Trim()
}

# Fichiers de configuration possibles : version classique (%APPDATA%\Claude) et version Microsoft Store,
# qui lit %LOCALAPPDATA%\Claude-Data\claude_<id>\claude_desktop_config.json.
$dossiers = @(Join-Path $env:APPDATA "Claude")
$store = Join-Path $env:LOCALAPPDATA "Claude-Data"
if (Test-Path $store) { $dossiers += Get-ChildItem $store -Directory -Filter "claude_*" | ForEach-Object { $_.FullName } }
# chemin complet de npx : Claude Desktop ne voit pas toujours le PATH
$npx = (Get-Command npx.cmd -ErrorAction SilentlyContinue).Source
if (-not $npx) { $npx = "npx" }
$serveur = [pscustomobject]@{
    command = $npx
    args    = @("-y", "mcp-remote", "http://localhost:8002/mcp", "--header", "X-Api-Jeton:`${MCP_JETON}")
    env     = [pscustomobject]@{ MCP_JETON = $jeton }
}
foreach ($dossier in $dossiers) {
    $config = Join-Path $dossier "claude_desktop_config.json"
    New-Item -ItemType Directory -Force -Path $dossier | Out-Null
    if (Test-Path $config) {
        Copy-Item $config "$config.avant-bf-ia" -Force
        $json = Get-Content $config -Raw | ConvertFrom-Json
    } else {
        $json = [pscustomobject]@{}
    }
    if (-not $json.PSObject.Properties["mcpServers"]) {
        $json | Add-Member -NotePropertyName mcpServers -NotePropertyValue ([pscustomobject]@{})
    }
    $json.mcpServers | Add-Member -NotePropertyName "bf-ia-les-creas" -NotePropertyValue $serveur -Force
    # UTF-8 sans BOM : Claude Desktop refuse un fichier qui commence par un BOM
    [System.IO.File]::WriteAllText($config, ($json | ConvertTo-Json -Depth 10), (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "Configuration mise à jour : $config"
}
Write-Host "Claude Desktop : serveur « bf-ia-les-creas » ajouté. Relancez k8s\deployer.ps1, puis quittez et rouvrez Claude Desktop."
