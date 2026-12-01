#requires -Version 5.1
<#
.SYNOPSIS
  end-to-end test setup for the esp32 key box (dev only).
.DESCRIPTION
  default: login, cabin, key box, slot 1, manual reservation valid now, arrival code on screen.
  -Status : last events, last commands and the reservation status.
  -Cleanup: cancels the test reservation.
  the password is read as a secure string and never saved. the token stays in memory.
  the arrival code is printed once and never written to a file.
#>
[CmdletBinding()]
param(
    [switch]$Status,
    [switch]$Cleanup,
    [string]$BaseUrl = 'http://localhost:8080',
    [string]$DeviceId = 'box-esp-01',
    [int]$SlotNumber = 1
)

$ErrorActionPreference = 'Stop'
$BaseUrl = $BaseUrl.TrimEnd('/')
$TestGuestName = 'SmartKey Box Test'
$TestCabinName = 'SmartKey Test Cabin'
$script:Token = $null

if ($Status -and $Cleanup) {
    Write-Host 'use only one of -Status and -Cleanup.' -ForegroundColor Red
    exit 1
}

function Get-ErrorText($err) {
    $response = $err.Exception.Response
    if ($null -eq $response) {
        return "cannot reach $BaseUrl. is the backend running? ($($err.Exception.Message))"
    }
    $code = [int]$response.StatusCode
    $detail = ''
    try {
        $reader = New-Object System.IO.StreamReader($response.GetResponseStream())
        $raw = $reader.ReadToEnd()
        $reader.Close()
        $problem = $raw | ConvertFrom-Json
        if ($problem.detail) { $detail = [string]$problem.detail }
        elseif ($problem.title) { $detail = [string]$problem.title }
    } catch {
        $detail = ''
    }
    return @{ Code = $code; Detail = $detail }
}

#one place that calls the api and turns http errors into readable messages
function Invoke-Api {
    param([string]$Method, [string]$Path, $Body = $null, [switch]$AllowConflict)
    $params = @{
        Method      = $Method
        Uri         = "$BaseUrl$Path"
        ContentType = 'application/json'
        Headers     = @{ Accept = 'application/json' }
    }
    if ($script:Token) { $params.Headers.Authorization = "Bearer $($script:Token)" }
    if ($null -ne $Body) { $params.Body = ($Body | ConvertTo-Json -Depth 5 -Compress) }
    try {
        return Invoke-RestMethod @params
    } catch {
        $info = Get-ErrorText $_
        if ($info -is [string]) { throw $info }
        if ($AllowConflict -and $info.Code -eq 409) { return $null }
        throw (Format-ApiError $info.Code $info.Detail $Path)
    }
}

function Format-ApiError($code, $detail, $path) {
    if ($detail -like '*property not found for owner*') {
        return 'this account has no property. log in as the OWNER of a property (the owner who registered the property), then run again.'
    }
    switch ($code) {
        401 { return 'login failed or the session expired (401). check the email and the password.' }
        403 { return "this account is not allowed to do that (403) on $path. use an OWNER account, not STAFF or a guest." }
        404 { return "not found (404) on ${path}: $detail" }
        409 { return "conflict (409) on ${path}: $detail" }
        429 { return 'too many requests (429). wait a minute and run again.' }
        default { return "api error $code on ${path}: $detail" }
    }
}

function Read-OwnerLogin {
    $email = Read-Host 'owner email'
    $secure = Read-Host 'owner password' -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try {
        $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
        $auth = Invoke-Api -Method POST -Path '/api/auth/login' -Body @{ email = $email.Trim(); password = $plain }
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
        $plain = $null
        $secure.Dispose()
    }
    if (-not $auth.accessToken) { throw 'login answered without an access token.' }
    $script:Token = $auth.accessToken
    Write-Host 'logged in.' -ForegroundColor Green
}

function Get-List($path) {
    $items = @(Invoke-Api -Method GET -Path $path)
    return @($items | Where-Object { $null -ne $_ })
}

function Format-Time($value) {
    if ($null -eq $value) { return '-' }
    if ($value -is [datetime]) { return $value.ToUniversalTime().ToString('yyyy-MM-dd HH:mm:ss') + 'Z' }
    return [string]$value
}

function Get-IsoUtc([datetime]$value) {
    return $value.ToUniversalTime().ToString("yyyy-MM-dd'T'HH:mm:ss'Z'")
}

function Find-Box {
    $boxes = Get-List '/api/key-boxes'
    return ($boxes | Where-Object { $_.deviceId -eq $DeviceId } | Select-Object -First 1)
}

function Get-SlotOf($box) {
    return (@($box.slots) | Where-Object { $_.slotNumber -eq $SlotNumber } | Select-Object -First 1)
}

