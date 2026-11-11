$ErrorActionPreference = 'Stop'

$BaseUrl = 'http://localhost:8080'
$script:Passed = 0
$script:Failed = 0

function Convert-SecureStringToPlainText {
    param(
        [Parameter(Mandatory = $true)]
        [System.Security.SecureString]$SecureValue
    )

    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($SecureValue)
    try {
        return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
    }
    finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
    }
}

function Invoke-SmartKeyApi {
    param(
        [Parameter(Mandatory = $true)][string]$Method,
        [Parameter(Mandatory = $true)][string]$Path,
        [string]$Token,
        [object]$JsonBody
    )

    $headers = @{ Accept = 'application/json' }

    if (-not [string]::IsNullOrWhiteSpace($Token)) {
        $headers.Authorization = "Bearer $Token"
    }

    $request = @{
        Uri             = "$BaseUrl$Path"
        Method          = $Method
        Headers         = $headers
        UseBasicParsing = $true
        ErrorAction     = 'Stop'
    }

    if ($null -ne $JsonBody) {
        $request.ContentType = 'application/json'
        $request.Body = ($JsonBody | ConvertTo-Json -Depth 8 -Compress)
    }

    try {
        $response = Invoke-WebRequest @request

        return [pscustomobject]@{
            Status = [int]$response.StatusCode
            Body   = [string]$response.Content
        }
    }
    catch {
        $webResponse = $_.Exception.Response

        if ($null -eq $webResponse) {
            throw "Cannot call $Path. Check backend availability. $($_.Exception.Message)"
        }

        $responseType = $webResponse.GetType().FullName
        $status = [int]$webResponse.StatusCode
        $bodyText = ''

        # Windows PowerShell 5.1 / .NET HttpWebResponse
        # PowerShell 7 / .NET HttpResponseMessage
        if ($responseType -eq 'System.Net.Http.HttpResponseMessage') {
            if ($null -ne $webResponse.Content) {
                $bodyText = $webResponse.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            }
        }
        else {
            try {
                $stream = $webResponse.GetResponseStream()

                if ($null -ne $stream) {
                    $reader = New-Object System.IO.StreamReader($stream)

                    try {
                        $bodyText = $reader.ReadToEnd()
                    }
                    finally {
                        $reader.Dispose()
                    }
                }
            }
            catch {}
        }

        return [pscustomobject]@{
            Status = $status
            Body   = $bodyText
        }
    }
}

function Parse-JsonBody {
    param([string]$Body)

    if ([string]::IsNullOrWhiteSpace($Body)) {
        return $null
    }

    return ($Body | ConvertFrom-Json)
}

function Record-Test {
    param(
        [string]$Name,
        [int]$Actual,
        [int]$Expected
    )

    if ($Actual -eq $Expected) {
        $script:Passed++
        Write-Host "[PASS] $Name (HTTP $Actual)" -ForegroundColor Green
    }
    else {
        $script:Failed++
        Write-Host "[FAIL] $Name - Expected HTTP $Expected, received HTTP $Actual" -ForegroundColor Red
    }
}

function Record-Condition {
    param(
        [string]$Name,
        [bool]$Condition,
        [string]$Details = ''
    )

    if ($Condition) {
        $script:Passed++
        Write-Host "[PASS] $Name" -ForegroundColor Green
    }
    else {
        $script:Failed++
        Write-Host "[FAIL] $Name $Details" -ForegroundColor Red
    }
}

Write-Host ''
Write-Host 'SMARTKEY - STEP 2 API VALIDATION' -ForegroundColor Cyan
Write-Host "Backend: $BaseUrl" -ForegroundColor DarkGray
Write-Host 'Tokens are obtained automatically and are never displayed.' -ForegroundColor DarkGray
Write-Host ''

$cabinAId = Read-Host 'Owner A cabin UUID'

try {
    [void][guid]::Parse($cabinAId)
}
catch {
    throw 'Invalid cabin UUID.'
}

$ownerAEmail = Read-Host 'Owner A email'
$ownerAPasswordSecure = Read-Host 'Owner A password' -AsSecureString

$ownerBEmail = Read-Host 'Owner B email'

if ([string]::Equals(
    $ownerAEmail.Trim(),
    $ownerBEmail.Trim(),
    [System.StringComparison]::OrdinalIgnoreCase
)) {
    Write-Host ''
    Write-Host 'ERROR: Owner A and Owner B must have different email addresses.' -ForegroundColor Red
    exit 2
}

$ownerBPasswordSecure = Read-Host 'Owner B password' -AsSecureString

$ownerAPassword = Convert-SecureStringToPlainText $ownerAPasswordSecure
$ownerBPassword = Convert-SecureStringToPlainText $ownerBPasswordSecure

