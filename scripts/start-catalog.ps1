[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$repo=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if($env:SPRING_PROFILES_ACTIVE -match 'prod|production'){throw 'Local catalog script refuses production profiles'}
if(-not $env:CATALOG_DB_URL){$env:CATALOG_DB_URL='jdbc:postgresql://localhost:5432/cinex_catalog_phase3'}
if($env:CATALOG_DB_URL -notmatch '^jdbc:postgresql://(localhost|127\.0\.0\.1):5432/cinex_catalog_phase3$'){throw 'Use the isolated local catalog database'}
& (Join-Path $repo 'mvnw.cmd') -B -ntp -pl catalog-service -am -DskipTests package
if($LASTEXITCODE){throw 'Catalog build failed'}
$java=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{'java.exe'}
$proc=Start-Process -FilePath $java -WindowStyle Hidden -WorkingDirectory $repo -ArgumentList @('-jar','catalog-service/target/catalog-service-0.1.0-SNAPSHOT.jar') -PassThru -RedirectStandardOutput (Join-Path $repo '.tools/catalog-local.out.log') -RedirectStandardError (Join-Path $repo '.tools/catalog-local.err.log')
$proc.Id|Set-Content (Join-Path $repo '.tools/catalog-local.pid')
"Started local catalog PID $($proc.Id) on 8083"
