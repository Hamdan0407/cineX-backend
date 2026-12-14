[CmdletBinding()]
param([string]$Psql='C:\Program Files\PostgreSQL\18\bin\psql.exe')
$ErrorActionPreference='Stop'
# Intentionally restricted to the isolated local databases. No production override.
$repo=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$dir=Join-Path $repo '.tools/catalog-migration'
New-Item -ItemType Directory -Force $dir | Out-Null
$tables=[ordered]@{
 movies='id,title,description,duration,language,genre,release_date,poster_path,trailer_url,movie_cast,certification,status,tmdb_id,catalog_active'
 theatres='id,name,city,address,amenities'
 screens='id,screen_name,total_seats,total_rows,total_columns,seat_categories,layout_profile,theatre_id'
 shows='id,movie_id,screen_id,show_time,show_date,price,screening_language'
}
$export=@('BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;')
$import=@('BEGIN;','TRUNCATE shows,screens,theatres,movies;')
foreach($entry in $tables.GetEnumerator()) {
 $path=(Join-Path $dir ($entry.Key+'.csv')).Replace('\','/')
 $export+="\copy (SELECT $($entry.Value) FROM $($entry.Key) ORDER BY id) TO '$path' WITH (FORMAT csv, HEADER true)"
 $import+="\copy $($entry.Key) ($($entry.Value)) FROM '$path' WITH (FORMAT csv, HEADER true)"
}
$export+='COMMIT;'
$import+='INSERT INTO catalog_migration_runs(manifest) VALUES (jsonb_build_object(''movies'',(SELECT count(*) FROM movies),''theatres'',(SELECT count(*) FROM theatres),''screens'',(SELECT count(*) FROM screens),''shows'',(SELECT count(*) FROM shows)));'
$import+='COMMIT;'
$export | Set-Content (Join-Path $dir 'export.sql')
$import | Set-Content (Join-Path $dir 'import.sql')
& $Psql -h localhost -U postgres -d cinex_phase2_test -w -v ON_ERROR_STOP=1 -f (Join-Path $dir 'export.sql')
if($LASTEXITCODE) { throw 'Source snapshot export failed; target not changed' }
& $Psql -h localhost -U cinex_catalog_owner -d cinex_catalog_phase3 -w -v ON_ERROR_STOP=1 -f (Join-Path $dir 'import.sql')
if($LASTEXITCODE) { throw 'Target import failed; transaction rolled back' }
$manifest=@()
foreach($entry in $tables.GetEnumerator()) {
 $q="SELECT count(*) || ':' || md5(coalesce(string_agg(row_to_json(r)::text, E'\n' ORDER BY id),'')) FROM (SELECT $($entry.Value) FROM $($entry.Key)) r"
 $source=& $Psql -h localhost -U postgres -d cinex_phase2_test -w -At -v ON_ERROR_STOP=1 -c $q
 if($LASTEXITCODE) { throw 'Source checksum failed' }
 $target=& $Psql -h localhost -U cinex_catalog_owner -d cinex_catalog_phase3 -w -At -v ON_ERROR_STOP=1 -c $q
 if($LASTEXITCODE -or $source -ne $target) {throw "Reconciliation failed for $($entry.Key)"}
 $manifest+=[pscustomobject]@{table=$entry.Key;source=$source;target=$target;matched=$true}
}
$manifest | ConvertTo-Json | Set-Content (Join-Path $dir 'manifest.json')
$manifest | Format-Table -AutoSize