try {

    # 1. HEALTH

    $health = Invoke-SmartKeyApi -Method GET -Path '/actuator/health'

    Record-Test 'Health endpoint' $health.Status 200


    # 2. LOGIN OWNER A

    $loginA = Invoke-SmartKeyApi -Method POST -Path '/api/auth/login' -JsonBody @{
        email = $ownerAEmail
        password = $ownerAPassword
    }

    Record-Test 'Login Owner A' $loginA.Status 200

    if ($loginA.Status -ne 200) {
        throw 'Owner A login failed.'
    }

    $authA = Parse-JsonBody $loginA.Body
    $tokenA = $authA.accessToken


    # 3. LOGIN OWNER B

    $loginB = Invoke-SmartKeyApi -Method POST -Path '/api/auth/login' -JsonBody @{
        email = $ownerBEmail
        password = $ownerBPassword
    }

    Record-Test 'Login Owner B' $loginB.Status 200

    if ($loginB.Status -ne 200) {
        throw 'Owner B login failed.'
    }

    $authB = Parse-JsonBody $loginB.Body
    $tokenB = $authB.accessToken


    # 4. WRONG PASSWORD

    $badLogin = Invoke-SmartKeyApi -Method POST -Path '/api/auth/login' -JsonBody @{
        email = $ownerAEmail
        password = 'Wrong-Password-SmartKey-123!'
    }

    Record-Test 'Login with incorrect password' $badLogin.Status 401


    # 5. DUPLICATE EMAIL

    $duplicate = Invoke-SmartKeyApi -Method POST -Path '/api/auth/register' -JsonBody @{
        email = $ownerAEmail
        password = $ownerAPassword
        propertyName = 'Duplicate test'
    }

    Record-Test 'Registration with duplicate email' $duplicate.Status 409


    # 6. ACCESS WITHOUT TOKEN

    $anonymousCabins = Invoke-SmartKeyApi -Method GET -Path '/api/cabins'

    Record-Test 'GET cabins without JWT' $anonymousCabins.Status 401


    # 7. OWNER A LISTS CABINS

    $listA = Invoke-SmartKeyApi -Method GET -Path '/api/cabins' -Token $tokenA

    Record-Test 'Owner A lists cabins' $listA.Status 200

    if ($listA.Status -ne 200) {
        throw 'Cannot list Owner A cabins.'
    }

    $cabinsA = @(Parse-JsonBody $listA.Body)

    $ownerAOwnsCabin = @(
        $cabinsA | Where-Object { $_.id -eq $cabinAId }
    ).Count -gt 0

    Record-Condition 'Owner A sees own cabin' $ownerAOwnsCabin


    # 8. OWNER B LISTS CABINS

    $listB = Invoke-SmartKeyApi -Method GET -Path '/api/cabins' -Token $tokenB

    Record-Test 'Owner B lists cabins' $listB.Status 200

    if ($listB.Status -ne 200) {
        throw 'Cannot list Owner B cabins.'
    }

    $cabinsB = @(Parse-JsonBody $listB.Body)

    $aCabinNotInBInitialList = @(
        $cabinsB | Where-Object { $_.id -eq $cabinAId }
    ).Count -eq 0

    Record-Condition 'Owner B cannot see cabin A' $aCabinNotInBInitialList


    # 9. CREATE CABIN FOR OWNER B

    $bCabin = $cabinsB |
        Where-Object { $_.name -eq 'Cabana munte' } |
        Select-Object -First 1

    if ($null -eq $bCabin) {

        $createB = Invoke-SmartKeyApi -Method POST -Path '/api/cabins' -Token $tokenB -JsonBody @{
            name = 'Cabana munte'
            description = 'Cabin created for Owner B isolation test'
            capacity = 6
        }

        Record-Test 'Owner B creates own cabin' $createB.Status 201

        if ($createB.Status -eq 201) {
            $bCabin = Parse-JsonBody $createB.Body
        }

    }
    else {
        Write-Host '[INFO] Owner B already has Cabana munte. Skipping creation.' -ForegroundColor Yellow
    }


    # 10. OWNER B LISTS CABINS AGAIN

    $listBAgain = Invoke-SmartKeyApi -Method GET -Path '/api/cabins' -Token $tokenB

    Record-Test 'Owner B lists cabins again' $listBAgain.Status 200

    if ($listBAgain.Status -eq 200) {

        $cabinsBAgain = @(Parse-JsonBody $listBAgain.Body)

        $bCannotSeeA = @(
            $cabinsBAgain | Where-Object { $_.id -eq $cabinAId }
        ).Count -eq 0

        Record-Condition 'Owner B does not see cabin A' $bCannotSeeA

        if ($null -ne $bCabin -and $null -ne $bCabin.id) {

            $bSeesOwnCabin = @(
                $cabinsBAgain | Where-Object { $_.id -eq $bCabin.id }
            ).Count -gt 0

            Record-Condition 'Owner B sees own cabin' $bSeesOwnCabin


            # 11. OWNER A MUST NOT SEE OWNER B CABIN

            $listAAfterB = Invoke-SmartKeyApi -Method GET -Path '/api/cabins' -Token $tokenA

            Record-Test 'Owner A lists cabins again' $listAAfterB.Status 200

            if ($listAAfterB.Status -eq 200) {

                $cabinsAAfterB = @(Parse-JsonBody $listAAfterB.Body)

                $aCannotSeeB = @(
                    $cabinsAAfterB | Where-Object { $_.id -eq $bCabin.id }
                ).Count -eq 0

                Record-Condition 'Owner A does not see cabin B' $aCannotSeeB
            }
        }
    }


    # 12. OWNER A READS OWN CABIN

    $aReadsOwn = Invoke-SmartKeyApi -Method GET -Path "/api/cabins/$cabinAId" -Token $tokenA

    Record-Test 'Owner A accesses own cabin' $aReadsOwn.Status 200


    # 13. OWNER B TRIES TO ACCESS OWNER A CABIN

    $bReadsA = Invoke-SmartKeyApi -Method GET -Path "/api/cabins/$cabinAId" -Token $tokenB

    Record-Test 'Owner B cannot access cabin A' $bReadsA.Status 404


    # 14. OWNER B TRIES TO CREATE RESERVATION FOR OWNER A CABIN

    $start = [DateTime]::UtcNow.Date.AddYears(3).AddDays(17).AddHours(14)
    $end = $start.AddDays(2)

    $manualReservation = Invoke-SmartKeyApi -Method POST -Path '/api/reservations/manual' -Token $tokenB -JsonBody @{
        cabinId = $cabinAId
        guestName = 'Isolation Test'
        guestEmail = ("isolation-{0}@example.test" -f ([guid]::NewGuid().ToString('N')))
        guestCount = 1
        checkIn = $start.ToString("yyyy-MM-ddTHH:mm:ssZ")
        checkOut = $end.ToString("yyyy-MM-ddTHH:mm:ssZ")
    }

    Record-Test 'Owner B cannot create reservation for cabin A' $manualReservation.Status 404


    # 15. REFRESH TOKEN ROTATION

    $rotationLogin = Invoke-SmartKeyApi -Method POST -Path '/api/auth/login' -JsonBody @{
        email = $ownerAEmail
        password = $ownerAPassword
    }

    Record-Test 'Separate login for refresh test' $rotationLogin.Status 200

    if ($rotationLogin.Status -eq 200) {

        $rotationAuth = Parse-JsonBody $rotationLogin.Body
        $oldRefresh = $rotationAuth.refreshToken

        $refreshResult = Invoke-SmartKeyApi -Method POST -Path '/api/auth/refresh' -JsonBody @{
            refreshToken = $oldRefresh
        }

        Record-Test 'Valid refresh token is rotated' $refreshResult.Status 200

        if ($refreshResult.Status -eq 200) {

            $newRefresh = (Parse-JsonBody $refreshResult.Body).refreshToken

            Record-Condition 'New refresh token differs from old token' ($newRefresh -ne $oldRefresh)


            # 16. REUSE OLD TOKEN

            $replayOld = Invoke-SmartKeyApi -Method POST -Path '/api/auth/refresh' -JsonBody @{
                refreshToken = $oldRefresh
            }

            Record-Test 'Reusing old refresh token is rejected' $replayOld.Status 401


            # 17. TOKEN FAMILY REVOKED

            $replayNew = Invoke-SmartKeyApi -Method POST -Path '/api/auth/refresh' -JsonBody @{
                refreshToken = $newRefresh
            }

            Record-Test 'Compromised token family is revoked' $replayNew.Status 401
        }
    }


    # 18. LOGOUT

    $logoutLogin = Invoke-SmartKeyApi -Method POST -Path '/api/auth/login' -JsonBody @{
        email = $ownerAEmail
        password = $ownerAPassword
    }

    Record-Test 'Separate login for logout test' $logoutLogin.Status 200

    if ($logoutLogin.Status -eq 200) {

        $logoutRefresh = (Parse-JsonBody $logoutLogin.Body).refreshToken

        $logoutResult = Invoke-SmartKeyApi -Method POST -Path '/api/auth/logout' -JsonBody @{
            refreshToken = $logoutRefresh
        }

        Record-Test 'Logout revokes refresh token' $logoutResult.Status 204


        # 19. REFRESH AFTER LOGOUT

        $afterLogout = Invoke-SmartKeyApi -Method POST -Path '/api/auth/refresh' -JsonBody @{
            refreshToken = $logoutRefresh
        }

        Record-Test 'Refresh after logout is rejected' $afterLogout.Status 401
    }

}
finally {

    $ownerAPassword = $null
    $ownerBPassword = $null
    $tokenA = $null
    $tokenB = $null
    $authA = $null
    $authB = $null

}


# FINAL SUMMARY

Write-Host ''
Write-Host '==============================' -ForegroundColor Cyan
Write-Host '       SMARTKEY RESULTS' -ForegroundColor Cyan
Write-Host '==============================' -ForegroundColor Cyan

Write-Host "Passed: $script:Passed" -ForegroundColor Green
Write-Host "Failed: $script:Failed" -ForegroundColor $(if ($script:Failed -eq 0) { 'Green' } else { 'Red' })

if ($script:Failed -gt 0) {
    Write-Host 'Some tests failed. Do not mark Step 2 as complete.' -ForegroundColor Yellow
    exit 1
}

Write-Host 'All executed checks passed!' -ForegroundColor Green