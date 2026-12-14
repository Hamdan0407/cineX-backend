[CmdletBinding()]
param([switch]$SkipTests)

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$argsList = @('-B', '-ntp', 'verify')
if ($SkipTests) { $argsList += '-DskipTests' }
Push-Location $repo
try {
    & (Join-Path $repo 'mvnw.cmd') @argsList
    if ($LASTEXITCODE -ne 0) { throw "Maven verify failed with exit code $LASTEXITCODE" }
} finally { Pop-Location }
