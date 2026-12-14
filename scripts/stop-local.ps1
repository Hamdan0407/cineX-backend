[CmdletBinding()]
param()

$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
foreach ($name in @('gateway-local','monolith-local','catalog-local')) {
    $pidFile = Join-Path $repo ".tools\$name.pid"
    if (Test-Path -LiteralPath $pidFile) {
        $processId = [int](Get-Content -LiteralPath $pidFile -Raw)
        $process = Get-Process -Id $processId -ErrorAction SilentlyContinue
        if ($process) {
            & taskkill.exe /PID $processId /T /F | Out-Null
            Write-Output "Stopped $name process $processId"
        }
        Remove-Item -LiteralPath $pidFile -Force
    }
}
