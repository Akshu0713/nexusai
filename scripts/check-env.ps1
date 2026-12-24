# Read-only: reports what is installed and changes nothing.
$ErrorActionPreference = 'Continue'

function Show($name, $command, $arguments) {
    Write-Host "`n== $name =="
    if (Get-Command $command -ErrorAction SilentlyContinue) {
        & $command @arguments 2>&1 | Select-Object -First 4 | ForEach-Object { "$_" }
    } else {
        Write-Host "NOT FOUND"
    }
}

Write-Host "== Windows and RAM =="
$os = Get-CimInstance Win32_OperatingSystem
"{0} (build {1})" -f $os.Caption, $os.BuildNumber
"RAM total {0:N1} GB, free {1:N1} GB" -f ($os.TotalVisibleMemorySize / 1MB), ($os.FreePhysicalMemory / 1MB)
"Free space on C: {0:N0} GB" -f ((Get-PSDrive C).Free / 1GB)

Show 'Java' 'java' @('-version')
Show 'Maven' 'mvn' @('-v')
Show 'Node' 'node' @('-v')
Show 'npm' 'npm' @('-v')
Show 'Git' 'git' @('--version')
Show 'Docker' 'docker' @('version', '--format', 'client {{.Client.Version}} server {{.Server.Version}}')
Show 'PostgreSQL client' 'psql' @('--version')
Show 'GPU' 'nvidia-smi' @('--query-gpu=name,memory.total,memory.free,driver_version', '--format=csv')
Show 'Ollama' 'ollama' @('--version')
Show 'Ollama models' 'ollama' @('list')

Write-Host "`n== Port 5432 =="
if (Get-NetTCPConnection -LocalPort 5432 -State Listen -ErrorAction SilentlyContinue) {
    "In use: set DB_PORT=5433 in .env"
} else { "Free" }

Write-Host "`n== Embedding dimension =="
try {
    $body = @{ model = 'nomic-embed-text'; input = 'dimension check' } | ConvertTo-Json
    $reply = Invoke-RestMethod -Uri 'http://localhost:11434/api/embed' -Method Post -Body $body -ContentType 'application/json'
    "nomic-embed-text returns {0} values (schema expects 768)" -f $reply.embeddings[0].Count
} catch {
    "Could not test. Start Ollama and run: ollama pull nomic-embed-text"
}
