param([switch]$Integration,[switch]$Redis,[string]$EnvFile='.env')
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
if(Test-Path -LiteralPath $EnvFile){foreach($line in [System.IO.File]::ReadAllLines((Resolve-Path $EnvFile))){if($line -match '^\s*#' -or [string]::IsNullOrWhiteSpace($line)){continue};$pair=$line -split '=',2;if($pair.Length -eq 2 -and $pair[0] -match '^[A-Z][A-Z0-9_]*$'){[Environment]::SetEnvironmentVariable($pair[0],$pair[1],'Process')}}}
if($Redis -and -not $Integration){throw '-Redis requires -Integration and the isolated petlife_test database'}
if($Integration){if(-not $env:DB_URL -or $env:DB_URL -notmatch '^jdbc:mysql://[^/]+/petlife_test(?:\?.*)?$'){throw 'Integration tests require an isolated petlife_test database in DB_URL'};$env:PETLIFE_INTEGRATION='true'}else{$env:PETLIFE_INTEGRATION='false'}
$env:PETLIFE_REDIS_INTEGRATION=if($Redis){'true'}else{'false'}
& ./mvnw.cmd -B test
exit $LASTEXITCODE
