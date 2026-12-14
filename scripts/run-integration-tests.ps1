[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $repo
try {
    & (Join-Path $repo 'mvnw.cmd') -B -ntp -pl api-gateway -am verify
    if ($LASTEXITCODE -ne 0) { throw "Gateway integration verification failed with exit code $LASTEXITCODE" }
} finally { Pop-Location }
