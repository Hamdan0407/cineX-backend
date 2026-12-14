[CmdletBinding()]
param([string[]]$BaseUrls = @('http://localhost:8081','http://localhost:8090','http://localhost:8083'))

$ErrorActionPreference = 'Stop'
foreach ($baseUrl in $BaseUrls) {
    try {
        $health = Invoke-RestMethod -Uri "$baseUrl/actuator/health" -TimeoutSec 5
        [pscustomobject]@{ Url = $baseUrl; Status = $health.status }
    } catch {
        [pscustomobject]@{ Url = $baseUrl; Status = 'UNAVAILABLE'; Error = $_.Exception.Message }
    }
}