function Get-OrCreateBox {
    $box = Find-Box
    if ($box) { return @{ Box = $box; Created = $false } }
    $created = Invoke-Api -Method POST -Path '/api/key-boxes' -Body @{ deviceId = $DeviceId; name = 'ESP32 test box' } -AllowConflict
    #on 409 somebody else or an earlier run registered it, read it again
    $box = Find-Box
    if (-not $box) { throw "key box $DeviceId exists but belongs to another owner, or cannot be read." }
    return @{ Box = $box; Created = ($null -ne $created) }
}

#first cabin that no slot uses, or a new test cabin
function Get-OrCreateCabin($allBoxes) {
    $usedCabins = @($allBoxes | ForEach-Object { @($_.slots) } | ForEach-Object { $_.cabinId })
    $cabins = Get-List '/api/cabins'
    $free = $cabins | Where-Object { $_.active -and ($usedCabins -notcontains $_.id) } | Select-Object -First 1
    if ($free) { return @{ Cabin = $free; Created = $false } }
    $body = @{ name = $TestCabinName; description = 'cabin for the key box test'; capacity = 2;
               houseRules = ''; facilities = @(); featured = $false }
    $created = Invoke-Api -Method POST -Path '/api/cabins' -Body $body
    return @{ Cabin = $created; Created = $true }
}

function Find-TestReservation($cabinId) {
    $from = Get-IsoUtc ((Get-Date).AddDays(-3))
    $to = Get-IsoUtc ((Get-Date).AddDays(5))
    $path = "/api/reservations?cabinId=$cabinId&from=$([uri]::EscapeDataString($from))&to=$([uri]::EscapeDataString($to))"
    $all = Get-List $path
    $open = $all | Where-Object { $_.guestName -eq $TestGuestName -and ($_.status -in @('CONFIRMED', 'CHECKED_IN', 'OVERDUE')) }
    return ($open | Sort-Object checkIn -Descending | Select-Object -First 1)
}

function Get-BoxAndCabin {
    $box = Find-Box
    if (-not $box) { throw "key box $DeviceId was not found for this owner. run the script without parameters first." }
    $slot = Get-SlotOf $box
    if (-not $slot) { throw "slot $SlotNumber of $DeviceId has no cabin. run the script without parameters first." }
    return @{ Box = $box; Slot = $slot }
}

function Invoke-Setup {
    Read-OwnerLogin

    $boxResult = Get-OrCreateBox
    $box = $boxResult.Box
    $slot = Get-SlotOf $box
    $cabinCreated = $false
    if ($slot) {
        $cabin = Invoke-Api -Method GET -Path "/api/cabins/$($slot.cabinId)"
    } else {
        $cabinResult = Get-OrCreateCabin (Get-List '/api/key-boxes')
        $cabin = $cabinResult.Cabin
        $cabinCreated = $cabinResult.Created
        $null = Invoke-Api -Method POST -Path "/api/key-boxes/$($box.id)/slots" -Body @{ slotNumber = $SlotNumber; cabinId = $cabin.id }
    }

    $reservation = Find-TestReservation $cabin.id
    $reused = $null -ne $reservation
    if (-not $reservation) {
        $body = @{
            cabinId    = $cabin.id
            guestName  = $TestGuestName
            guestEmail = 'box-test@example.com'
            guestCount = 1
            checkIn    = Get-IsoUtc ((Get-Date).AddHours(-3))
            checkOut   = Get-IsoUtc ((Get-Date).AddDays(1))
        }
        $reservation = Invoke-Api -Method POST -Path '/api/reservations/manual' -Body $body
    }

    $issued = Invoke-Api -Method POST -Path "/api/reservations/$($reservation.id)/access-code"

    Write-Host ''
    Write-Host '=============================================' -ForegroundColor Yellow
    Write-Host "  ARRIVAL CODE: $($issued.arrivalCode)" -ForegroundColor Yellow
    Write-Host '=============================================' -ForegroundColor Yellow
    Write-Host "type these 6 digits on the box keypad (valid until $(Format-Time $issued.arrivalUntil))."
    Write-Host 'the code is shown only now. it is not saved anywhere. run the script again to get a new one.'
    Write-Host ''
    Write-Host 'summary' -ForegroundColor Cyan
    Write-Host ("- cabin      : {0}{1}" -f $cabin.name, $(if ($cabinCreated) { ' (created now)' } else { '' }))
    Write-Host ("- key box    : {0}{1}" -f $DeviceId, $(if ($boxResult.Created) { ' (registered now)' } else { '' }))
    Write-Host ("- slot       : {0} -> {1}" -f $SlotNumber, $cabin.name)
    Write-Host ("- reservation: {0}{1}" -f $reservation.status, $(if ($reused) { ' (existing test reservation reused)' } else { ' (created now)' }))
    if ($boxResult.Created) {
        Write-Host 'note: the box was registered now. its mqtt password is not shown by this script; use your existing provisioning for the broker account.' -ForegroundColor DarkYellow
    }
    Write-Host ''
    Write-Host 'next' -ForegroundColor Cyan
    Write-Host '1. make sure the box is online (the OLED is not in DEGRADED).'
    Write-Host '2. type the code on the keypad, open the door, take the key.'
    Write-Host "3. run: .\tools\dev-box-test.ps1 -Status"
    Write-Host '4. when done: .\tools\dev-box-test.ps1 -Cleanup'
}

