#keyset versus OFFSET benchmark (CT15)
#starts a disposable postgres container, seeds 1,000,000 device_events rows, runs EXPLAIN (ANALYZE, BUFFERS) and removes the container
#it never touches smartkey-postgres, smartkey-manual-postgres or smartkey-mosquitto
#usage, from the smartkey-backend folder: .\perf\run-keyset-benchmark.ps1

$ErrorActionPreference = 'Continue'
$container = 'smartkey-perf-postgres'
$image = 'postgres:16-alpine'
$port = 5440
$sqlDir = Join-Path $PSScriptRoot 'sql'
$resultsDir = Join-Path $PSScriptRoot 'results'
New-Item -ItemType Directory -Force -Path $resultsDir | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$resultFile = Join-Path $resultsDir "keyset-$stamp.txt"

function Write-Result([string]$text) {
    $text | Out-File -FilePath $resultFile -Append -Encoding utf8
    Write-Host $text
}

function Invoke-Psql([string]$file) {
    #one file per call, the include files are found through the working directory /bench
    $output = docker exec -w /bench $container psql -U postgres -d postgres -v ON_ERROR_STOP=1 -X -f $file 2>&1
    if ($LASTEXITCODE -ne 0) { throw "psql failed on $file : $output" }
    $output | ForEach-Object { "$_" }
}

if ((docker ps -a --filter "name=^$container$" --format '{{.Names}}') -eq $container) {
    throw "container $container already exists, remove it first with: docker rm -f $container"
}

#a random password for this run only, nothing is stored
$bytes = New-Object byte[] 18
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$password = [Convert]::ToBase64String($bytes).Replace('+', 'a').Replace('/', 'b').Replace('=', 'c')

try {
    Write-Result "CT15 keyset vs OFFSET benchmark, started $(Get-Date -Format o)"
    Write-Result ("docker host: " + (docker info --format 'cpus={{.NCPU}} memory_bytes={{.MemTotal}} os={{.OperatingSystem}}'))
    Write-Result "image: $image"

    docker run -d --rm --name $container -e "POSTGRES_PASSWORD=$password" -p "127.0.0.1:${port}:5432" `
        --tmpfs /var/lib/postgresql/data:rw,size=3g $image | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'the container did not start' }

    #the image starts a temporary server first and restarts it, so wait for the second ready message
    $ready = $false
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 2
        $ready = ((docker logs $container 2>&1 | Select-String 'ready to accept connections').Count -ge 2)
        if ($ready) { break }
    }
    if (-not $ready) { throw 'postgres did not become ready in 120 seconds' }

    docker cp $sqlDir "${container}:/bench" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'could not copy the sql files' }

    Write-Result '--- schema ---'
    Write-Result (Invoke-Psql '01-schema.sql' | Out-String)

    $seedTime = Measure-Command { Invoke-Psql '02-seed.sql' | Out-Null }
    Write-Result ("--- seed: 1,000,000 rows in {0:N1} s ---" -f $seedTime.TotalSeconds)

    Write-Result (Invoke-Psql '03-bench-offset.sql' | Out-String)
    Write-Result (Invoke-Psql '04-bench-keyset.sql' | Out-String)
    Write-Result (Invoke-Psql '05-index-usage.sql' | Out-String)
    Write-Result "finished $(Get-Date -Format o)"
    Write-Host "results written to $resultFile"
}
finally {
    docker rm -f $container 2>&1 | Out-Null
    Write-Host "container $container removed"
}
