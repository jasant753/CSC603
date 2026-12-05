$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$root = $PSScriptRoot
function Test-Http($url) {
    try { $null = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 5; return $true }
    catch { return ($null -ne $_.Exception.Response) }
}
function Wait-ServiceReady($name, $url, $seconds = 120) {
    Write-Host "Waiting for $name at $url ..."
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-Http $url) { Write-Host "$name is responding."; return }
        Write-Host "Still waiting for $name..."
        Start-Sleep -Seconds 2
    }
    throw "$name did not respond at $url. Check its terminal."
}
function Start-Terminal($directory, $command) {
    Start-Process powershell.exe -WorkingDirectory $directory -ArgumentList @('-NoProfile', '-NoExit', '-Command', $command)
}
try {
    $config = @{}
    Get-Content (Join-Path $root '.env') | ForEach-Object {
        if ($_ -match '^\s*(MONGO_USER|MONGO_PASSWORD)\s*=\s*(.*)$') {
            $config[$Matches[1]] = $Matches[2].Trim().Trim('"').Trim("'")
        }
    }
    if (-not $config.MONGO_USER -or -not $config.MONGO_PASSWORD) { throw 'Set MONGO_USER and MONGO_PASSWORD in .env first.' }
    $user = [uri]::EscapeDataString($config.MONGO_USER)
    $password = [uri]::EscapeDataString($config.MONGO_PASSWORD)
    $env:MONGODB_URI = "mongodb://${user}:${password}@localhost:27017/adventure_game?authSource=admin"
    Write-Host 'Starting MongoDB...'
    docker compose up -d
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose failed. Check Docker Desktop.' }
    $deadline = (Get-Date).AddSeconds(60)
    do {
        docker exec adventure-mongodb mongosh --quiet --eval 'db.adminCommand({ping:1})' 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { break }
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
    if ($LASTEXITCODE -ne 0) { throw 'MongoDB did not become ready.' }
    Write-Host "Checking Ollama..."
    if (-not (Test-Http 'http://127.0.0.1:11434/api/tags')) {
        Write-Host "Launching Ollama..."
        Start-Terminal $root 'ollama serve'
    }
    Wait-ServiceReady 'Ollama' 'http://127.0.0.1:11434/api/tags'
    $models = Invoke-RestMethod -Uri 'http://127.0.0.1:11434/api/tags' -TimeoutSec 10
    if (-not ($models.models | Where-Object { $_.name -eq 'llama3.2:latest' -or $_.name -eq 'llama3.2' })) { throw 'Llama 3.2 is missing. Run ollama pull llama3.2 first.' }
    Write-Host "Checking Piper..."
    if (-not (Test-Http 'http://127.0.0.1:5000/')) {
        Start-Terminal (Join-Path $root 'tts') '.\.venv\Scripts\python.exe -m piper.http_server -m en_US-danny-low --data-dir voices --host 127.0.0.1 --port 5000'
    }
    Wait-ServiceReady 'Piper' 'http://127.0.0.1:5000/'
    if (-not (Test-Http 'http://127.0.0.1:8080/')) {
        Start-Terminal (Join-Path $root 'back-end') 'mvn spring-boot:run'
    }
    Wait-ServiceReady 'Spring Boot' 'http://127.0.0.1:8080/' 180
    if (-not (Test-Http 'http://127.0.0.1:3000/')) {
        Start-Terminal (Join-Path $root 'front-end') 'npm run dev'
    }
    Wait-ServiceReady 'Next.js' 'http://127.0.0.1:3000/' 180
    Start-Process 'http://localhost:3000'
    Write-Host 'Startup complete. Keep the service terminals open.'
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    Write-Host $_.ScriptStackTrace -ForegroundColor Red
    exit 1
}