function Invoke-StatusReport {
    Read-OwnerLogin
    $found = Get-BoxAndCabin
    $box = $found.Box
    $cabinId = $found.Slot.cabinId

    Write-Host ''
    Write-Host ("box {0}: online={1} mode={2} lastSeen={3}" -f $box.deviceId, $box.online, $box.mode, (Format-Time $box.lastSeenAt)) -ForegroundColor Cyan
    Write-Host ("slot {0}: key={1} door={2}" -f $found.Slot.slotNumber, $found.Slot.keyState, $found.Slot.doorState)

    $events = Get-List "/api/key-boxes/$($box.id)/events?limit=15"
    Write-Host ''
    Write-Host 'last events (oldest first)' -ForegroundColor Cyan
    foreach ($e in ($events | Sort-Object occurredAt)) {
        Write-Host ("{0}  {1,-24} slot={2}" -f (Format-Time $e.occurredAt), $e.type, $(if ($null -eq $e.slotNumber) { '-' } else { $e.slotNumber }))
    }
    if ($events.Count -eq 0) { Write-Host '(none)' }

    $commands = Get-List "/api/key-boxes/$($box.id)/commands?limit=10"
    Write-Host ''
    Write-Host 'last commands (oldest first)' -ForegroundColor Cyan
    foreach ($c in ($commands | Sort-Object createdAt)) {
        Write-Host ("{0}  {1,-8} {2,-9} attempts={3} acked={4}" -f (Format-Time $c.createdAt), $c.type, $c.status, $c.attempts, (Format-Time $c.ackedAt))
    }
    if ($commands.Count -eq 0) { Write-Host '(none)' }

    $reservation = Find-TestReservation $cabinId
    Write-Host ''
    Write-Host 'test reservation' -ForegroundColor Cyan
    if ($reservation) {
        Write-Host ("status: {0} (check-in {1}, check-out {2})" -f $reservation.status, (Format-Time $reservation.checkIn), (Format-Time $reservation.checkOut))
    } else {
        Write-Host 'no open test reservation found (cancelled, finished or never created).'
    }

    $types = @($events | ForEach-Object { [string]$_.type })
    $unlockAcked = @($commands | Where-Object { $_.type -eq 'UNLOCK' -and $_.status -eq 'ACKED' }).Count -gt 0
    $checkedIn = $null -ne $reservation -and $reservation.status -eq 'CHECKED_IN'
    Write-Host ''
    Write-Host 'checklist' -ForegroundColor Cyan
    Write-Host ("[{0}] SCAN_ACCEPTED" -f $(if ($types -contains 'SCAN_ACCEPTED') { 'x' } else { ' ' }))
    Write-Host ("[{0}] UNLOCK acked" -f $(if ($unlockAcked) { 'x' } else { ' ' }))
    Write-Host ("[{0}] DOOR_OPENED" -f $(if ($types -contains 'DOOR_OPENED') { 'x' } else { ' ' }))
    Write-Host ("[{0}] KEY_REMOVED" -f $(if ($types -contains 'KEY_REMOVED') { 'x' } else { ' ' }))
    Write-Host ("[{0}] reservation CHECKED_IN" -f $(if ($checkedIn) { 'x' } else { ' ' }))
}

function Invoke-CleanupTest {
    Read-OwnerLogin
    $found = Get-BoxAndCabin
    $reservation = Find-TestReservation $found.Slot.cabinId
    if (-not $reservation) {
        Write-Host 'no open test reservation found, nothing to cancel.'
        return
    }
    if ($reservation.status -eq 'CHECKED_IN' -or $reservation.status -eq 'OVERDUE') {
        throw "the test reservation is $($reservation.status) and cannot be cancelled by the api. check it out from the portal."
    }
    $result = Invoke-Api -Method POST -Path "/api/reservations/$($reservation.id)/cancel" -Body @{ reason = 'dev box test cleanup' }
    Write-Host "test reservation cancelled (status: $($result.status))." -ForegroundColor Green
}

try {
    if ($Status) { Invoke-StatusReport }
    elseif ($Cleanup) { Invoke-CleanupTest }
    else { Invoke-Setup }
} catch {
    Write-Host ''
    Write-Host "error: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
