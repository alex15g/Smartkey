#disposable load test stack for CT15: own postgres + backend (docker-compose.perf.yml), never the development containers
#up   : builds the backend image, starts the stack, creates 10 cabins, registers one key box, seeds
#       1,000,000 device_events and about 4,300 reservations, then writes perf/results/stack-state.json
#       running "up" again with other limits only recreates the backend (data and secrets are reused)
#down : removes the containers and their data, the state file and, with -RemoveImage, the backend image
#usage, from the smartkey-backend folder:
#  .\perf\stack.ps1 up
#  .\perf\stack.ps1 up -BookingIpLimit 1000000 -BookingCabinLimit 1000000
#  .\perf\stack.ps1 down -RemoveImage
#the state file holds the secrets of this throwaway stack, it lives in perf/results (ignored by git) and is deleted by "down"

param(
    [Parameter(Mandatory = $true, Position = 0)][ValidateSet('up', 'down')][string]$Action,
    [int]$BookingIpLimit = 10,
    [int]$BookingCabinLimit = 5,
    [int]$Port = 8080,
    [switch]$RemoveImage
)

$ErrorActionPreference = 'Continue'
$composeFile = Join-Path $PSScriptRoot 'docker-compose.perf.yml'
$sqlDir = Join-Path $PSScriptRoot 'sql'
$resultsDir = Join-Path $PSScriptRoot 'results'
$statePath = Join-Path $resultsDir 'stack-state.json'
$slug = 'cabana-molid-apuseni'
$ownerEmail = 'demo@smartkey.local'
New-Item -ItemType Directory -Force -Path $resultsDir | Out-Null

function New-Secret([int]$byteCount) {
    $bytes = New-Object byte[] $byteCount
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    [Convert]::ToBase64String($bytes)
}

function New-Password {
    (New-Secret 18).Replace('+', 'a').Replace('/', 'b').Replace('=', 'c')
}

function Set-StackEnvironment($state) {
    $env:PERF_DB_PASSWORD = $state.dbPassword
    $env:PERF_OWNER_PASSWORD = $state.ownerPassword
    $env:PERF_JWT_SECRET = $state.jwtSecret
    $env:PERF_ACCESS_PEPPER = $state.accessPepper
    $env:PERF_MESSAGE_KEY = $state.messageKey
    $env:PERF_ICAL_KEY = $state.icalKey
    $env:PERF_BOOKING_IP_LIMIT = "$BookingIpLimit"
    $env:PERF_BOOKING_CABIN_LIMIT = "$BookingCabinLimit"
    $env:PERF_BACKEND_PORT = "$Port"
}

function Save-State($state) {
    $json = $state | ConvertTo-Json -Depth 6
    [System.IO.File]::WriteAllText($statePath, $json, (New-Object System.Text.UTF8Encoding($false)))
}

function Invoke-Sql([string]$file, [string[]]$variables = @()) {
    $arguments = @('exec', '-i', 'smartkey-perf-db', 'psql', '-U', 'smartkey', '-d', 'smartkey', '-X', '-v', 'ON_ERROR_STOP=1')
    foreach ($variable in $variables) { $arguments += @('-v', $variable) }
    $arguments += @('-f', '-')
    $output = Get-Content -Raw -Path (Join-Path $sqlDir $file) | & docker @arguments
    if ($LASTEXITCODE -ne 0) { throw "psql failed on $file" }
    $output
}

function Get-SqlValue([string]$query) {
    $value = docker exec smartkey-perf-db psql -U smartkey -d smartkey -X -t -A -c $query
    if ($LASTEXITCODE -ne 0) { throw "query failed: $query" }
    "$value".Trim()
}

function Get-Cursor([string]$keyBoxId, [int]$position, [string]$typeFilter) {
    #the cursor of a page that starts at $position is the row just before it
    #no double quotes in the sql: Windows PowerShell would damage them when it starts docker
    $query = "select to_char(occurred_at at time zone 'UTC','YYYY-MM-DD') || 'T' || to_char(occurred_at at time zone 'UTC','HH24:MI:SS.US') || 'Z|' || id " +
        "from device_events where key_box_id = '$keyBoxId' $typeFilter " +
        "order by occurred_at desc, id desc offset $($position - 1) limit 1"
    $parts = (Get-SqlValue $query).Split('|')
    [pscustomobject]@{ pos = $position; at = $parts[0]; id = $parts[1] }
}

if ($Action -eq 'down') {
    if (Test-Path $statePath) {
        Set-StackEnvironment (Get-Content -Raw $statePath | ConvertFrom-Json)
    } else {
        foreach ($name in 'PERF_DB_PASSWORD', 'PERF_OWNER_PASSWORD', 'PERF_JWT_SECRET', 'PERF_ACCESS_PEPPER', 'PERF_MESSAGE_KEY', 'PERF_ICAL_KEY') {
            Set-Item -Path "env:$name" -Value 'unused'
        }
    }
    docker compose -f $composeFile down -v --remove-orphans
    if ($RemoveImage) { docker image rm smartkey-perf-backend:local | Out-Null }
    Remove-Item -Force -ErrorAction SilentlyContinue $statePath
    Write-Host 'stack removed'
    return
}

