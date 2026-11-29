#requires -Version 5.1
<#
.SYNOPSIS
Runs local API auth and trip CRUD checks using DevAuth and disposable SQL Server LocalDB.
.DESCRIPTION
Requires Windows, the .NET 10 SDK, and SqlLocalDB.exe. Run from the repository root:
    powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-auth-trips.ps1
Builds a temporary copy of the project, then starts Kestrel on an OS-assigned loopback port.
Does not use Firebase or touch the usual API on port 5118 or database TravelMateDb.
#>
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http, System.Data
$dotnet = (Get-Command dotnet.exe -CommandType Application).Source
$localDb = (Get-Command SqlLocalDB.exe -CommandType Application).Source
$backendDir = Split-Path -Parent $PSScriptRoot
$sourceDir = Join-Path $backendDir 'src\TravelMate.Api'
$instance = 'TravelMateSmoke_' + [Guid]::NewGuid().ToString('N')
$workDir = Join-Path ([IO.Path]::GetTempPath()) $instance
$projectDir = Join-Path $workDir 'TravelMate.Api'
$db = 'TravelMateSmoke'
$server = "(localdb)\$instance"
$connectionString = "Server=$server;Database=$db;Integrated Security=True;TrustServerCertificate=True"
$api = $null
$client = $null
$ownsInstance = $false
$requestCount = 0

function Assert-Smoke([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
}

function Invoke-SmokeSql([string]$Database, [string]$Query, [string]$Uid = '') {
    $connection = [System.Data.SqlClient.SqlConnection]::new("Server=$server;Database=$Database;Integrated Security=True;TrustServerCertificate=True;Pooling=False;Connect Timeout=10")
    try {
        $connection.Open()
        $command = $connection.CreateCommand()
        try {
            $command.CommandText = $Query
            if ($Uid) {
                $command.Parameters.Add('@uid', [System.Data.SqlDbType]::NVarChar, 128).Value = $Uid
            }
            $command.ExecuteScalar()
        } finally {
            $command.Dispose()
        }
    } finally {
        $connection.Dispose()
    }
}

function Invoke-SmokeApi([string]$Method, [string]$Path, [int]$Expected, [string]$Uid = '', [hashtable]$Payload, [string]$Note = '') {
    $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::new($Method), $Path)
    try {
        if ($Uid) { $null = $request.Headers.TryAddWithoutValidation('X-Dev-Uid', $Uid) }
        if ($null -ne $Payload) {
            $request.Content = [System.Net.Http.StringContent]::new(($Payload | ConvertTo-Json -Depth 8 -Compress), [Text.Encoding]::UTF8, 'application/json')
        }
        $response = $client.SendAsync($request).GetAwaiter().GetResult()
        try {
            $status = [int]$response.StatusCode
            $label = "$Method $Path $Note".Trim()
            Assert-Smoke ($status -eq $Expected) "$label returned $status; expected $Expected."
            $script:requestCount++
            Write-Host "[PASS] $label -> $status"
            if ($status -eq 201) {
                Assert-Smoke ($null -ne $response.Headers.Location) 'Create response did not have a Location header.'
            }
            if ($status -in @(200, 201)) {
                $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
                return [PSCustomObject]@{ Json = ConvertFrom-Json -InputObject $body; Location = $response.Headers.Location }
            }
        } finally {
            $response.Dispose()
        }
    } finally {
        $request.Dispose()
    }
}

