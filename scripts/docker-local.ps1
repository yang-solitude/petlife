param(
    [ValidateSet('Start', 'Stop', 'Status', 'Logs')]
    [string]$Action = 'Start',
    [switch]$Rebuild
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$envPath = Join-Path $projectRoot 'deploy/.env.local'
$composeArgs = @('compose', '--project-name', 'petlife-local', '--env-file', $envPath,
    '-f', (Join-Path $projectRoot 'deploy/compose.app.yml'),
    '-f', (Join-Path $projectRoot 'deploy/compose.local.yml'))

function Invoke-Compose {
    param([string[]]$DockerArgs)
    & docker @composeArgs @DockerArgs
    if ($LASTEXITCODE -ne 0) { throw 'Docker command failed. Check the output above.' }
}

function New-Secret {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    [Convert]::ToBase64String($bytes)
}

try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        throw 'Install Docker Desktop with Linux containers, start it, then run this script again.'
    }
    & docker info --format '{{.OSType}}'
    if ($LASTEXITCODE -ne 0) { throw 'Start Docker Desktop and wait until its engine is ready.' }
    & docker compose version
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose v2 is required. Update Docker Desktop.' }

    if (-not (Test-Path -LiteralPath $envPath)) {
        if ($Action -ne 'Start') { throw 'No local Docker configuration yet. Run Start first.' }
        # Generate settings once; never rotate existing database passwords or keys.
        $settings = @(
            'MYSQL_ROOT_PASSWORD=' + (New-Secret)
            'DB_PASSWORD=' + (New-Secret)
            'JWT_SECRET=' + (New-Secret)
            'VERIFICATION_ENCRYPTION_KEY=' + (New-Secret)
            'CORS_ALLOWED_ORIGINS=http://localhost:8088,http://127.0.0.1:8088'
            'HTTP_BIND=127.0.0.1'
            'HTTP_PORT=8088'
            'PETLIFE_INITIALIZE=true'
            'PETLIFE_DEMO=true'
            'OWNER_USERNAME=owner'
            'OWNER_PASSWORD=Aa9!' + (New-Secret)
            'DEMO_USER_PASSWORD=Aa9!' + (New-Secret)
        )
        # CreateNew prevents overwriting an existing secrets file.
        $stream = [System.IO.File]::Open($envPath, [System.IO.FileMode]::CreateNew)
        $writer = New-Object System.IO.StreamWriter($stream)
        try { $writer.WriteLine($settings -join "`n") } finally { $writer.Dispose() }
        Write-Host "Created private local settings: $envPath"
    }

    switch ($Action) {
        'Start' {
            Invoke-Compose -DockerArgs @('config', '--quiet')
            $upArgs = @('up', '-d', '--wait', '--wait-timeout', '600')
            if ($Rebuild) { $upArgs += '--build' }
            Invoke-Compose -DockerArgs $upArgs
            # Disable initialization only after success; keep demo schedule refresh.
            $settingsText = [System.IO.File]::ReadAllText($envPath)
            if ($settingsText -match '(?m)^PETLIFE_INITIALIZE=true\r?$') {
                $settingsText = $settingsText -replace '(?m)^PETLIFE_INITIALIZE=true\r?$', 'PETLIFE_INITIALIZE=false'
                [System.IO.File]::WriteAllText($envPath, $settingsText, (New-Object System.Text.UTF8Encoding($false)))
                Invoke-Compose -DockerArgs @('up', '-d', '--wait', '--wait-timeout', '600')
            }
            Write-Host 'Ready: http://localhost:8088'
            Write-Host 'Accounts: owner (merchant), user_a / user_b (customers).'
            Write-Host "Passwords: OWNER_PASSWORD and DEMO_USER_PASSWORD in $envPath"
            Write-Host 'Local demo only. Payments and refunds are simulated.'
        }
        'Stop' { Invoke-Compose -DockerArgs @('down') }
        'Status' { Invoke-Compose -DockerArgs @('ps', '-a') }
        'Logs' { Invoke-Compose -DockerArgs @('logs', '--tail', '100') }
    }
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    Write-Host 'For diagnostics: powershell -File scripts/docker-local.ps1 -Action Logs'
    exit 1
}
