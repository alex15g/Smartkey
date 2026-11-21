#runs one k6 script in the grafana/k6 container against the disposable stack started by perf/stack.ps1
#usage, from the smartkey-backend folder:
#  .\perf\k6\run.ps1 -Script 01-public-availability.js -Vus 50 -Duration 2m
#  .\perf\k6\run.ps1 -Script 03-booking-stress.js -Vus 40 -Duration 1m -ResultName k6-03-booking-stress-default-limits
#a failed threshold makes k6 exit with code 99; the script still writes its results and reports the code

param(
    [Parameter(Mandatory = $true)][string]$Script,
    [int]$Vus = 20,
    [string]$Duration = '60s',
    [string]$ResultName = '',
    [int]$MaxDepth = 0,
    [string]$Image = 'grafana/k6:1.0.0'
)

$ErrorActionPreference = 'Continue'
$perfDir = Split-Path -Parent $PSScriptRoot
$resultsDir = Join-Path $perfDir 'results'
$statePath = Join-Path $resultsDir 'stack-state.json'
if (-not (Test-Path $statePath)) { throw 'no stack state found, start the stack first: .\perf\stack.ps1 up' }
$state = Get-Content -Raw $statePath | ConvertFrom-Json
if ($ResultName -eq '') { $ResultName = 'k6-' + [System.IO.Path]::GetFileNameWithoutExtension($Script) }

#Windows PowerShell removes double quotes from native arguments, so lists are passed as plain text:
#cabin ids separated by commas, cursors as pos|at|id separated by semicolons
function ConvertTo-CursorText([string]$json) {
    $pattern = '"pos":(\d+),"at":"([^"]+)","id":"([^"]+)"'
    ([regex]::Matches($json, $pattern) | ForEach-Object { "$($_.Groups[1].Value)|$($_.Groups[2].Value)|$($_.Groups[3].Value)" }) -join ';'
}
$cabinText = @($state.cabinIds) -join ','
#k6 joins the network of the stack and talks to the backend container directly: through the published port
#Docker Desktop's proxy produced connection timeouts at the start of the ramp that had nothing to do with the backend
$arguments = @('run', '--rm', '--network', 'smartkey-perf_default',
    '-v', "$($PSScriptRoot):/scripts:ro", '-v', "${resultsDir}:/results", '-w', '/scripts',
    '-e', "BASE_URL=$($state.baseUrl)", '-e', "PROPERTY_SLUG=$($state.slug)",
    '-e', "CABIN_IDS=$cabinText",
    '-e', "KEY_BOX_ID=$($state.keyBoxId)",
    '-e', "EVENT_CURSORS=$(ConvertTo-CursorText $state.eventCursorsJson)",
    '-e', "ALERT_CURSORS=$(ConvertTo-CursorText $state.alertCursorsJson)",
    '-e', "OWNER_EMAIL=$($state.ownerEmail)", '-e', "OWNER_PASSWORD=$($state.ownerPassword)",
    '-e', "VUS=$Vus", '-e', "DURATION=$Duration", '-e', "RESULT_NAME=$ResultName", '-e', "MAX_DEPTH=$MaxDepth",
    $Image, 'run', '--quiet', "/scripts/$Script")
#the first "run" belongs to docker, the second one to the k6 image
$log = Join-Path $resultsDir "$ResultName.txt"
#k6 prints its progress on stderr (shown in the console) and the summary on stdout (saved in the log)
docker @arguments | Tee-Object -FilePath $log
Write-Host "k6 exit code: $LASTEXITCODE (99 = a threshold failed), log: $log"