$settings = @{
    DOTNET_ENVIRONMENT = 'Development'
    ASPNETCORE_ENVIRONMENT = 'Development'
    ASPNETCORE_HTTPS_PORT = $null
    ConnectionStrings__TravelMate = $connectionString
    Firebase__ProjectId = 'your-firebase-project-id'
    Firebase__AllowDevAuth = 'true'
    Cloudinary__CloudName = 'demo'
    Cloudinary__ApiKey = ''
    Cloudinary__ApiSecret = ''
    Cloudinary__FolderPrefix = 'travelmate'
    Logging__LogLevel__Microsoft__EntityFrameworkCore = 'Warning'
    Logging__LogLevel__Microsoft__EntityFrameworkCore__Database__Command = 'Warning'
    Logging__LogLevel__Microsoft__Hosting__Lifetime = 'Information'
}
$previousEnv = @{}
try {
    $null = New-Item -ItemType Directory -Path $projectDir
    # Copy the source, not bin/obj, local settings, or debugger configuration.
    Get-ChildItem -Path $sourceDir | Where-Object {
        ($_.PSIsContainer -and $_.Name -notin @('bin', 'obj', 'Properties')) -or
        (-not $_.PSIsContainer -and $_.Extension -in @('.cs', '.csproj'))
    } | Copy-Item -Destination $projectDir -Recurse

    foreach ($name in $settings.Keys) {
        $previousEnv[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        [Environment]::SetEnvironmentVariable($name, $settings[$name], 'Process')
    }
    $ownsInstance = $true
    & $localDb create $instance -s
    if ($LASTEXITCODE -ne 0) { throw 'Could not create and start disposable LocalDB instance.' }

    Push-Location $backendDir
    try {
        & $dotnet tool restore
        if ($LASTEXITCODE -ne 0) { throw 'Could not restore the local dotnet-ef tool.' }
        & $dotnet build (Join-Path $projectDir 'TravelMate.Api.csproj') -c Debug --nologo --verbosity quiet
        if ($LASTEXITCODE -ne 0) { throw 'Could not restore and build temporary API copy.' }
        & $dotnet ef database update --project $projectDir --no-build --connection $connectionString --no-color
        if ($LASTEXITCODE -ne 0) { throw 'Could not apply EF migrations to disposable LocalDB.' }
    } finally {
        Pop-Location
    }

    $outputDir = Join-Path $projectDir 'bin\Debug\net10.0'
    $stdout = Join-Path $workDir 'api.stdout.log'
    $stderr = Join-Path $workDir 'api.stderr.log'
    $api = Start-Process -FilePath $dotnet -ArgumentList 'TravelMate.Api.dll --urls http://127.0.0.1:0' `
        -WorkingDirectory $outputDir -RedirectStandardOutput $stdout -RedirectStandardError $stderr -PassThru
    $deadline = [DateTime]::UtcNow.AddSeconds(45)
    $baseUrl = $null
    do {
        if ($api.HasExited) { throw "Isolated API exited during startup (code $($api.ExitCode))." }
        $bound = Select-String -LiteralPath $stdout -Pattern 'Now listening on: (http://127\.0\.0\.1:[0-9]+)' | Select-Object -First 1
        if ($bound) { $baseUrl = [Uri]$bound.Matches[0].Groups[1].Value; break }
        Start-Sleep -Milliseconds 200
    } while ([DateTime]::UtcNow -lt $deadline)
    Assert-Smoke ($null -ne $baseUrl -and $baseUrl.Port -ne 5118) 'Could not find the isolated loopback listener.'
    Write-Host "Isolated API: $baseUrl; LocalDB instance: $instance"

    $handler = [System.Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $handler.AllowAutoRedirect = $false
    $client = [System.Net.Http.HttpClient]::new($handler)
    $client.BaseAddress = $baseUrl
    $client.Timeout = [TimeSpan]::FromSeconds(20)

    $owner = 'SmokeOwner'
    $caseVariant = 'smokeowner'
    $other = 'OtherUser'
    $trips = '/api/trips'
    $login = '/api/auth/login'
    $me = '/api/auth/me'
    $stopToken = [Guid]::NewGuid().ToString()
    $expenseToken = [Guid]::NewGuid().ToString()
    $payload = @{
        name = 'Smoke trip'; destinationId = 'da-nang'; destinationName = 'Da Nang'
        startDate = '2027-01-10'; endDate = '2027-01-12'; budget = 1200000; people = 2
        travelType = 'friends'; interests = @('food'); pace = 'balanced'
        stops = @(@{ id = $stopToken; position = 0; title = 'Market'; category = 'food'; cost = 0; day = 0; time = '09:00'; description = '' })
        expenses = @(@{ id = $expenseToken; position = 0; title = 'Coffee'; amount = 30000; date = '2027-01-10'; stopId = $stopToken; note = '' })
    }

    Invoke-SmokeApi GET $me 401 -Note '(no identity)'
    Invoke-SmokeApi PUT $me 401 -Payload @{ name = 'Anon' } -Note '(no identity)'
    Invoke-SmokeApi GET $trips 401 -Note '(no identity)'
    Invoke-SmokeApi GET $me 404 $owner -Note '(not synced)'
    Invoke-SmokeApi PUT $me 404 $owner @{ name = 'Unsynced' } '(not synced)'
    Invoke-SmokeApi POST $trips 400 $owner $payload '(not synced)'
    $profile = (Invoke-SmokeApi POST $login 200 $owner -Note '(empty login body)').Json
    Assert-Smoke ($profile.uid -ceq $owner -and $profile.role -eq 'user' -and -not $profile.isLocked -and $null -eq $profile.location -and $null -eq $profile.avatarUrl) 'Unexpected new profile.'
    $loginIgnored = (Invoke-SmokeApi POST $login 200 $owner @{ name = 'Ignored login overwrite'; avatarUrl = 'https://lh3.googleusercontent.com/a/fake-avatar' } '(ignore overwrite and legacy avatarUrl)').Json
    Assert-Smoke ($loginIgnored.name -ceq $profile.name -and $null -eq $loginIgnored.avatarUrl) 'POST /api/auth/login overwrote name or accepted legacy avatarUrl.'
    $updatedMe = (Invoke-SmokeApi PUT $me 200 $owner @{ name = 'Edited owner'; location = 'Da Nang, Viet Nam'; avatarUrl = 'https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/SmokeOwner/pic.jpg' }).Json
    Assert-Smoke ($updatedMe.name -ceq 'Edited owner' -and $updatedMe.location -ceq 'Da Nang, Viet Nam' -and $updatedMe.avatarUrl -ceq 'https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/SmokeOwner/pic.jpg') 'PUT /api/auth/me did not save name, location, and avatarUrl.'
    $profile = (Invoke-SmokeApi GET $me 200 $owner).Json
    Assert-Smoke ($profile.uid -ceq $owner -and $profile.name -ceq 'Edited owner' -and $profile.location -ceq 'Da Nang, Viet Nam' -and $profile.avatarUrl -ceq 'https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/SmokeOwner/pic.jpg') 'Profile update was not persisted.'
    $retainedAvatar = (Invoke-SmokeApi PUT $me 200 $owner @{ name = 'Edited owner'; location = 'Hue' } '(omitted avatarUrl retains existing)').Json
    Assert-Smoke ($retainedAvatar.name -ceq 'Edited owner' -and $retainedAvatar.location -ceq 'Hue' -and $retainedAvatar.avatarUrl -ceq 'https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/SmokeOwner/pic.jpg') 'PUT /api/auth/me did not retain avatarUrl when omitted.'
    $afterRelogin = (Invoke-SmokeApi POST $login 200 $owner @{ name = 'Clobber name'; avatarUrl = 'https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/SmokeOwner/other.jpg' } '(existing profile preserved on login)').Json
    Assert-Smoke ($afterRelogin.name -ceq 'Edited owner' -and $afterRelogin.location -ceq 'Hue' -and $afterRelogin.avatarUrl -ceq 'https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/SmokeOwner/pic.jpg') 'POST /api/auth/login overwrote edited profile.'
    Invoke-SmokeApi PUT $me 400 $owner @{ name = 'Edited owner'; avatarUrl = 'http://insecure.example/a.jpg' } '(non-https avatarUrl)'
    Invoke-SmokeApi PUT $me 400 $owner @{ name = 'Edited owner'; avatarUrl = 'https://lh3.googleusercontent.com/a/fake' } '(non-owned avatarUrl)'
    Invoke-SmokeApi PUT $me 400 $owner @{ name = 'Edited owner'; avatarUrl = 'https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/OtherUser/pic.jpg' } '(other uid avatarUrl)'
    Invoke-SmokeApi PUT $me 400 $owner @{ name = 'Edited owner'; avatarUrl = 'https://res.cloudinary.com/demo/image/upload/v1/travelmate/trips/SmokeOwner/pic.jpg' } '(wrong folder avatarUrl)'
    $clearedMe = (Invoke-SmokeApi PUT $me 200 $owner @{ name = 'Updated owner'; location = $null; avatarUrl = $null }).Json
    Assert-Smoke ($clearedMe.name -ceq 'Updated owner' -and $null -eq $clearedMe.location -and $null -eq $clearedMe.avatarUrl) 'PUT /api/auth/me did not clear location and avatarUrl.'

    $index = (Invoke-SmokeApi GET $trips 200 $owner -Note '(before create)').Json
    Assert-Smoke (@($index).Count -eq 0) 'Owner trip list was not empty.'
    $created = Invoke-SmokeApi POST $trips 201 $owner $payload
    $trip = $created.Json
    $tripPath = "$trips/$($trip.id)"
    $actualLoc = ([Uri]::new($baseUrl, $created.Location.ToString())).AbsoluteUri
    $expectedLoc = ([Uri]::new($baseUrl, $tripPath)).AbsoluteUri
    Assert-Smoke ($actualLoc -ieq $expectedLoc) "Unexpected Location header: '$actualLoc' vs '$expectedLoc'."
    Assert-Smoke ($trip.ownerUid -ceq $owner -and $trip.stops.Count -eq 1 -and $trip.expenses.Count -eq 1) 'Unexpected create response.'
    $stopId = $trip.stops[0].id
    $expenseId = $trip.expenses[0].id
    Assert-Smoke ($stopId -ne $stopToken -and $expenseId -ne $expenseToken -and $trip.expenses[0].stopId -eq $stopId) 'Create did not assign server child IDs and remap the stop link.'
    $index = (Invoke-SmokeApi GET $trips 200 $owner -Note '(after create)').Json
    Assert-Smoke (@($index).Count -eq 1 -and @($index)[0].id -eq $trip.id) 'Owner list did not contain the created trip.'
    $saved = (Invoke-SmokeApi GET $tripPath 200 $owner -Note '(after create)').Json
    Assert-Smoke ($saved.stops[0].id -eq $stopId -and $saved.expenses[0].id -eq $expenseId -and $saved.expenses[0].stopId -eq $stopId) 'Create response child IDs did not persist.'

    $payload.name = 'Updated smoke trip'
    $payload.stops[0].id = $stopId
    $payload.stops[0].title = 'Updated market'
    $payload.expenses[0].id = $expenseId
    $payload.expenses[0].stopId = $stopId
    $payload.expenses[0].amount = 45000
    $newStopToken = [Guid]::NewGuid().ToString()
    $payload.stops += @{ id = $newStopToken; position = 1; title = 'Museum'; category = 'culture'; cost = 0; day = 1; time = '10:00'; description = '' }
    $payload.expenses += @{ position = 1; title = 'Ticket'; amount = 50000; date = '2027-01-11'; stopId = $newStopToken; note = '' }
    $updated = (Invoke-SmokeApi PUT $tripPath 200 $owner $payload).Json
    $saved = (Invoke-SmokeApi GET $tripPath 200 $owner -Note '(after update)').Json
    Assert-Smoke ($saved.name -ceq $payload.name -and $saved.stops.Count -eq 2 -and $saved.expenses.Count -eq 2) 'Trip update did not persist.'
    Assert-Smoke ($saved.stops[0].id -eq $stopId -and $saved.stops[0].title -ceq 'Updated market' -and
        $saved.expenses[0].id -eq $expenseId -and $saved.expenses[0].amount -eq 45000 -and $saved.expenses[0].stopId -eq $stopId) 'Existing child IDs, edited values, or link did not persist.'
    Assert-Smoke ($saved.stops[1].id -ne $newStopToken -and $saved.stops[1].id -eq $updated.stops[1].id -and
        $saved.expenses[1].id -eq $updated.expenses[1].id -and $saved.expenses[1].stopId -eq $saved.stops[1].id) 'New child IDs or remapped link did not persist.'
    Write-Host '[PASS] Retained stop/expense IDs and edited fields persisted across PUT and GET; new IDs and links persisted.'

    foreach ($identity in @($caseVariant, $other)) {
        $profile = (Invoke-SmokeApi POST $login 200 $identity -Note "($identity)").Json
        Assert-Smoke ($profile.uid -ceq $identity) 'Distinct UID returned the wrong profile.'
        $index = (Invoke-SmokeApi GET $trips 200 $identity -Note "($identity)").Json
        Assert-Smoke (@($index).Count -eq 0) 'Non-owner trip list was not empty.'
        Invoke-SmokeApi GET $tripPath 404 $identity -Note "($identity)"
        Invoke-SmokeApi PUT $tripPath 404 $identity $payload "($identity)"
        Invoke-SmokeApi DELETE $tripPath 404 $identity -Note "($identity)"
    }
    $profile = (Invoke-SmokeApi GET $me 200 $owner -Note '(after case-variant login)').Json
    Assert-Smoke ($profile.uid -ceq $owner -and $profile.name -ceq 'Updated owner') 'Case-variant login changed owner profile.'

    # No lock API exists; set the flag on exactly one disposable SQL row.
    $locked = Invoke-SmokeSql $db 'UPDATE dbo.Users SET IsLocked = 1 WHERE Uid = @uid; SELECT @@ROWCOUNT;' $caseVariant
    Assert-Smoke ($locked -eq 1) 'Lock setup did not affect exactly one account.'
    Invoke-SmokeApi GET $me 403 $caseVariant -Note '(locked case-variant)'
    Invoke-SmokeApi PUT $me 403 $caseVariant @{ name = 'Locked' } '(locked case-variant)'
    Invoke-SmokeApi POST $login 403 $caseVariant -Note '(locked case-variant)'
    Invoke-SmokeApi GET $trips 403 $caseVariant -Note '(locked case-variant)'
    Invoke-SmokeApi POST $trips 403 $caseVariant $payload '(locked case-variant)'
    $saved = (Invoke-SmokeApi GET $tripPath 200 $owner -Note '(owner still unlocked)').Json
    Assert-Smoke ($saved.name -ceq 'Updated smoke trip') 'Owner trip changed during isolation checks.'

    Invoke-SmokeApi DELETE $tripPath 204 $owner
    Invoke-SmokeApi GET $tripPath 404 $owner -Note '(after deletion)'
    Invoke-SmokeApi DELETE $tripPath 404 $owner -Note '(already deleted)'
    $index = (Invoke-SmokeApi GET $trips 200 $owner -Note '(after deletion)').Json
    Assert-Smoke (@($index).Count -eq 0) 'Deleted trip was still present.'
    $childCount = Invoke-SmokeSql $db 'SELECT (SELECT COUNT(*) FROM dbo.TripStops) + (SELECT COUNT(*) FROM dbo.TripExpenses);'
    Assert-Smoke ($childCount -eq 0) 'Trip deletion left child rows behind.'
    Write-Host '[PASS] Trip delete cascaded to stops and expenses.'
} finally {
    try {
        if ($null -ne $client) { $client.Dispose() }
        if ($null -ne $api) {
            if (-not $api.HasExited) {
                $api.Kill()
                Assert-Smoke ($api.WaitForExit(10000)) 'Isolated API did not stop.'
            }
            $api.Dispose()
            Write-Host '[CLEANUP] Isolated API process exited.'
        }
        if ($ownsInstance) {
            # Drop the database first: deleting a LocalDB instance alone can leave user DB files.
            try {
                $null = Invoke-SmokeSql 'master' "IF DB_ID(N'$db') IS NOT NULL BEGIN ALTER DATABASE [$db] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE [$db]; END;"
                Write-Host '[CLEANUP] Disposable database removed.'
            } finally {
                & $localDb stop $instance | Out-Null
                & $localDb delete $instance | Out-Null
                Assert-Smoke ($LASTEXITCODE -eq 0) 'Could not delete the disposable LocalDB instance.'
                Write-Host '[CLEANUP] Disposable LocalDB instance removed.'
            }
        }
    } finally {
        foreach ($name in $previousEnv.Keys) {
            [Environment]::SetEnvironmentVariable($name, $previousEnv[$name], 'Process')
        }
        if (Test-Path -LiteralPath $workDir) {
            Remove-Item -LiteralPath $workDir -Recurse -Force
            Write-Host '[CLEANUP] Temporary project and logs removed.'
        }
    }
}
Write-Host "PASS: $requestCount HTTP assertions plus profile, ownership, child persistence and cascade checks."
