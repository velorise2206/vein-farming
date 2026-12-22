[CmdletBinding()]
param(
    [switch]$Clean,
    [switch]$SkipTests,
    [string[]]$Targets = @(
        '1.20.1', '1.21.1', '1.21.11', '26.1', '26.2', '26.3', '26.4',
        '1.21.1-neoforge', '1.21.11-neoforge', '26.1-neoforge', '26.2-neoforge', '26.3-neoforge', '26.4-neoforge',
        '1.20.1-forge', '1.21.1-forge', '1.21.11-forge', '26.1-forge', '26.2-forge', '26.3-forge', '26.4-forge'
    )
)

$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$WorkspaceParent = Split-Path -Parent $Root.TrimEnd('\', '/')
$OutDir = Join-Path (Join-Path $WorkspaceParent 'mods') 'vein_farming'
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Resolve-Jdk {
    param(
        [string]$EnvVar,
        [string[]]$Patterns
    )
    $val = [Environment]::GetEnvironmentVariable($EnvVar)
    if ($val -and (Test-Path (Join-Path $val 'bin\java.exe'))) { return $val }
    foreach ($pat in $Patterns) {
        $match = Get-ChildItem -Path $pat -Directory -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending |
            Select-Object -First 1
        if ($match -and (Test-Path (Join-Path $match.FullName 'bin\java.exe'))) {
            return $match.FullName
        }
    }
    return $null
}

$jdk25 = Resolve-Jdk 'JAVA25_HOME' @(
    'C:\Program Files\Eclipse Adoptium\jdk-25*',
    'C:\Program Files\Java\jdk-25*',
    'C:\Program Files\Microsoft\jdk-25*',
    'C:\Program Files\Zulu\zulu-25*',
    'C:\Program Files\Amazon Corretto\jdk25*',
    "$env:LOCALAPPDATA\Programs\Eclipse Adoptium\jdk-25*",
    "$env:USERPROFILE\.jdks\*25*"
)
if (-not $jdk25) { throw 'Missing JDK 25. Set JAVA25_HOME or install JDK 25.' }

$jdk8 = Resolve-Jdk 'JDK8' @(
    'C:\Program Files\Eclipse Adoptium\jdk-8*',
    'C:\Program Files\Zulu\zulu-8*',
    'C:\Program Files\Java\jdk1.8*',
    "$env:USERPROFILE\.jdks\*8*"
)

$origJavaHome = $env:JAVA_HOME
$origPath = $env:PATH
$origJdk8 = $env:JDK8

Write-Host "=== Building $($Targets.Count) Vein Farming Stonecutter ports with $jdk25 ===" -ForegroundColor Cyan
if ($jdk8) {
    $env:JDK8 = $jdk8
    Write-Host "Using JDK8 for ForgeGradle 7: $jdk8" -ForegroundColor DarkCyan
}

Push-Location $Root
try {
    $env:JAVA_HOME = $jdk25
    $env:PATH = "$jdk25\bin;$origPath"
    if (-not $SkipTests) {
        Write-Host "Running JUnit 5 unit tests (:26.3:test)..." -ForegroundColor Yellow
        & .\gradlew.bat :26.3:test --console=plain
        if ($LASTEXITCODE -ne 0) { throw "Unit tests failed with exit code $LASTEXITCODE" }
    }
    $tasks = [System.Collections.Generic.List[string]]::new()
    foreach ($t in $Targets) {
        if ($Clean) { $tasks.Add(":${t}:clean") }
        $tasks.Add(":${t}:build")
    }
    & .\gradlew.bat --continue @tasks
    if ($LASTEXITCODE -ne 0) { throw "Stonecutter build failed with exit code $LASTEXITCODE" }
} finally {
    $env:JAVA_HOME = $origJavaHome
    $env:PATH = $origPath
    $env:JDK8 = $origJdk8
    Pop-Location
}

$copiedJars = [System.Collections.Generic.List[System.IO.FileInfo]]::new()
$buildResults = [System.Collections.Generic.List[PSCustomObject]]::new()

foreach ($t in $Targets) {
    $libsDir = Join-Path $Root "versions\$t\build\libs"
    $jar = Get-ChildItem -Path (Join-Path $libsDir 'vein_farming-*.jar') -ErrorAction SilentlyContinue | Where-Object {
        $_.Name -notmatch '(-sources|-dev|-javadoc|-slim|-plain)\.jar$'
    } | Sort-Object LastWriteTime -Descending | Select-Object -First 1

    if (-not $jar) {
        throw "No release JAR found in $libsDir"
    }
    $copiedJars.Add($jar)
}

# Remove stale older jars when performing a full multi-target build
if ($Targets.Count -ge 18) {
    $keepNames = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($jar in $copiedJars) { [void]$keepNames.Add($jar.Name) }
    Get-ChildItem -Path $OutDir -Filter 'vein_farming*.jar' -File -ErrorAction SilentlyContinue | Where-Object {
        -not $keepNames.Contains($_.Name)
    } | Remove-Item -Force
}

for ($i = 0; $i -lt $Targets.Count; $i++) {
    $t = $Targets[$i]
    $jar = $copiedJars[$i]
    Copy-Item $jar.FullName -Destination $OutDir -Force
    Write-Host "[OK] Copied $($jar.Name) -> $OutDir" -ForegroundColor Green
    $buildResults.Add([PSCustomObject]@{
        Target = $t
        Jar    = $jar.Name
        SizeKB = [math]::Round($jar.Length / 1KB, 1)
        Status = 'OK'
    })

    if ($t -eq '1.21.1-neoforge') {
        $gameModsDir = 'C:\Users\hunga\AppData\Roaming\.minecraft\versions\neoforge 1.21.1\mods'
        if (Test-Path $gameModsDir) {
            Get-ChildItem -Path $gameModsDir -Filter 'vein_farming*.jar' | Remove-Item -Force
            Copy-Item -Path $jar.FullName -Destination $gameModsDir -Force
            Write-Host "[DEPLOYED] $t -> $gameModsDir\$($jar.Name)" -ForegroundColor Green
        }
    }
}

Write-Host "`nAll $($Targets.Count) Vein Farming builds completed! Output: $OutDir" -ForegroundColor Green
$buildResults | Format-Table -AutoSize
