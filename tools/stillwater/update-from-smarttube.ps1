<#
.SYNOPSIS
  Brings the changes of the original SmartTube into Stillwater. Never commits or pushes anything.
.DESCRIPTION
  Without parameters it only shows what's new. With -Merge it prepares the merge and checks that the filter of Stillwater
  is still called everywhere. With -Test it builds and tests Stillwater, and then the original variants.
.EXAMPLE
  ./tools/stillwater/update-from-smarttube.ps1
  ./tools/stillwater/update-from-smarttube.ps1 -Merge
  ./tools/stillwater/update-from-smarttube.ps1 -Test
#>
param([switch]$Merge, [switch]$Test)

$ErrorActionPreference = 'Stop'
Set-Location (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path

function Invoke-Git {
    $output = & git @args
    if ($LASTEXITCODE -ne 0) { throw "git $args failed" }
    $output
}

# How often every shared file asks the filter
function Get-FilterCalls([string]$Revision) {
    $calls = @{}
    $lines = & git grep -c 'ContentGuard.instance()' $Revision -- 'common/src/main' 'smarttubetv/src/main' 'leanbackassistant/src/main'
    foreach ($line in $lines) {
        $parts = $line.Substring($Revision.Length + 1) -split ':'
        $calls[$parts[0]] = [int]$parts[1]
    }
    $calls
}

if ($Merge) {
    if ((Invoke-Git branch --show-current) -eq 'master') { throw 'Switch to the stillwater branch first' }
    if (Invoke-Git status --porcelain --untracked-files=no) { throw 'There are changes that are not committed yet' }
}

if (-not $Test -or $Merge) {
    Invoke-Git fetch upstream --no-tags
    $new = @(Invoke-Git log --no-merges --date=short '--format=%h %ad %s' 'HEAD..upstream/master')
    Write-Host "New in SmartTube: $($new.Count)"
    $new | ForEach-Object { Write-Host "  $_" }

    if ($new.Count -gt 0) {
        $base = Invoke-Git merge-base HEAD upstream/master
        $ours = @(Invoke-Git diff --name-only $base HEAD)
        $both = @(Invoke-Git diff --name-only $base upstream/master | Where-Object { $_ -in $ours })
        Write-Host "Changed on both sides, look at these: $($both.Count)"
        $both | ForEach-Object { Write-Host "  $_" }
    }
}

if ($Merge -and $new.Count -gt 0) {
    & git merge --no-commit --no-ff upstream/master
    $conflicts = @(Invoke-Git diff --name-only --diff-filter=U)

    foreach ($module in 'MediaServiceCore', 'SharedModules') {
        if ($module -notin $conflicts) { Invoke-Git submodule update --init $module }
    }

    if ($conflicts.Count -gt 0) {
        Write-Warning 'Resolve these files, keep the calls of ContentGuard, then run it with -Test:'
        $conflicts | ForEach-Object { Write-Host "  $_" }
    }
}

# Also finds a call that got lost while a conflict was resolved
if ($Merge -or $Test) {
    $before = Get-FilterCalls 'HEAD'
    $missing = foreach ($file in $before.Keys) {
        $now = if (Test-Path $file) { @(Select-String -Path $file -SimpleMatch 'ContentGuard.instance()').Count } else { 0 }
        if ($now -lt $before[$file]) { "$file ($($before[$file]) before, $now now)" }
    }
    if ($missing) {
        Write-Warning 'The filter is called less often than before:'
        $missing | ForEach-Object { Write-Host "  $_" }
        if ($Test) { throw 'Not tested. Restore the calls first.' }
    } else {
        Write-Host "The filter is still called in all $($before.Count) files"
    }
}

if ($Test) {
    # Stillwater is never built together with the others
    $builds = @(
        @(':smarttubetv:assembleStstillwaterDebug'),
        @(':common:testStstillwaterDebugUnitTest', ':socialfirewall:test'),
        @(':smarttubetv:assembleStstableDebug', ':common:testStstableDebugUnitTest'),
        @(':smarttubetv:assembleStbetaDebug'),
        @(':smarttubetv:assembleStfdroidDebug')
    )
    foreach ($tasks in $builds) {
        & ./gradlew.bat @tasks
        if ($LASTEXITCODE -ne 0) { throw "Failed: $tasks" }
    }
    Write-Host 'Everything passed. Try it on a TV before committing the merge.'
}
