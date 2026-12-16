#one-time provisioning of the smartkey esp32 board over the serial console
#usage: powershell -ExecutionPolicy Bypass -File firmware\tools\provision.ps1
#the wifi password is read as a secure string, never printed, logged or saved

$ErrorActionPreference = 'Stop'

$BaudRate = 115200
$LineMax = 319
$ContainerName = 'smartkey-mosquitto'

function Stop-Script([string]$message) {
    Write-Host ''
    Write-Host "ERROR: $message" -ForegroundColor Red
    exit 1
}

function Read-Default([string]$prompt, [string]$default) {
    $answer = Read-Host "$prompt [$default]"
    if ([string]::IsNullOrWhiteSpace($answer)) { return $default }
    return $answer.Trim()
}

#--- serial port ---

function Select-SerialPort {
    $names = [System.IO.Ports.SerialPort]::GetPortNames()
    if (-not $names) { Stop-Script 'no serial port found. connect the board with a data usb cable and install the usb-serial driver (cp210x or ch340).' }
    $described = @()
    foreach ($name in ($names | Sort-Object)) {
        $label = ''
        try {
            $device = Get-CimInstance Win32_PnPEntity | Where-Object { $_.Name -match "\($name\)" } | Select-Object -First 1
            if ($device) { $label = $device.Name }
        } catch { }
        $described += [pscustomobject]@{ Port = $name; Label = $label }
    }
    #bluetooth ports are never the board
    $usb = @($described | Where-Object { $_.Label -notmatch 'Bluetooth' -and ($_.Label -match 'USB|CP210|CH34|CH910|Silicon|UART' -or $_.Label -eq '') })
    if ($usb.Count -eq 1) {
        Write-Host "serial port: $($usb[0].Port) $($usb[0].Label)"
        return $usb[0].Port
    }
    Write-Host 'several serial ports found:'
    $list = if ($usb.Count -gt 1) { $usb } else { $described }
    foreach ($item in $list) { Write-Host "  $($item.Port)  $($item.Label)" }
    $choice = (Read-Host 'which port is the board (for example COM3)').Trim().ToUpper()
    if (-not ($list | Where-Object { $_.Port -eq $choice })) { Stop-Script "$choice is not in the list." }
    return $choice
}

function Open-SerialPort([string]$name) {
    $port = New-Object System.IO.Ports.SerialPort $name, $BaudRate, ([System.IO.Ports.Parity]::None), 8, ([System.IO.Ports.StopBits]::One)
    #keep dtr and rts low so opening the port does not hold the board in reset
    $port.DtrEnable = $false
    $port.RtsEnable = $false
    $port.ReadTimeout = 500
    $port.WriteTimeout = 2000
    try {
        $port.Open()
    } catch [System.UnauthorizedAccessException] {
        $port.Dispose()
        Stop-Script "$name is busy. close the serial monitor (pio device monitor, putty, arduino, vs code) and run the script again."
    } catch {
        $port.Dispose()
        Stop-Script "cannot open $name : $($_.Exception.Message)"
    }
    return $port
}

#--- network ---

function Get-WifiIPv4 {
    try {
        $adapters = Get-NetAdapter | Where-Object {
            $_.Status -eq 'Up' -and ($_.PhysicalMediaType -match '802\.11' -or $_.InterfaceDescription -match 'Wi-?Fi|Wireless|WLAN')
        }
        foreach ($adapter in $adapters) {
            $address = Get-NetIPAddress -InterfaceIndex $adapter.ifIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue |
                Where-Object { $_.IPAddress -notmatch '^169\.254\.' } | Select-Object -First 1
            if ($address) { return $address.IPAddress }
        }
    } catch { }
    return $null
}

function Test-IPv4([string]$text) {
    if ($text -notmatch '^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$') { return $false }
    foreach ($i in 1..4) { if ([int]$Matches[$i] -gt 255) { return $false } }
    return $true
}

function Test-FirewallRule([int]$port) {
    #true: a rule exists, false: none, null: could not be checked
    try {
        $rules = Get-NetFirewallRule -Direction Inbound -Enabled True -Action Allow -ErrorAction Stop
        foreach ($rule in $rules) {
            $filter = $rule | Get-NetFirewallPortFilter
            if ($filter.Protocol -eq 'TCP' -and ($filter.LocalPort -contains "$port")) { return $true }
        }
        return $false
    } catch {
        return $null
    }
}

