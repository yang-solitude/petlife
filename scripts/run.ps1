param([switch]$Initialize,[switch]$Demo,[string]$EnvFile='.env')
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
if(Test-Path -LiteralPath $EnvFile){
  foreach($line in [System.IO.File]::ReadAllLines((Resolve-Path $EnvFile))){
    if($line -match '^\s*#' -or [string]::IsNullOrWhiteSpace($line)){continue}
    $pair=$line -split '=',2
    if($pair.Length -ne 2 -or $pair[0] -notmatch '^[A-Z][A-Z0-9_]*$'){throw 'Invalid environment line'}
    [Environment]::SetEnvironmentVariable($pair[0],$pair[1],'Process')
  }
}
if($Initialize){$env:PETLIFE_INITIALIZE='true'}
if($Demo){$env:PETLIFE_DEMO='true'}
& ./mvnw.cmd -q -DskipTests package
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& java '-Duser.timezone=Asia/Shanghai' -jar petlife-server/target/petlife-server-0.1.0-SNAPSHOT.jar
exit $LASTEXITCODE
