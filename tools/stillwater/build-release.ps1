<#
.SYNOPSIS
  Builds Stillwater TV and signs it with its own key.
.DESCRIPTION
  The first versions were signed with the debug key of one computer. The lineage lets Android 9 and newer accept the new
  key as an update, so nothing has to be reinstalled. Older versions of Android keep using the previous key.

  The key folder isn't a part of the project. It contains stillwater.p12, signing.properties (alias, password),
  lineage.bin and previous-debug.keystore. Never commit it.
.EXAMPLE
  ./tools/stillwater/build-release.ps1 -JavaHome C:\jdk-17
.EXAMPLE
  ./tools/stillwater/build-release.ps1 -SkipBuild -BuildType debug    # signs the files of the last debug build
#>
param(
    [string]$KeyFolder = (Join-Path $HOME 'StillwaterTV-signing'),
    [string]$JavaHome = $env:JAVA_HOME,
    [ValidateSet('release', 'debug')][string]$BuildType = 'release',
    [string]$ProjectFolder = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path,
    [string]$OutputFolder = (Join-Path $HOME 'Downloads'),
    [string[]]$Architectures = @('armeabi-v7a', 'arm64-v8a'),
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'

function Assert-Success([string]$Step) {
    if ($LASTEXITCODE -ne 0) { throw "$Step failed (exit code $LASTEXITCODE)" }
}

foreach ($name in 'stillwater.p12', 'signing.properties', 'lineage.bin', 'previous-debug.keystore') {
    if (-not (Test-Path (Join-Path $KeyFolder $name))) { throw "Missing in the key folder: $name" }
}

if (-not $JavaHome) { throw 'Set JAVA_HOME or pass -JavaHome (JDK 17 for the build)' }
$java = Join-Path $JavaHome 'bin/java.exe'

$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android/Sdk')) | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $sdk) { throw 'The Android SDK was not found. Set ANDROID_HOME.' }

# --rotation-min-sdk-version needs Build Tools 33
$tools = Get-ChildItem (Join-Path $sdk 'build-tools') -Directory | Where-Object { $_.Name -match '^\d+(\.\d+)+$' -and [version]$_.Name -ge [version]'33.0' } |
    Sort-Object { [version]$_.Name } | Select-Object -Last 1
if (-not $tools) { throw 'Install Android Build Tools 33 or newer for the signing' }
$signer = Join-Path $tools.FullName 'lib/apksigner.jar'

if (-not $SkipBuild) {
    $env:JAVA_HOME = $JavaHome
    $task = 'assembleStstillwater' + $BuildType.Substring(0, 1).ToUpper() + $BuildType.Substring(1)
    Push-Location $ProjectFolder
    try {
        & ./gradlew.bat ":smarttubetv:$task"
        Assert-Success 'The build'
    } finally { Pop-Location }
}

$properties = @{}
Get-Content (Join-Path $KeyFolder 'signing.properties') | Where-Object { $_ -match '=' } | ForEach-Object {
    $key, $value = $_ -split '=', 2
    $properties[$key.Trim()] = $value.Trim()
}

$source = Join-Path $ProjectFolder "smarttubetv/build/outputs/apk/ststillwater/$BuildType"
$suffix = if ($BuildType -eq 'debug') { '_debug' } else { '' }

# Not as arguments, other programs can read those
$env:STILLWATER_KEY_PASSWORD = $properties['password']
$env:STILLWATER_OLD_PASSWORD = 'android'
try {
    foreach ($architecture in $Architectures -split ',') {
        $apk = Get-ChildItem $source -Filter "StillwaterTV_*_$architecture.apk" | Sort-Object LastWriteTime | Select-Object -Last 1
        if (-not $apk) { throw "No $architecture build in $source" }

        $target = Join-Path $OutputFolder ($apk.BaseName.Replace('_stillwater_', '_') + "$suffix.apk")
        & $java -jar $signer sign --out $target --lineage (Join-Path $KeyFolder 'lineage.bin') --rotation-min-sdk-version 28 `
            --ks (Join-Path $KeyFolder 'previous-debug.keystore') --ks-pass env:STILLWATER_OLD_PASSWORD `
            --next-signer --ks (Join-Path $KeyFolder 'stillwater.p12') --ks-key-alias $properties['alias'] --ks-pass env:STILLWATER_KEY_PASSWORD $apk.FullName
        Assert-Success "Signing $($apk.Name)"

        & $java -jar $signer verify --min-sdk-version 28 $target
        Assert-Success "Checking $($apk.Name)"
        Remove-Item "$target.idsig" -ErrorAction SilentlyContinue
        Write-Host "Ready: $target"
    }
} finally {
    Remove-Item Env:STILLWATER_KEY_PASSWORD, Env:STILLWATER_OLD_PASSWORD
}