#--- console ---

function Read-Reply($port, [int]$idleMs, [int]$maxMs) {
    $builder = New-Object System.Text.StringBuilder
    $clock = [System.Diagnostics.Stopwatch]::StartNew()
    $lastData = -1
    while ($clock.ElapsedMilliseconds -lt $maxMs) {
        if ($port.BytesToRead -gt 0) {
            [void]$builder.Append($port.ReadExisting())
            $lastData = $clock.ElapsedMilliseconds
        } elseif ($lastData -ge 0 -and ($clock.ElapsedMilliseconds - $lastData) -gt $idleMs) {
            break
        }
        Start-Sleep -Milliseconds 25
    }
    return $builder.ToString()
}

#the board echoes typed secrets as *, this hides the echoed wifi and mqtt lines and any password value anyway
function Format-Reply([string]$text) {
    $lines = @()
    foreach ($line in ($text -split "[\r\n]+")) {
        $clean = ($line -replace '[^\x20-\x7E]', '').Trim()
        if ($clean -eq '') { continue }
        if ($clean -match '^(wifi2?|mqtt)\s+(?!\w+:)') {
            $clean = "$($Matches[1]) ... (echo hidden)"
        } elseif ($clean -match '^(.*password\s*:\s*)(.*)$') {
            $prefix = $Matches[1]
            $value = $Matches[2]
            if ($value -ne 'set' -and $value -ne 'not set') { $clean = "$prefix***" }
        }
        $lines += $clean
    }
    return $lines
}

function Send-Bytes($port, [byte[]]$bytes) {
    #small chunks, the console reads one character at a time at low priority
    for ($offset = 0; $offset -lt $bytes.Length; $offset += 16) {
        $count = [Math]::Min(16, $bytes.Length - $offset)
        $port.Write($bytes, $offset, $count)
        Start-Sleep -Milliseconds 10
    }
}

function Send-Command($port, [string]$line, [int]$idleMs = 700, [int]$maxMs = 5000) {
    if ($line -match '[^\x20-\x7E]') { Stop-Script 'the console accepts only printable ascii characters.' }
    if ($line.Length -gt $LineMax) { Stop-Script "the command is longer than the console limit of $LineMax characters." }
    $port.DiscardInBuffer()
    Send-Bytes $port ([System.Text.Encoding]::ASCII.GetBytes($line + "`r"))
    return Format-Reply (Read-Reply $port $idleMs $maxMs)
}

#console quoting: double quotes group a value, a backslash escapes the next character
function Quote-Arg([string]$value) {
    return '"' + ($value -replace '([\\"])', '\$1') + '"'
}

