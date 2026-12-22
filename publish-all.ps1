[CmdletBinding()]
param(
    [switch]$DryRun,
    [ValidateSet('release', 'beta', 'alpha')]
    [string]$ReleaseType = 'release',
    [string]$ProjectId = '1734617',
    [string]$ChangelogPath = '',
    [string[]]$Targets = @()
)

$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$WorkspaceParent = Split-Path -Parent $Root.TrimEnd('\', '/')
$ModsDir = Join-Path (Join-Path $WorkspaceParent 'mods') 'vein_farming'

# Read mod_version from gradle.properties
$gradleProps = @{}
Get-Content (Join-Path $Root 'gradle.properties') | ForEach-Object {
    if ($_ -match '^\s*([^#=\s]+)\s*=\s*(.*)$') {
        $gradleProps[$matches[1]] = $matches[2].Trim()
    }
}
$ModVersion = $gradleProps['mod_version']
if (-not $ModVersion) { throw 'Could not read mod_version from gradle.properties' }

# Exact definition of all 20 Vein Farming Stonecutter ports
$AllPorts = @(
    # Fabric (7)
    @{ Target = '1.20.1';           Loader = 'fabric';   Label = '1.20.1';  GameVersions = @('1.20.1');                  Java = 'Java 17'; Loaders = @('Fabric') },
    @{ Target = '1.21.1';           Loader = 'fabric';   Label = '1.21.1';  GameVersions = @('1.21.1');                  Java = 'Java 21'; Loaders = @('Fabric') },
    @{ Target = '1.21.11';          Loader = 'fabric';   Label = '1.21.11'; GameVersions = @('1.21.11');                 Java = 'Java 21'; Loaders = @('Fabric') },
    @{ Target = '26.1';             Loader = 'fabric';   Label = '26.1';    GameVersions = @('26.1', '26.1.1', '26.1.2'); Java = 'Java 25'; Loaders = @('Fabric') },
    @{ Target = '26.2';             Loader = 'fabric';   Label = '26.2';    GameVersions = @('26.2');                    Java = 'Java 25'; Loaders = @('Fabric') },
    @{ Target = '26.3';             Loader = 'fabric';   Label = '26.3';    GameVersions = @('26.3');                    Java = 'Java 25'; Loaders = @('Fabric') },
    @{ Target = '26.4';             Loader = 'fabric';   Label = '26.4';    GameVersions = @('26.4', '26.4.1');          Java = 'Java 25'; Loaders = @('Fabric') },
    # NeoForge (6)
    @{ Target = '1.21.1-neoforge';  Loader = 'neoforge'; Label = '1.21.1';  GameVersions = @('1.21.1');                  Java = 'Java 21'; Loaders = @('NeoForge') },
    @{ Target = '1.21.11-neoforge'; Loader = 'neoforge'; Label = '1.21.11'; GameVersions = @('1.21.11');                 Java = 'Java 21'; Loaders = @('NeoForge') },
    @{ Target = '26.1-neoforge';    Loader = 'neoforge'; Label = '26.1.2';  GameVersions = @('26.1', '26.1.1', '26.1.2'); Java = 'Java 25'; Loaders = @('NeoForge') },
    @{ Target = '26.2-neoforge';    Loader = 'neoforge'; Label = '26.2';    GameVersions = @('26.2');                    Java = 'Java 25'; Loaders = @('NeoForge') },
    @{ Target = '26.3-neoforge';    Loader = 'neoforge'; Label = '26.3';    GameVersions = @('26.3');                    Java = 'Java 25'; Loaders = @('NeoForge') },
    @{ Target = '26.4-neoforge';    Loader = 'neoforge'; Label = '26.4';    GameVersions = @('26.4', '26.4.1');          Java = 'Java 25'; Loaders = @('NeoForge') },
    # Forge (7) — 1.20.1 Forge JAR is also compatible with NeoForge 1.20.1
    @{ Target = '1.20.1-forge';     Loader = 'forge';    Label = '1.20.1';  GameVersions = @('1.20.1');                  Java = 'Java 17'; Loaders = @('Forge', 'NeoForge') },
    @{ Target = '1.21.1-forge';     Loader = 'forge';    Label = '1.21.1';  GameVersions = @('1.21.1');                  Java = 'Java 21'; Loaders = @('Forge') },
    @{ Target = '1.21.11-forge';    Loader = 'forge';    Label = '1.21.11'; GameVersions = @('1.21.11');                 Java = 'Java 21'; Loaders = @('Forge') },
    @{ Target = '26.1-forge';       Loader = 'forge';    Label = '26.1.2';  GameVersions = @('26.1', '26.1.1', '26.1.2'); Java = 'Java 25'; Loaders = @('Forge') },
    @{ Target = '26.2-forge';       Loader = 'forge';    Label = '26.2';    GameVersions = @('26.2');                    Java = 'Java 25'; Loaders = @('Forge') },
    @{ Target = '26.3-forge';       Loader = 'forge';    Label = '26.3';    GameVersions = @('26.3');                    Java = 'Java 25'; Loaders = @('Forge') },
    @{ Target = '26.4-forge';       Loader = 'forge';    Label = '26.4';    GameVersions = @('26.4', '26.4.1');          Java = 'Java 25'; Loaders = @('Forge') }
)

if ($Targets -and $Targets.Count -gt 0) {
    $selected = @($AllPorts | Where-Object { $Targets -contains $_.Target })
    if ($selected.Count -ne $Targets.Count) {
        $known = $AllPorts | ForEach-Object { $_.Target }
        $unknown = $Targets | Where-Object { $known -notcontains $_ }
        throw "Unknown target(s): $($unknown -join ', ')"
    }
} else {
    $selected = $AllPorts
}

# Verify every single expected JAR exists before uploading anything
$plan = @()
$missing = @()
foreach ($p in $selected) {
    $jarName = "vein_farming-$ModVersion+$($p.Loader)-$($p.Label).jar"
    $jarPath = Join-Path $ModsDir $jarName
    if (-not (Test-Path $jarPath)) {
        $missing += $jarName
    } else {
        $plan += [PSCustomObject]@{
            Port    = $p
            JarName = $jarName
            JarPath = $jarPath
            SizeKB  = [math]::Round((Get-Item $jarPath).Length / 1KB, 1)
        }
    }
}

if ($missing.Count -gt 0) {
    throw "Missing $($missing.Count) JAR(s) in ${ModsDir}:`n  - $($missing -join "`n  - ")"
}

# Extract changelog: explicit file OR latest section from CHANGELOG.md
if ($ChangelogPath) {
    if (-not (Test-Path $ChangelogPath)) { throw "Changelog file not found: $ChangelogPath" }
    $Changelog = (Get-Content $ChangelogPath -Raw -Encoding UTF8).Trim()
} else {
    $clFile = Join-Path $Root 'CHANGELOG.md'
    $rawCl = Get-Content $clFile -Raw -Encoding UTF8
    if ($rawCl -match "(?s)(## \[$([regex]::Escape($ModVersion))\].*?)(?=\r?\n---\r?\n|\r?\n## \[|\z)") {
        $Changelog = $matches[1].Trim()
    } else {
        $Changelog = "Release v$ModVersion"
    }
}

Write-Host "=== Vein Farming CurseForge Publisher (v$ModVersion, Project $ProjectId) ===" -ForegroundColor Cyan
Write-Host "Ports selected : $($plan.Count) / $($AllPorts.Count)" -ForegroundColor Cyan
Write-Host "Release type   : $ReleaseType" -ForegroundColor Cyan
Write-Host "Changelog size : $($Changelog.Length) chars" -ForegroundColor Cyan
Write-Host "DryRun         : $DryRun" -ForegroundColor Cyan
Write-Host ""

$plan | ForEach-Object {
    [PSCustomObject]@{
        Target       = $_.Port.Target
        Jar          = $_.JarName
        SizeKB       = $_.SizeKB
        Loaders      = ($_.Port.Loaders -join ',')
        GameVersions = ($_.Port.GameVersions -join ',')
        Java         = $_.Port.Java
    }
} | Format-Table -AutoSize

if ($DryRun) {
    Write-Host "[DRY RUN] All $($plan.Count) JARs verified. No files uploaded." -ForegroundColor Yellow
    Write-Host "Tip: run without -DryRun after setting CURSEFORGE_TOKEN." -ForegroundColor DarkGray
    exit 0
}

$token = $env:CURSEFORGE_TOKEN
if (-not $token) {
    $token = [Environment]::GetEnvironmentVariable('CURSEFORGE_TOKEN', 'User')
}
if (-not $token) {
    throw 'Missing CURSEFORGE_TOKEN environment variable. Run: setx CURSEFORGE_TOKEN "your_token" and reopen PowerShell.'
}

# Fetch live CurseForge game version IDs (gameVersionTypeIDs relevant to Minecraft Java)
Write-Host "Fetching CurseForge game version IDs..." -ForegroundColor DarkCyan
$versionsJson = & curl.exe -sSL -H "X-Api-Token: $token" "https://minecraft.curseforge.com/api/game/versions"
if ($LASTEXITCODE -ne 0 -or -not $versionsJson) {
    throw 'Failed to fetch CurseForge game versions API.'
}
$cfVersions = $versionsJson | ConvertFrom-Json
if ($cfVersions -isnot [System.Array]) {
    throw "Unexpected CurseForge versions API response: $versionsJson"
}

$versionMap = @{}
foreach ($v in $cfVersions) {
    # Prefer the latest matching entry per name only if not already set; store list of IDs by name
    if (-not $versionMap.ContainsKey($v.name)) {
        $versionMap[$v.name] = [System.Collections.Generic.List[object]]::new()
    }
    $versionMap[$v.name].Add($v)
}

function Resolve-CfVersionId {
    param([string]$Name, [switch]$Optional)
    if (-not $versionMap.ContainsKey($Name)) {
        if ($Optional) { return $null }
        throw "CurseForge game version tag not found: '$Name'"
    }
    # If multiple types share the same name, prefer Minecraft version types (73242=1.20, 77784=1.21, 90730+=26.x)
    # or exact first match for loaders/env/java
    $items = $versionMap[$Name]
    return [int]$items[0].id
}

$relations = @{
    projects = @(
        @{ slug = 'ftb-ultimine-forge'; type = 'optionalDependency' },
        @{ slug = 'liteminer';          type = 'optionalDependency' }
    )
}

$results = @()
foreach ($item in $plan) {
    $p = $item.Port
    $ids = [System.Collections.Generic.List[int]]::new()
    foreach ($gv in $p.GameVersions) {
        $id = Resolve-CfVersionId -Name $gv -Optional:($gv -eq '26.4.1')
        if ($null -ne $id) { $ids.Add($id) }
    }
    foreach ($ldr in $p.Loaders) {
        $ids.Add((Resolve-CfVersionId -Name $ldr))
    }
    $ids.Add((Resolve-CfVersionId -Name 'Client'))
    $ids.Add((Resolve-CfVersionId -Name 'Server'))
    $ids.Add((Resolve-CfVersionId -Name $p.Java))

    $meta = @{
        changelog     = $Changelog
        changelogType = 'markdown'
        displayName   = $item.JarName
        gameVersions  = ($ids | Select-Object -Unique)
        releaseType   = $ReleaseType
        relations     = $relations
    } | ConvertTo-Json -Depth 6 -Compress

    $metaFile = [System.IO.Path]::GetTempFileName()
    try {
        [System.IO.File]::WriteAllText($metaFile, $meta, [System.Text.UTF8Encoding]::new($false))
        Write-Host "Uploading $($item.JarName)..." -NoNewline
        $resp = & curl.exe -sSL -w "`n%{http_code}" `
            -H "X-Api-Token: $token" `
            -F "metadata=<$metaFile;type=application/json" `
            -F "file=@$($item.JarPath)" `
            "https://minecraft.curseforge.com/api/projects/$ProjectId/upload-file"
        $lines = $resp -split "`r?`n"
        $httpCode = $lines[-1]
        $body = ($lines[0..($lines.Count - 2)] -join "`n").Trim()

        if ($httpCode -eq '200') {
            $parsed = $body | ConvertFrom-Json
            Write-Host " OK (fileId=$($parsed.id))" -ForegroundColor Green
            $results += [PSCustomObject]@{ Jar = $item.JarName; Status = 'OK'; FileId = $parsed.id }
        } else {
            Write-Host " FAILED (HTTP $httpCode): $body" -ForegroundColor Red
            $results += [PSCustomObject]@{ Jar = $item.JarName; Status = "FAIL ($httpCode)"; FileId = '' }
        }
    } finally {
        Remove-Item $metaFile -Force -ErrorAction SilentlyContinue
    }
}

Write-Host "`n=== Upload Summary ===" -ForegroundColor Cyan
$results | Format-Table -AutoSize
$failed = @($results | Where-Object { $_.Status -ne 'OK' })
if ($failed.Count -gt 0) {
    throw "$($failed.Count) upload(s) failed!"
}
Write-Host "All $($results.Count) files uploaded to CurseForge!" -ForegroundColor Green
