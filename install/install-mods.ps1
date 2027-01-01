# Downloads mods for Minecraft 1.21.11 (Fabric) into .minecraft\mods.
# ASCII only: Windows PowerShell 5 misreads UTF-8 without BOM.
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$mc = '1.21.11'
$mods = Join-Path $env:APPDATA '.minecraft\mods'
New-Item -ItemType Directory -Force -Path $mods | Out-Null
$ua = @{ 'User-Agent' = 'artem72587/borya-control' }
$failed = @()

function Save-Mod($url, $name) {
    Invoke-WebRequest -Uri $url -OutFile (Join-Path $mods $name) -Headers $ua -UseBasicParsing
    Write-Host "OK  $name"
}

foreach ($slug in 'fabric-api','malilib','litematica','sodium','lithium','dynamic-fps','ferrite-core','entityculling') {
    try {
        $api = "https://api.modrinth.com/v2/project/$slug/version?game_versions=%5B%22$mc%22%5D&loaders=%5B%22fabric%22%5D"
        $versions = Invoke-RestMethod -Uri $api -Headers $ua
        $version = @($versions | Where-Object { $_.version_type -eq 'release' }) + @($versions) | Select-Object -First 1
        $file = @($version.files | Where-Object { $_.primary }) + @($version.files) | Select-Object -First 1
        Save-Mod $file.url $file.filename
    } catch { $failed += $slug; Write-Host "ERR $slug : $_" }
}

try {
    # official Baritone, API jar (the mod calls baritone.api)
    $release = Invoke-RestMethod -Uri 'https://api.github.com/repos/cabaletta/baritone/releases/tags/v1.17.0' -Headers $ua
    $asset = $release.assets | Where-Object { $_.name -like 'baritone-api-fabric*.jar' } | Select-Object -First 1
    if (-not $asset) { throw 'jar not found in release' }
    Save-Mod $asset.browser_download_url $asset.name
} catch { $failed += 'baritone'; Write-Host "ERR baritone : $_" }

if ($failed) { Write-Host "Not installed: $($failed -join ', ')" } else { Write-Host 'All mods installed.' }
Write-Host "Folder: $mods"
Write-Host 'Put borya-control-4.8.0.jar into the same folder.'
