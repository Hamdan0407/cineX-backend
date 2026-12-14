[CmdletBinding()]
param([string]$Profile = 'phase2')

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if ($env:SPRING_PROFILES_ACTIVE -match 'prod|production' -or $env:CINEX_ENV -eq 'production') {
    throw 'Refusing to start the local script with a production profile.'
}
$env:SERVER_PORT = '8081'
$env:PORT = '8081'
$env:SPRING_PROFILES_ACTIVE = $Profile
if (-not $env:PHASE2_DB_URL) { $env:PHASE2_DB_URL = 'jdbc:postgresql://localhost:5432/cinex_phase2_test' }
if (-not $env:RAZORPAY_KEY_ID) { $env:RAZORPAY_KEY_ID = 'phase2-test-key' }
if (-not $env:RAZORPAY_KEY_SECRET) { $env:RAZORPAY_KEY_SECRET = 'phase2-test-secret' }
$stdout = Join-Path $repo '.tools\monolith-local.out.log'
$stderr = Join-Path $repo '.tools\monolith-local.err.log'
New-Item -ItemType Directory -Path (Split-Path $stdout) -Force | Out-Null
$proc = Start-Process -FilePath 'cmd.exe' -WindowStyle Hidden -PassThru -RedirectStandardOutput $stdout -RedirectStandardError $stderr -WorkingDirectory $repo -ArgumentList @('/d','/c','mvnw.cmd -pl monolith spring-boot:run')
$proc.Id | Set-Content -LiteralPath (Join-Path $repo '.tools\monolith-local.pid')
Write-Output "Started local monolith PID $($proc.Id) on port 8081 (profile: $Profile). Logs: $stdout"
