[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if ($env:SPRING_PROFILES_ACTIVE -match 'prod|production' -or $env:CINEX_ENV -eq 'production') {
    throw 'Refusing to start the local script with a production profile.'
}
$env:GATEWAY_PORT = '8090'
$env:MONOLITH_HTTP_URI = 'http://localhost:8081'
$env:MONOLITH_WS_URI = 'ws://localhost:8081'
$stdout = Join-Path $repo '.tools\gateway-local.out.log'
$stderr = Join-Path $repo '.tools\gateway-local.err.log'
New-Item -ItemType Directory -Path (Split-Path $stdout) -Force | Out-Null
$build = Start-Process -FilePath 'cmd.exe' -WindowStyle Hidden -Wait -PassThru -WorkingDirectory $repo -ArgumentList @('/d','/c','mvnw.cmd -B -ntp -pl api-gateway -am -DskipTests package')
if ($build.ExitCode -ne 0) { throw "Gateway package build failed with exit code $($build.ExitCode)." }
$jar = Get-ChildItem -LiteralPath (Join-Path $repo 'api-gateway\target') -Filter 'api-gateway-*.jar' |
    Where-Object { $_.Name -notlike '*.original' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $jar) { throw 'Gateway package build succeeded but the executable JAR was not found.' }
$proc = Start-Process -FilePath 'java.exe' -WindowStyle Hidden -PassThru -RedirectStandardOutput $stdout -RedirectStandardError $stderr -WorkingDirectory $repo -ArgumentList @('-jar', $jar.FullName)
$proc.Id | Set-Content -LiteralPath (Join-Path $repo '.tools\gateway-local.pid')
Write-Output "Started local API Gateway PID $($proc.Id) on port 8090; monolith fallback is localhost:8081. Logs: $stdout"
