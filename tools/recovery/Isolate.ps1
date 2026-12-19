param([Parameter(Mandatory)][string]$Out)
$ErrorActionPreference='Stop'
# Same APKs, feed, and detector. Defer the 12s stall timeout only.
$isolated=Join-Path $Out 'isolated'
New-Item -ItemType Directory $isolated | Out-Null
foreach($build in 'baseline','candidate'){
    Copy-Item "$Out/$build.apk" $isolated
    & "$PSScriptRoot/Run.ps1" -Out $isolated -Build $build -Cases 'audioIsolated,videoIsolated,lateIsolated,junkGoodIsolated,junkBadIsolated'
}