#wifi <ssid> <password>, or wifi2 <ssid> <password> <host> when a host is given
function Send-WifiCommand($port, [string]$ssid, [System.Security.SecureString]$password, [string]$command = 'wifi', [string]$hostName = '') {
    #the plain text exists only in these char and byte buffers, cleared right after sending
    $bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($password)
    $chars = New-Object 'System.Collections.Generic.List[char]'
    $bytes = $null
    try {
        $plain = [System.Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
        foreach ($c in ("$command " + (Quote-Arg $ssid) + ' ').ToCharArray()) { $chars.Add($c) }
        $chars.Add([char]'"')
        foreach ($c in $plain.ToCharArray()) {
            if ([int]$c -lt 0x20 -or [int]$c -gt 0x7E) { Stop-Script 'the wifi password has a character the console cannot take (only printable ascii).' }
            if ($c -eq '"' -or $c -eq '\') { $chars.Add([char]'\') }
            $chars.Add($c)
        }
        $chars.Add([char]'"')
        if ($hostName -ne '') {
            foreach ($c in (' ' + $hostName).ToCharArray()) { $chars.Add($c) }
        }
        if ($chars.Count -gt $LineMax) { Stop-Script "the $command command is longer than the console limit of $LineMax characters." }
        $chars.Add([char]"`r")
        $bytes = New-Object byte[] $chars.Count
        for ($i = 0; $i -lt $chars.Count; $i++) { $bytes[$i] = [byte]$chars[$i] }
        $port.DiscardInBuffer()
        Send-Bytes $port $bytes
        return Format-Reply (Read-Reply $port 700 5000)
    } finally {
        [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
        $plain = $null
        for ($i = 0; $i -lt $chars.Count; $i++) { $chars[$i] = [char]0 }
        if ($bytes) { [Array]::Clear($bytes, 0, $bytes.Length) }
    }
}

function Assert-Saved($reply, [string]$what) {
    if (-not ($reply | Where-Object { $_ -match '^saved,' })) {
        Stop-Script "the board did not save the $what settings. nothing was rebooted."
    }
}

#--- main ---

Write-Host 'smartkey board provisioning'
Write-Host ''

$portName = Select-SerialPort

$wifiIp = Get-WifiIPv4
if ($wifiIp) {
    #the detected address is the one of the network the laptop is on now, run the script on the primary network
    Write-Host "the laptop's .local name also works and does not depend on the address the router gives: $($env:COMPUTERNAME.ToLower()).local"
    $brokerHost = Read-Default 'broker on the primary network (this laptop: wifi ipv4 or .local name)' $wifiIp
} else {
    Write-Host 'no wifi ipv4 address detected.'
    $brokerHost = (Read-Host 'broker (this laptop: ipv4 or .local name)').Trim()
}
if (-not (Test-IPv4 $brokerHost) -and ($brokerHost -match '^[\d.]+$' -or $brokerHost -notmatch '^[A-Za-z0-9.-]{1,63}$')) {
    Stop-Script "'$brokerHost' is not a valid ipv4 address or host name."
}
$brokerPortText = Read-Default 'broker port' '1883'
if ($brokerPortText -notmatch '^\d+$' -or [int]$brokerPortText -lt 1 -or [int]$brokerPortText -gt 65535) { Stop-Script "'$brokerPortText' is not a valid port." }
$brokerPort = [int]$brokerPortText

$ssid = Read-Host 'wifi ssid'
if ([string]::IsNullOrEmpty($ssid)) { Stop-Script 'the wifi ssid cannot be empty.' }
if ($ssid -match '[^\x20-\x7E]') { Stop-Script 'the ssid has a character the console cannot take (only printable ascii). the board cannot be provisioned with this ssid over the console.' }
if ($ssid -match '[ "\\]') { Write-Host 'note: the ssid has spaces or special characters, it is sent in double quotes with escapes (the console supports this).' }
$wifiPassword = Read-Host 'wifi password (empty for an open network)' -AsSecureString

$deviceId = Read-Default 'device id' 'box-esp-01'
if ($deviceId -notmatch '^[A-Za-z0-9_-]{1,64}$') { Stop-Script 'the device id may contain only letters, digits, _ and -, at most 64 characters.' }
$slotText = Read-Default 'slot' '1'
if ($slotText -notmatch '^\d+$' -or [int]$slotText -lt 1) { Stop-Script 'the slot must be an integer of at least 1.' }

#optional backup network (for example the phone hotspot), a test and development aid
$backupSsid = ''
$backupPassword = $null
$backupHost = ''
Write-Host ''
Write-Host 'backup network: optional, for tests away from the primary network (for example a phone hotspot).'
Write-Host 'answering n leaves the backup network stored on the board as it is (wifi2 clear in the console removes it).'
if ((Read-Host 'configure the backup network now? (y/n)') -match '^[yY]') {
    $backupSsid = Read-Host 'backup wifi ssid'
    if ([string]::IsNullOrEmpty($backupSsid)) { Stop-Script 'the backup ssid cannot be empty.' }
    if ($backupSsid -match '[^\x20-\x7E]') { Stop-Script 'the backup ssid has a character the console cannot take (only printable ascii).' }
    $backupPassword = Read-Host 'backup wifi password (empty for an open network)' -AsSecureString
    $localName = "$($env:COMPUTERNAME.ToLower()).local"
    Write-Host "broker host on the backup network: this laptop's .local name, or its ipv4 address on that network if .local does not work"
    $backupHost = Read-Default 'backup broker host' $localName
    if ($backupHost -notmatch '^[A-Za-z0-9.-]{1,63}$') { Stop-Script "'$backupHost' is not a valid host (letters, digits, . and -, at most 63)." }
}

Write-Host ''
Write-Host "board port : $portName"
Write-Host "wifi ssid  : $ssid"
Write-Host "broker     : ${brokerHost}:$brokerPort"
Write-Host "device id  : $deviceId, slot $slotText"
if ($backupSsid -ne '') { Write-Host "backup     : $backupSsid, broker ${backupHost}:$brokerPort" } else { Write-Host 'backup     : unchanged' }
if ((Read-Host 'send to the board? (y/n)') -notmatch '^[yY]') { Stop-Script 'cancelled, nothing was sent.' }

$port = Open-SerialPort $portName
try {
    #opening the port can restart the board, wait for it and drop the boot output
    Start-Sleep -Milliseconds 2000
    [void](Read-Reply $port 500 1500)
    [void](Send-Command $port '' 300 600)

    Write-Host ''
    Write-Host '> wifi (ssid and password hidden)'
    $reply = Send-WifiCommand $port $ssid $wifiPassword
    $reply | ForEach-Object { Write-Host "  $_" }
    Assert-Saved $reply 'wifi'

    Write-Host "> mqtt ${brokerHost} $brokerPort"
    $reply = Send-Command $port "mqtt $brokerHost $brokerPort"
    $reply | ForEach-Object { Write-Host "  $_" }
    Assert-Saved $reply 'mqtt'

    Write-Host "> device $deviceId $slotText"
    $reply = Send-Command $port "device $deviceId $slotText"
    $reply | ForEach-Object { Write-Host "  $_" }
    Assert-Saved $reply 'device'

    if ($backupSsid -ne '') {
        Write-Host "> wifi2 (ssid and password hidden) $backupHost"
        $reply = Send-WifiCommand $port $backupSsid $backupPassword 'wifi2' $backupHost
        $reply | ForEach-Object { Write-Host "  $_" }
        Assert-Saved $reply 'backup wifi'
    }

    Write-Host '> show'
    $reply = Send-Command $port 'show'
    $reply | ForEach-Object { Write-Host "  $_" }
    if (-not ($reply | Where-Object { $_ -match '^configuration:\s*complete' })) {
        Stop-Script 'the board reports an incomplete configuration. nothing was rebooted.'
    }

    Write-Host '> reboot'
    try {
        $reply = Send-Command $port 'reboot' 1500 6000
        $reply | ForEach-Object { Write-Host "  $_" }
    } catch {
        Write-Host '  the port closed during the restart, this is normal.'
    }
} finally {
    $wifiPassword.Dispose()
    if ($backupPassword) { $backupPassword.Dispose() }
    if ($port.IsOpen) { $port.Close() }
    $port.Dispose()
}

#--- firewall ---

Write-Host ''
$firewall = Test-FirewallRule $brokerPort
if ($firewall -eq $true) {
    Write-Host "firewall: an inbound allow rule for tcp $brokerPort exists."
} else {
    if ($null -eq $firewall) { Write-Host 'firewall: the rules could not be read, check them manually.' }
    else { Write-Host "firewall: no inbound allow rule for tcp $brokerPort was found, so the board may not reach the broker." }
    Write-Host 'run this in a powershell opened as administrator (the script does not run it):'
    Write-Host "  New-NetFirewallRule -DisplayName 'SmartKey MQTT $brokerPort' -Direction Inbound -Protocol TCP -LocalPort $brokerPort -Action Allow -Profile Private -RemoteAddress LocalSubnet"
    try {
        $category = (Get-NetConnectionProfile | Where-Object { $_.IPv4Connectivity -ne 'Disconnected' -and $_.InterfaceAlias -match 'Wi-?Fi|Wireless|WLAN' } | Select-Object -First 1).NetworkCategory
        if ($category -eq 'Public') { Write-Host '  note: the wifi network is set to Public, the rule above applies to Private only; set the network to Private or change -Profile.' }
    } catch { }
}

#--- next step ---

Write-Host ''
Write-Host 'done. to watch what the board publishes, run:'
Write-Host "  docker exec $ContainerName mosquitto_sub -v -t 'smartkey/devices/$deviceId/#'"
