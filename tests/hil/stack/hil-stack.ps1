#requires -Version 5.1
#disposable stack for the hardware tests (docker-compose.hil.yml): own postgres, broker and backend, never the development containers
#up   : generates the secrets once, builds the backend image and starts the stack
#env  : dot-source it to set the HIL_* variables of this stack in the current PowerShell session, nothing is printed
#down : removes the containers and their data, the state file and, with -RemoveImage, the backend image
#usage, from the root of the repository:
#  powershell -ExecutionPolicy Bypass -File tests\hil\stack\hil-stack.ps1 up
#  . .\tests\hil\stack\hil-stack.ps1 env
#  powershell -ExecutionPolicy Bypass -File tests\hil\stack\hil-stack.ps1 down -RemoveImage
#the state file holds the secrets of this throwaway stack; it lives in %LOCALAPPDATA%\smartkey-hil, outside the repository

param(
    [Parameter(Mandatory = $true, Position = 0)][ValidateSet('up', 'env', 'down')][string]$Action,
    [int]$BackendPort = 8090,
    [int]$BrokerPort = 1884,
    [switch]$RemoveImage
)

$composeFile = Join-Path $PSScriptRoot 'docker-compose.hil.yml'
$stateDir = Join-Path $env:LOCALAPPDATA 'smartkey-hil'
$statePath = Join-Path $stateDir 'stack-state.json'
#created by the demo profile of the backend
$ownerEmail = 'demo@smartkey.local'

function New-Secret([int]$byteCount) {
    $bytes = New-Object byte[] $byteCount
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    [Convert]::ToBase64String($bytes)
}

function New-Password {
    (New-Secret 18).Replace('+', 'a').Replace('/', 'b').Replace('=', 'c')
}

function Read-State {
    if (-not (Test-Path $statePath)) { return $null }
    Get-Content -Raw $statePath | ConvertFrom-Json
}

function Set-StackVariables($state) {
    $env:HIL_STACK_DB_PASSWORD = $state.dbPassword
    $env:HIL_STACK_OWNER_PASSWORD = $state.ownerPassword
    $env:HIL_STACK_JWT_SECRET = $state.jwtSecret
    $env:HIL_STACK_ACCESS_PEPPER = $state.accessPepper
    $env:HIL_STACK_MESSAGE_KEY = $state.messageKey
    $env:HIL_STACK_ICAL_KEY = $state.icalKey
    $env:HIL_STACK_BACKEND_PORT = "$($state.backendPort)"
    $env:HIL_STACK_BROKER_PORT = "$($state.brokerPort)"
}

if ($Action -eq 'env') {
    $state = Read-State
    if ($null -eq $state) { throw 'no test stack state, run: hil-stack.ps1 up' }
    $env:HIL_BACKEND_URL = "http://127.0.0.1:$($state.backendPort)"
    $env:HIL_OWNER_EMAIL = $ownerEmail
    $env:HIL_OWNER_PASSWORD = $state.ownerPassword
    $env:HIL_BROKER_HOST = '127.0.0.1'
    $env:HIL_BROKER_PORT = "$($state.brokerPort)"
    Write-Host 'HIL_BACKEND_URL, HIL_OWNER_EMAIL, HIL_OWNER_PASSWORD, HIL_BROKER_HOST and HIL_BROKER_PORT set for this session'
    return
}

if ($Action -eq 'down') {
    $state = Read-State
    if ($null -ne $state) {
        Set-StackVariables $state
    } else {
        foreach ($name in 'HIL_STACK_DB_PASSWORD', 'HIL_STACK_OWNER_PASSWORD', 'HIL_STACK_JWT_SECRET', 'HIL_STACK_ACCESS_PEPPER', 'HIL_STACK_MESSAGE_KEY', 'HIL_STACK_ICAL_KEY') {
            Set-Item -Path "env:$name" -Value 'unused'
        }
    }
    docker compose -f $composeFile down -v --remove-orphans
    if ($RemoveImage) { docker image rm smartkey-hil-backend:local | Out-Null }
    Remove-Item -Force -ErrorAction SilentlyContinue $statePath
    Write-Host 'test stack removed'
    return
}

#up
$state = Read-State
if ($null -eq $state) {
    New-Item -ItemType Directory -Force -Path $stateDir | Out-Null
    $state = [pscustomobject]@{
        ownerPassword = (New-Password)
        dbPassword = (New-Password)
        jwtSecret = (New-Secret 32)
        accessPepper = (New-Secret 32)
        messageKey = (New-Secret 32)
        icalKey = (New-Secret 32)
        backendPort = $BackendPort
        brokerPort = $BrokerPort
    }
    $json = $state | ConvertTo-Json
    [System.IO.File]::WriteAllText($statePath, $json, (New-Object System.Text.UTF8Encoding($false)))
}
Set-StackVariables $state

docker compose -f $composeFile up -d --build --wait --wait-timeout 600
if ($LASTEXITCODE -ne 0) { throw 'the test stack did not become healthy' }
Write-Host "test stack ready: backend http://127.0.0.1:$($state.backendPort), broker 127.0.0.1:$($state.brokerPort)"
Write-Host 'next: . .\tests\hil\stack\hil-stack.ps1 env'
