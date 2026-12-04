# Mock orchestration in a temporary directory; no real Docker is used.
$ErrorActionPreference = 'Stop'
$testRoot = Join-Path ([System.IO.Path]::GetTempPath()) ('petlife-launcher-test-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path (Join-Path $testRoot 'deploy') -Force | Out-Null
$script:dockerCalls = New-Object System.Collections.Generic.List[string]
function docker {
    $script:dockerCalls.Add(($args -join ' '))
    $global:LASTEXITCODE = 0
}
function Assert-Test($condition, $message) {
    if (-not $condition) { throw $message }
}
try {
    # ParseFile uses the same encoding detection as powershell.exe -File.
    # ReadAllText alone hides UTF-8/no-BOM failures on Windows PowerShell 5.1.
    $parseTokens = $null
    $parseErrors = $null
    [System.Management.Automation.Language.Parser]::ParseFile(
        (Join-Path $PSScriptRoot 'docker-local.ps1'), [ref]$parseTokens, [ref]$parseErrors) | Out-Null
    Assert-Test ($parseErrors.Count -eq 0) ('Launcher file parse failed: ' + ($parseErrors.Message -join '; '))
    $source = [System.IO.File]::ReadAllText((Join-Path $PSScriptRoot 'docker-local.ps1'))
    $source = $source.Replace('$projectRoot = Split-Path $PSScriptRoot -Parent', ('$projectRoot = ' + "'" + $testRoot.Replace("'", "''") + "'"))
    $launcher = [scriptblock]::Create($source)
    & $launcher -Action Start -Rebuild
    $settingsPath = Join-Path $testRoot 'deploy/.env.local'
    $settings = [System.IO.File]::ReadAllText($settingsPath)
    Assert-Test ($settings -match '(?m)^PETLIFE_INITIALIZE=false$') 'Initialization did not turn off.'
    foreach ($name in @('MYSQL_ROOT_PASSWORD', 'DB_PASSWORD', 'JWT_SECRET', 'VERIFICATION_ENCRYPTION_KEY', 'OWNER_PASSWORD', 'DEMO_USER_PASSWORD')) {
        Assert-Test ($settings -match "(?m)^$name=(.+)$") "Missing secret: $name"
    }
    Assert-Test ($settings -match '(?m)^VERIFICATION_ENCRYPTION_KEY=(.+)$') 'Missing AES key.'
    Assert-Test (([Convert]::FromBase64String($Matches[1])).Length -eq 32) 'Invalid AES key length.'
    Assert-Test (($script:dockerCalls | Where-Object { $_ -match '--build' }).Count -eq 1) 'Rebuild flag not forwarded.'
    $beforeCount = $script:dockerCalls.Count
    & $launcher -Action Start
    Assert-Test ([System.IO.File]::ReadAllText($settingsPath) -eq $settings) 'Restart changed secrets.'
    Assert-Test (($script:dockerCalls.Count - $beforeCount) -eq 4) 'Unexpected restart command count.'
    & $launcher -Action Status
    & $launcher -Action Logs
    & $launcher -Action Stop
    Assert-Test ($script:dockerCalls[$script:dockerCalls.Count - 1] -match ' down$') 'Stop did not call down.'
    Assert-Test (-not ($script:dockerCalls | Where-Object { $_ -match 'down.*(-v|--volumes)' })) 'Stop deletes volumes.'
    Write-Host 'PASS: first start, rebuild, initialization shutdown, stable secrets, restart, status, logs, safe stop.'
} finally {
    # Delete only this test's unique temporary directory, never real settings.
    $cleanupPath = [string][System.IO.Path]::GetFullPath($testRoot)
    $cleanupParent = [string][System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath())
    if ($cleanupPath -like ($cleanupParent + 'petlife-launcher-test-*') -and
        [System.IO.Path]::GetDirectoryName($cleanupPath) -eq $cleanupParent.TrimEnd('\')) {
        Remove-Item -LiteralPath $cleanupPath -Recurse -Force
    }
    Remove-Item Function:\docker
}