#up
if (Test-Path $statePath) {
    $state = Get-Content -Raw $statePath | ConvertFrom-Json
} else {
    $state = [pscustomobject]@{
        baseUrl = 'http://smartkey-perf-backend:8080'
        hostUrl = "http://127.0.0.1:$Port"
        slug = $slug
        ownerEmail = $ownerEmail
        ownerPassword = (New-Password)
        dbPassword = (New-Password)
        jwtSecret = (New-Secret 32)
        accessPepper = (New-Secret 32)
        messageKey = (New-Secret 32)
        icalKey = (New-Secret 32)
        cabinIds = @()
        keyBoxId = $null
    }
}
Set-StackEnvironment $state

docker compose -f $composeFile up -d --build --wait --wait-timeout 600
if ($LASTEXITCODE -ne 0) { throw 'the stack did not become healthy' }

$login = Invoke-RestMethod -Method Post -Uri "$($state.hostUrl)/api/auth/login" -ContentType 'application/json' `
    -Body (@{ email = $state.ownerEmail; password = $state.ownerPassword } | ConvertTo-Json)
$headers = @{ Authorization = "Bearer $($login.accessToken)" }

if (-not $state.keyBoxId) {
    #nine more cabins next to the demo one, each with its own price list
    $pricing = @{ currency = 'RON'; baseNightPrice = 480; weekendNightPrice = 560; cleaningFee = 100; extraGuestFee = 50;
        includedGuests = 2; minNights = 2; longStayNights = 5; longStayDiscountPercent = 8 }
    for ($i = 1; $i -le 9; $i++) {
        $cabin = Invoke-RestMethod -Method Post -Uri "$($state.hostUrl)/api/cabins" -Headers $headers -ContentType 'application/json' `
            -Body (@{ name = "Cabana Perf $i"; description = 'Cabin created for the load tests'; capacity = 4 + ($i % 3); houseRules = 'none';
                facilities = @('parcare', 'terasa'); featured = $false } | ConvertTo-Json)
        Invoke-RestMethod -Method Put -Uri "$($state.hostUrl)/api/cabins/$($cabin.id)/pricing" -Headers $headers `
            -ContentType 'application/json' -Body ($pricing | ConvertTo-Json) | Out-Null
    }
    $state.cabinIds = @(Invoke-RestMethod -Uri "$($state.hostUrl)/api/public/properties/$slug/cabins" | ForEach-Object { $_.id })

    $box = Invoke-RestMethod -Method Post -Uri "$($state.hostUrl)/api/key-boxes" -Headers $headers -ContentType 'application/json' `
        -Body (@{ deviceId = 'perf-box-1'; name = 'Perf key box' } | ConvertTo-Json)
    $state.keyBoxId = $box.id

    Write-Host 'seeding reservations'
    Invoke-Sql 'seed-stack-reservations.sql' | Select-Object -Last 4
    Write-Host 'seeding 1,000,000 device events'
    $seedTime = Measure-Command { Invoke-Sql 'seed-stack-events.sql' @("key_box_id=$($state.keyBoxId)") | Out-Null }
    Write-Host ("events seeded in {0:N1} s" -f $seedTime.TotalSeconds)
}

#cursors are kept as json text: ConvertFrom-Json of Windows PowerShell turns an ISO string into a DateTime and breaks it
if (-not $state.eventCursorsJson) {
    $alertTypes = "and type in ('UNAUTHORIZED_DOOR_OPEN','KEY_STATE_CONFLICT','BACKUP_CODE_USED')"
    $eventCursors = @(1000, 10000, 50000, 250000, 500000, 990000 | ForEach-Object { Get-Cursor $state.keyBoxId $_ '' })
    $alertCursors = @(1000, 10000, 25000, 49000 | ForEach-Object { Get-Cursor $state.keyBoxId $_ $alertTypes })
    $state | Add-Member -Force -NotePropertyName eventCursorsJson -NotePropertyValue (ConvertTo-Json -Compress -InputObject $eventCursors)
    $state | Add-Member -Force -NotePropertyName alertCursorsJson -NotePropertyValue (ConvertTo-Json -Compress -InputObject $alertCursors)
}

$state | Add-Member -Force -NotePropertyName bookingIpLimit -NotePropertyValue $BookingIpLimit
$state | Add-Member -Force -NotePropertyName bookingCabinLimit -NotePropertyValue $BookingCabinLimit
Save-State $state
Write-Host "stack ready: $($state.cabinIds.Count) cabins, key box $($state.keyBoxId), booking limits ip=$BookingIpLimit cabin=$BookingCabinLimit"
