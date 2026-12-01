#requires -Version 5.1
<#
.SYNOPSIS
Opt-in live Wave 1 smoke with optional Wave 2 provisioning and Wave 3 place management.
.DESCRIPTION
Wave 1 only:
    powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-admin-wave1-live.ps1
Wave 1 + Wave 2 provisioning (requires an explicitly approved backend-only test service account JSON):
    powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-admin-wave1-live.ps1 -VerifyProvisioning -GoogleApplicationCredentials 'C:\path\to\test-service-account.json'
Wave 1 + Wave 3 place management (no ADC required):
    powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-admin-wave1-live.ps1 -VerifyPlaces
Wave 3 uses only Firebase test project travelmate-5e48c and a run-specific place in disposable LocalDB.
Requires .NET 10 SDK, a trusted localhost HTTPS development certificate, SqlLocalDB, and access to Google.
Reads only the Firebase client config from frontend/app/google-services.json or frontend/local.properties
(or TRAVELMATE_FIREBASE_WEB_API_KEY and TRAVELMATE_FIREBASE_PROJECT_ID).
In -VerifyProvisioning mode, pass a local service account JSON outside the checkout. It must belong to the
configured test project and have Firebase Auth create, get and delete permissions there. The path is set as
GOOGLE_APPLICATION_CREDENTIALS on the isolated API child only. Ambient ADC is ignored; no Firebase accounts
are created if the credential file preflight fails. Preflight does not check IAM permissions.
No existing user credentials, inbox, running API, or production/user SQL database are used.
#>
[CmdletBinding()]
param(
    [switch]$VerifyProvisioning,
    [string]$GoogleApplicationCredentials = '',
    [switch]$VerifyPlaces
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Data, System.Net.Http
$backend = Split-Path -Parent $PSScriptRoot
$frontend = Join-Path (Split-Path -Parent $backend) 'frontend'
$dotnet = (Get-Command dotnet.exe -CommandType Application).Source
$localDb = (Get-Command SqlLocalDB.exe -CommandType Application).Source
$run = [Guid]::NewGuid().ToString('N')
# Default LocalDB data-file directories can be shared across instances: make BOTH names unique.
$db = $instance = "TMWave1_$run"
$work = Join-Path ([IO.Path]::GetTempPath()) $instance
$project = Join-Path $work 'TravelMate.Api'
$server = "(localdb)\$instance"
# LocalDB's local named pipe uses Windows authentication, not a remote TCP/TLS connection.
$sql = "Server=$server;Database=$db;Integrated Security=True;Encrypt=False;Pooling=False"
$ownsInstance = $false
$api = $client = $publicClient = $null
$trackedAccounts = [Collections.Generic.List[hashtable]]::new()
$overview = '/api/admin/overview'
$adminUsers = '/api/admin/users'
$adminPlaces = '/api/admin/places'
$testProjectId = 'travelmate-5e48c'
$testProjectNumber = '28746710856'

function Check([bool]$Condition, [string]$Failure) { if (-not $Condition) { throw $Failure } }

function Get-FirebaseClientConfig {
    # Do not print raw config, exception text, API keys, credentials, token claims or response bodies.
    try {
        $projectId = $env:TRAVELMATE_FIREBASE_PROJECT_ID
        $key = $env:TRAVELMATE_FIREBASE_WEB_API_KEY
        if (-not ($projectId -or $key)) {
            $json = Join-Path $frontend 'app\google-services.json'
            if (Test-Path -LiteralPath $json) {
                $cfg = [IO.File]::ReadAllText($json) | ConvertFrom-Json
                $projectId = $cfg.project_info.project_id
                $android = @($cfg.client | Where-Object { $_.client_info.android_client_info.package_name -ceq 'com.example.travelmate' })
                if ($android.Count -eq 1) { $key = $android[0].api_key[0].current_key }
            } else {
                foreach ($line in [IO.File]::ReadLines((Join-Path $frontend 'local.properties'))) {
                    if ($line -cmatch '^\s*FIREBASE_PROJECT_ID\s*=\s*(\S+)\s*$') { $projectId = $Matches[1] }
                    if ($line -cmatch '^\s*FIREBASE_API_KEY\s*=\s*(\S+)\s*$') { $key = $Matches[1] }
                }
            }
        }
        if ($projectId -cnotmatch '^[a-z][a-z0-9-]{4,28}[a-z0-9]$' -or $key -cnotmatch '^AIza[\w-]{35}$') { throw 'Invalid config' }
        return @{ ProjectId = $projectId; Key = $key }
    } catch { throw 'Missing or invalid Firebase client configuration for the test project.' }
}

function Resolve-ProvisioningCredentialPath([string]$ExplicitPath, [string]$ExpectedProjectId) {
    # Never scan the filesystem or reuse ambient ADC / gcloud / shell GOOGLE_APPLICATION_CREDENTIALS.
    if ([string]::IsNullOrWhiteSpace($ExplicitPath)) {
        throw "Wave 2 provisioning preflight blocked: pass -GoogleApplicationCredentials '<path-to-approved-test-service-account.json>' for project '$ExpectedProjectId'. Ambient ADC/env credentials are not reused; no Firebase test accounts were created."
    }
    try {
        $fullPath = [IO.Path]::GetFullPath($ExplicitPath.Trim())
    } catch {
        throw 'Wave 2 provisioning preflight blocked: invalid -GoogleApplicationCredentials path; no Firebase test accounts were created.'
    }
    $repoPrefix = (Split-Path -Parent $backend).TrimEnd('\') + '\'
    if ($fullPath.StartsWith($repoPrefix, [StringComparison]::OrdinalIgnoreCase) -or $fullPath -notmatch '^[a-z]:\\' -or [IO.Path]::GetExtension($fullPath) -ine '.json') {
        throw 'Wave 2 provisioning preflight blocked: use an approved local JSON file outside the checkout.'
    }
    if (-not [IO.File]::Exists($fullPath)) {
        throw 'Wave 2 provisioning preflight blocked: -GoogleApplicationCredentials file does not exist; no Firebase test accounts were created.'
    }
    $parsed = $null
    try {
        $parsed = [IO.File]::ReadAllText($fullPath, [Text.UTF8Encoding]::new($false, $true)) | ConvertFrom-Json
        $isServiceAccount = ($null -ne $parsed.PSObject.Properties['type']) -and ($parsed.type -ceq 'service_account')
        $credProject = if ($null -ne $parsed.PSObject.Properties['project_id']) { [string]$parsed.project_id } else { '' }
        $hasEmail = ($null -ne $parsed.PSObject.Properties['client_email']) -and (-not [string]::IsNullOrWhiteSpace([string]$parsed.client_email))
        $hasKey = ($null -ne $parsed.PSObject.Properties['private_key']) -and (-not [string]::IsNullOrWhiteSpace([string]$parsed.private_key))
        $parsed = $null
        if (-not $isServiceAccount) {
            throw 'Wave 2 provisioning preflight blocked: credential file must have type=service_account (ambient user ADC is not accepted); no Firebase test accounts were created.'
        }
        if ($credProject -cne $ExpectedProjectId) {
            throw "Wave 2 provisioning preflight blocked: service account project_id does not match configured test project '$ExpectedProjectId'; no Firebase test accounts were created."
        }
        if (-not ($hasEmail -and $hasKey)) {
            throw 'Wave 2 provisioning preflight blocked: service account JSON is missing required fields; no Firebase test accounts were created.'
        }
    } catch {
        $parsed = $null
        if ($_.Exception.Message -like 'Wave 2 provisioning preflight blocked:*') { throw }
        throw 'Wave 2 provisioning preflight blocked: could not parse -GoogleApplicationCredentials JSON; no Firebase test accounts were created.'
    }
    return $fullPath
}

function New-SmokeHttpClient {
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect = $handler.UseCookies = $handler.UseProxy = $false
    $http = [Net.Http.HttpClient]::new($handler)
    $http.Timeout = [TimeSpan]::FromSeconds(60)
    return $http
}

function Confirm-FirebaseTestProject {
    # The API key, not the locally configured JWT audience, determines where accounts:signUp writes.
    $req = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Get, 'https://identitytoolkit.googleapis.com/v1/projects')
    try {
        $req.Headers.Add('X-Goog-Api-Key', $firebase.Key)
        $res = $client.SendAsync($req).GetAwaiter().GetResult()
        try {
            Check $res.IsSuccessStatusCode 'Firebase project lookup failed.'
            $config = $res.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
            Check ([string]$config.projectId -cin @($testProjectId, $testProjectNumber)) 'Firebase project mismatch.'
        } finally { $res.Dispose() }
    } catch { throw 'Admin smoke preflight blocked: could not confirm Firebase API key belongs to travelmate-5e48c. No accounts created.' }
    finally { $req.Dispose() }
    Write-Host "[PREFLIGHT] Firebase API key verified for test project '$testProjectId'."
}

function Invoke-Firebase(
    [ValidateSet('signUp','signInWithPassword','lookup','delete')][string]$Action,
    [hashtable]$Body,
    [switch]$ExpectRejected
) {
    # Fixed HTTPS destination; key goes in a header, never the URL or a native process argument.
    $req = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Post, "https://identitytoolkit.googleapis.com/v1/accounts:$Action")
    try {
        $req.Headers.Add('X-Goog-Api-Key', $firebase.Key)
        $req.Content = [Net.Http.StringContent]::new(($Body | ConvertTo-Json -Compress), [Text.Encoding]::UTF8, 'application/json')
        $status = 0
        try {
            $res = $client.SendAsync($req).GetAwaiter().GetResult()
            try {
                $status = [int]$res.StatusCode
                if ($ExpectRejected) {
                    if ($status -eq 200) {
                        $unexpected = $res.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
                        return [PSCustomObject]@{ Rejected = $false; Status = $status; Json = $unexpected }
                    }
                    # Never treat key, quota, disabled-user, or other provider failures as an absent account.
                    if ($status -eq 400) {
                        $errorBody = $res.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
                        if ($errorBody.error.message -cin @('EMAIL_NOT_FOUND','INVALID_LOGIN_CREDENTIALS')) {
                            return [PSCustomObject]@{ Rejected = $true; Status = $status; Json = $null }
                        }
                    }
                    throw 'Sign-in rejection was inconclusive'
                }
                if ($status -ne 200) { throw 'Request rejected' }
                if ($Action -ne 'delete') { return ($res.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json) }
            } finally { $res.Dispose() }
        } catch {
            if ($_.Exception.Message -like 'Expected 4xx rejection*' -or $_.Exception.Message -eq 'Sign-in rejection was inconclusive') { throw }
            throw "Firebase accounts:$Action failed (HTTP status $status; 0 means no response)."
        }
    } finally { $req.Dispose() }
}

function Invoke-Sql([string]$Catalog, [string]$Query, [hashtable]$Parameters = @{}) {
    Check ($Catalog -ceq $db -or $Catalog -ceq 'master') 'Unexpected database name.'
    $conn = [Data.SqlClient.SqlConnection]::new("Server=$server;Database=$Catalog;Integrated Security=True;Encrypt=False;Pooling=False;Connect Timeout=15")
    try {
        $conn.Open()
        $cmd = $conn.CreateCommand()
        try {
            $cmd.CommandText = $Query
            foreach ($p in $Parameters.Keys) { $null = $cmd.Parameters.AddWithValue($p, $Parameters[$p]) }
            return $cmd.ExecuteScalar()
        } finally { $cmd.Dispose() }
    } finally { $conn.Dispose() }
}

function Invoke-Api(
    [string]$Method,
    [string]$Path,
    [int]$Expected,
    [string]$Label,
    [string]$Token = '',
    [hashtable]$Body = $null,
    [switch]$Anonymous,
    [switch]$ReturnRawBody
) {
    # Anonymous calls never share the HTTP client used for bearer tokens or Firebase.
    $http = if ($Anonymous) { $publicClient } else { $client }
    $req = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($Method), [Uri]::new($base, $Path))
    try {
        if (-not $Anonymous) {
            Check (-not [string]::IsNullOrWhiteSpace($Token)) "Missing Bearer token for $Label."
            $req.Headers.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token)
        }
        if ($null -ne $Body) {
            $req.Content = [Net.Http.StringContent]::new(($Body | ConvertTo-Json -Compress), [Text.Encoding]::UTF8, 'application/json')
        }
        $res = $http.SendAsync($req).GetAwaiter().GetResult()
        try {
            $status = [int]$res.StatusCode
            Check ($status -eq $Expected) "$Label returned $status; expected $Expected."
            if ($Anonymous -and $Expected -eq 401) { Check ($res.Headers.WwwAuthenticate.Scheme -contains 'Bearer') 'Expected a Bearer challenge.' }
            Write-Host "[PASS] $Method $Path ($Label) -> $status"
            if ($status -in @(200, 201)) {
                if ($Path -ceq $overview -or $Path -ceq $adminUsers) {
                    Check ($null -ne $res.Headers.CacheControl -and $res.Headers.CacheControl.NoStore) "$Path lacks Cache-Control: no-store."
                }
                $raw = $res.Content.ReadAsStringAsync().GetAwaiter().GetResult()
                try { return (& (Join-Path $PSScriptRoot 'ConvertFrom-SmokeApiJson.ps1') $raw) }
                catch { throw 'API response was not valid JSON.' }
            }
            if ($ReturnRawBody) {
                return $res.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            }
        } finally { $res.Dispose() }
    } finally { $req.Dispose() }
}

function Assert-PublicPlace([string]$Id, [string]$Region, [string]$Name, [string]$Stage, [switch]$Hidden) {
    $expected = if ($Hidden) { 404 } else { 200 }
    $detail = Invoke-Api GET "/api/places/$Id" $expected "$Stage public detail" -Anonymous
    $page = Invoke-Api GET "/api/places?regionId=$Region" 200 "$Stage public list" -Anonymous
    if ($Hidden) {
        Check ($page.items.Count -eq 0) 'Hidden synthetic place still in public list.'
    } else {
        Check ($detail.id -ceq $Id -and $detail.name -ceq $Name) 'Public detail did not reflect the admin write.'
        Check ($page.items.Count -eq 1 -and $page.items[0].id -ceq $Id -and $page.items[0].name -ceq $Name) 'Public list did not reflect the admin write.'
    }
}

function Assert-SmokePlaceVersion($Place, [string]$Previous = '') {
    Check ($Place.version -is [string] -and -not [string]::IsNullOrEmpty($Place.version)) 'Expected a non-empty JSON string for the place version.'
    Check ($Place.version -cne $Previous) 'Write did not advance the place version.'
}

function Invoke-PlacesSmoke([string]$Token) {
    $id = "w3_$run"
    $region = "smoke_$run"
    $target = "$adminPlaces/$id"
    $params = @{ '@id' = $id; '@region' = $region }
    Check ((Invoke-Sql $db 'SELECT COUNT(*) FROM dbo.Places WHERE Id=@id OR RegionId=@region;' $params) -eq 0) 'Synthetic place ID or region already in use; nothing written.'
    $fields = @{
        name = 'Wave 3 test place'; description = 'Temporary smoke fixture'; category = 'nature'
        regionId = $region; regionName = 'Smoke region'; countryCode = 'VN'; latitude = 16.1; longitude = 108.2
        sourceUrl = 'https://example.invalid/wave3'; verifiedOn = '2020-01-01'
    }
    try {
        $created = Invoke-Api POST $adminPlaces 201 'admin create place' -Token $Token -Body ($fields + @{ id = $id })
        Assert-SmokePlaceVersion $created
        Check ($created.id -ceq $id -and $created.isHidden -eq $false) 'Unexpected created place.'
        Assert-PublicPlace $id $region $fields.name 'created'

        $fields.name = 'Edited Wave 3 test place'
        $edited = Invoke-Api PUT $target 200 'admin edit place' -Token $Token -Body ($fields + @{ version = $created.version })
        Assert-SmokePlaceVersion $edited $created.version
        Check ($edited.id -ceq $id -and $edited.name -ceq $fields.name) 'Edit not confirmed.'
        Assert-PublicPlace $id $region $fields.name 'edited'

        $hidden = Invoke-Api PUT "$target/visibility" 200 'admin hide place' -Token $Token -Body @{ isHidden = $true; version = $edited.version }
        Assert-SmokePlaceVersion $hidden $edited.version
        Check ($hidden.id -ceq $id -and $hidden.isHidden -eq $true) 'Hide not confirmed.'
        Assert-PublicPlace $id $region $fields.name 'hidden' -Hidden

        $restored = Invoke-Api PUT "$target/visibility" 200 'admin restore place' -Token $Token -Body @{ isHidden = $false; version = $hidden.version }
        Assert-SmokePlaceVersion $restored $hidden.version
        Check ($restored.id -ceq $id -and $restored.isHidden -eq $false) 'Restore not confirmed.'
        Assert-PublicPlace $id $region $fields.name 'restored'
        Check ((Invoke-Sql $db 'SELECT COUNT(*) FROM dbo.Places WHERE Id=@id AND RegionId=@region AND Name=@name AND IsHidden=0;' ($params + @{ '@name' = $fields.name })) -eq 1) 'Restored edited place not found in disposable SQL database.'
    } finally {
        # Also handles a committed POST with a lost response. Never use an ID supplied by the API.
        $removed = Invoke-Sql $db 'DELETE FROM dbo.Places WHERE Id=@id AND RegionId=@region; SELECT @@ROWCOUNT;' $params
        Check ((Invoke-Sql $db 'SELECT COUNT(*) FROM dbo.Places') -eq $catalog.Count) 'Place cleanup did not restore original size of isolated catalog.'
        Write-Host "[CLEANUP] Removed $removed synthetic place(s) from disposable SQL database."
    }
}

function Register-TrackedAccount([string]$Label, [string]$Email, [string]$Password, [string]$Token = '') {
    $entry = @{ Label = $Label; Email = $Email; Password = $Password; IdToken = $Token; Active = $true }
    $trackedAccounts.Add($entry)
    return $entry
}

try {
    # Preflight runs BEFORE LocalDB, build, or any Firebase write.
    if ($PSBoundParameters.ContainsKey('GoogleApplicationCredentials') -and -not $VerifyProvisioning) {
        throw 'A provisioning credential path requires -VerifyProvisioning. Nothing was started.'
    }
    $firebase = Get-FirebaseClientConfig
    Check ($firebase.ProjectId -ceq $testProjectId) 'Admin live smoke requires Firebase test project travelmate-5e48c. Nothing was started.'
    $provisioningCredPath = $null
    if ($VerifyProvisioning) {
        $provisioningCredPath = Resolve-ProvisioningCredentialPath -ExplicitPath $GoogleApplicationCredentials -ExpectedProjectId $firebase.ProjectId
        Write-Host "[PREFLIGHT] Approved service account credential validated for test project '$($firebase.ProjectId)'."
    }

    $catalog = @(& (Join-Path $PSScriptRoot 'validate-catalog.ps1') -PassThru)
    $null = New-Item -ItemType Directory -Path $project
    $src = Join-Path $backend 'src\TravelMate.Api'
    Get-ChildItem -LiteralPath $src | Where-Object {
        ($_.PSIsContainer -and $_.Name -notin @('bin','obj','Properties')) -or $_.Extension -in @('.cs','.csproj')
    } | Copy-Item -Destination $project -Recurse
    # Isolated project contains no real settings. EF and Kestrel use the same explicit smoke config.
    @{
        ConnectionStrings = @{ TravelMate = $sql }
        Firebase = @{ ProjectId = $firebase.ProjectId; AllowDevAuth = $false }
        Logging = @{ LogLevel = @{ Default = 'None'; 'Microsoft.Hosting.Lifetime' = 'Information'; 'TravelMate.Api.Services.AdminUserService' = 'Warning' } }
    } | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $project 'appsettings.json') -Encoding UTF8

    & $localDb create $instance | Out-Null
    Check ($LASTEXITCODE -eq 0) 'Could not create disposable LocalDB instance.'
    $ownsInstance = $true
    Push-Location $backend
    try {
        & $dotnet tool restore | Out-Null
        Check ($LASTEXITCODE -eq 0) 'Could not restore dotnet-ef.'
        & $dotnet build $project -c Debug --disable-build-servers --verbosity quiet | Out-Null
        Check ($LASTEXITCODE -eq 0) 'Could not build isolated API.'
        & $dotnet ef database update --project $project --no-build --connection $sql -- --environment Production | Out-Null
        Check ($LASTEXITCODE -eq 0) 'Migration failed.'
    } finally { Pop-Location }
    Check ((Invoke-Sql $db 'SELECT DB_NAME()') -ceq $db) 'Unexpected migration target.'
    Check ((Invoke-Sql $db 'SELECT COUNT(*) FROM dbo.Users') -eq 0) 'Disposable database already contains users.'
    $import = & (Join-Path $PSScriptRoot 'import-places.ps1') -ConnectionString $sql
    Check ($import.Inserted -eq $catalog.Count -and (Invoke-Sql $db 'SELECT COUNT(*) FROM dbo.Places') -eq $catalog.Count) 'Verified catalog import mismatch.'

    # API inherits neither arbitrary Kestrel/connection-string overrides nor ambient provider secrets. No user secrets in Production.
    $start = [Diagnostics.ProcessStartInfo]::new($dotnet, 'TravelMate.Api.dll --urls https://127.0.0.1:0')
    $start.WorkingDirectory = Join-Path $project 'bin\Debug\net10.0'
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardOutput = $start.RedirectStandardError = $true
    $start.EnvironmentVariables.Clear()
    foreach ($name in @('SystemRoot','SystemDrive','WINDIR','Path','TEMP','TMP','USERPROFILE','LOCALAPPDATA','APPDATA','ProgramFiles','ProgramFiles(x86)','ProgramW6432','USERNAME','USERDOMAIN')) {
        $value = [Environment]::GetEnvironmentVariable($name, 'Process')
        if ($value) { $start.EnvironmentVariables[$name] = $value }
    }
    $start.EnvironmentVariables['DOTNET_ENVIRONMENT'] = 'Production'
    $start.EnvironmentVariables['DOTNET_SYSTEM_NET_DISABLEIPV6'] = '1'
    if ($VerifyProvisioning) {
        $start.EnvironmentVariables['GOOGLE_APPLICATION_CREDENTIALS'] = $provisioningCredPath
    }
    $api = [Diagnostics.Process]::Start($start)
    $api.BeginErrorReadLine() # Discard stderr; never echo application/provider diagnostics.
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $base = $null
    while ($timer.ElapsedMilliseconds -lt 45000) {
        $line = $api.StandardOutput.ReadLineAsync()
        if (-not $line.Wait([int](45001 - $timer.ElapsedMilliseconds)) -or $null -eq $line.Result) { break }
        if ($line.Result -match 'Now listening on: (https://127\.0\.0\.1:\d+)$') { $base = [Uri]$Matches[1]; break }
    }
    Check ($null -ne $base -and $base.Port -ne 5118) 'Isolated HTTPS listener did not start. Check for a trusted localhost development certificate.'
    $client = New-SmokeHttpClient
    $publicClient = New-SmokeHttpClient
    # Default certificate-chain and hostname validation for BOTH Firebase and local API.
    Confirm-FirebaseTestProject
    if ($VerifyPlaces) {
        Invoke-Api POST $adminPlaces 401 'anonymous place create' -Body @{} -Anonymous
    }
    Invoke-Api GET $overview 401 'anonymous' -Anonymous
    if ($VerifyProvisioning) {
        # Authorization runs before input validation. Never supply creatable credentials on denial probes.
        Invoke-Api POST $adminUsers 401 'anonymous create' -Body @{} -Anonymous
    }

    # Defer the first live write until local DB, catalog, listener, TLS and authorization preflight succeeded.
    $email = "tm.wave1.$run@example.com"
    $actorPass = "Tm9!$([Guid]::NewGuid().ToString('N'))"
    $actorTrack = Register-TrackedAccount 'actor' $email $actorPass
    try {
        $signup = Invoke-Firebase signUp @{ email = $email; password = $actorPass; returnSecureToken = $true }
    } catch {
        if ($_.Exception.Message -match 'HTTP status 4\d\d') { $actorTrack.Active = $false }
        throw
    }
    $actorToken = [string]$signup.idToken
    Check (-not [string]::IsNullOrWhiteSpace($actorToken)) 'No Firebase ID token returned.'
    $actorTrack.IdToken = $actorToken
    $uid = [string]$signup.localId
    $signup = $null
    $profile = Invoke-Api POST '/api/auth/login' 200 'real Firebase login' -Token $actorToken
    Check ($uid -and $profile.uid -ceq $uid -and $profile.email -ceq $email -and $profile.role -ceq 'user' -and -not $profile.isLocked) 'API-verified identity or initial role mismatch.'
    Invoke-Api GET $overview 403 'regular user' -Token $actorToken
    if ($VerifyPlaces) { Invoke-Api POST $adminPlaces 403 'regular user place create' -Token $actorToken -Body @{} }
    if ($VerifyProvisioning) {
        Invoke-Api POST $adminUsers 403 'regular user create' -Token $actorToken -Body @{}
    }

    # Same verified UID + synthetic email + previous role; no arbitrary target/connection parameter.
    $changeRole = 'UPDATE dbo.Users SET Role=@new WHERE Uid=@uid AND Email=@email AND Role=@old AND IsLocked=0; SELECT @@ROWCOUNT;'
    $roleParams = @{ '@uid' = $profile.uid; '@email' = $email; '@old' = 'user'; '@new' = 'admin' }
    Check ((Invoke-Sql $db $changeRole $roleParams) -eq 1) 'Expected to promote exactly one verified test user.'
    # Non-admin SQL-only fixture makes a constant zero locked count (or counting only unlocked users) detectable.
    $null = Invoke-Sql $db @'
INSERT dbo.Users (Uid, Email, Name, Role, IsLocked, CreatedAt, UpdatedAt)
VALUES (@uid, @email, N'Locked smoke fixture', N'user', 1, SYSUTCDATETIME(), SYSUTCDATETIME());
'@ @{ '@uid' = "locked_$run"; '@email' = "tm.locked.$run@example.com" }

    $stats = Invoke-Api GET $overview 200 'promoted admin' -Token $actorToken
    Check ($stats.userCount -eq 2 -and $stats.lockedUserCount -eq 1 -and $stats.placeCount -eq $catalog.Count) 'Incorrect overview totals.'
    $codes = @('beach','nature','food','culture')
    Check ($stats.categories.Count -eq $codes.Count) 'Unexpected number of overview categories.'
    $counts = foreach ($i in 0..3) {
        $code = $codes[$i]
        $expected = @($catalog | Where-Object category -CEQ $code).Count
        Check ($stats.categories[$i].code -ceq $code -and $stats.categories[$i].count -eq $expected) "Incorrect overview category: $code."
        "$code=$expected"
    }
    Write-Host "[PASS] Users=2, locked=1, places=$($catalog.Count); $($counts -join ', '); no-store."

    if ($VerifyProvisioning) {
        # 1. Provision regular 'user' account (testing whitespace trim + email lowercasing).
        $w2UserEmail = "tm.w2.user.$run@example.com"
        $w2UserPass = "Tm9!$([Guid]::NewGuid().ToString('N'))"
        $w2UserTrack = Register-TrackedAccount 'provisioned-user' $w2UserEmail $w2UserPass
        $createdUser = Invoke-Api POST $adminUsers 201 'provision regular user' -Token $actorToken -Body @{
            email = "  TM.W2.User.$run@Example.Com  "
            password = $w2UserPass
            name = '  Wave2 User  '
            role = 'user'
        }
        Check ($createdUser.uid -and $createdUser.email -ceq $w2UserEmail -and $createdUser.name -ceq 'Wave2 User' -and $createdUser.role -ceq 'user') 'Provisioned regular user response mismatch.'
        $uSignIn = Invoke-Firebase signInWithPassword @{ email = $w2UserEmail; password = $w2UserPass; returnSecureToken = $true }
        $uToken = [string]$uSignIn.idToken
        $w2UserTrack.IdToken = $uToken
        $uLookup = Invoke-Firebase lookup @{ idToken = $uToken }
        Check ($uLookup.users.Count -eq 1 -and $uLookup.users[0].localId -ceq $createdUser.uid -and $uLookup.users[0].email -ceq $w2UserEmail -and $uLookup.users[0].emailVerified -eq $true -and $uLookup.users[0].displayName -ceq 'Wave2 User') 'Provisioned user emailVerified or Firebase profile mismatch.'
        $uMe = Invoke-Api GET '/api/auth/me' 200 'provisioned user /me' -Token $uToken
        Check ($uMe.uid -ceq $createdUser.uid -and $uMe.role -ceq 'user' -and -not $uMe.isLocked) 'Provisioned user /me mismatch.'
        Invoke-Api GET $overview 403 'provisioned user overview' -Token $uToken
        Invoke-Api POST $adminUsers 403 'provisioned user create' -Token $uToken -Body @{}
        Write-Host '[PASS] Provisioned regular user signed in, emailVerified=true confirmed, admin endpoints rejected (403).'

        # 2. Provision 'admin' account and confirm real sign-in, emailVerified=true, and admin access.
        $w2AdminEmail = "tm.w2.admin.$run@example.com"
        $w2AdminPass = "Tm9!$([Guid]::NewGuid().ToString('N'))"
        $w2AdminTrack = Register-TrackedAccount 'provisioned-admin' $w2AdminEmail $w2AdminPass
        $createdAdmin = Invoke-Api POST $adminUsers 201 'provision admin user' -Token $actorToken -Body @{
            email = $w2AdminEmail
            password = $w2AdminPass
            name = 'Wave2 Admin'
            role = 'admin'
        }
        Check ($createdAdmin.uid -and $createdAdmin.email -ceq $w2AdminEmail -and $createdAdmin.name -ceq 'Wave2 Admin' -and $createdAdmin.role -ceq 'admin') 'Provisioned admin response mismatch.'
        $aSignIn = Invoke-Firebase signInWithPassword @{ email = $w2AdminEmail; password = $w2AdminPass; returnSecureToken = $true }
        $aToken = [string]$aSignIn.idToken
        $w2AdminTrack.IdToken = $aToken
        $aLookup = Invoke-Firebase lookup @{ idToken = $aToken }
        Check ($aLookup.users.Count -eq 1 -and $aLookup.users[0].localId -ceq $createdAdmin.uid -and $aLookup.users[0].email -ceq $w2AdminEmail -and $aLookup.users[0].emailVerified -eq $true -and $aLookup.users[0].displayName -ceq 'Wave2 Admin') 'Provisioned admin emailVerified or Firebase profile mismatch.'
        $aMe = Invoke-Api GET '/api/auth/me' 200 'provisioned admin /me' -Token $aToken
        Check ($aMe.uid -ceq $createdAdmin.uid -and $aMe.role -ceq 'admin' -and -not $aMe.isLocked) 'Provisioned admin /me mismatch.'
        $aStats = Invoke-Api GET $overview 200 'provisioned admin overview' -Token $aToken
        Check ($aStats.userCount -eq 4 -and $aStats.lockedUserCount -eq 1 -and $aStats.placeCount -eq $catalog.Count) 'Provisioned admin overview counts mismatch.'
        Write-Host '[PASS] Provisioned admin signed in, emailVerified=true confirmed, admin overview verified (users=4, locked=1).'

        # 3. Duplicate checks: (a) SQL duplicate returns 409 without mutating existing user; (b) Firebase-only duplicate returns 409 without deleting Firebase user.
        Invoke-Api POST $adminUsers 409 'duplicate email in SQL' -Token $actorToken -Body @{
            email = "TM.W2.USER.$run@EXAMPLE.COM"
            # Reuse this run's test password so cleanup still works if a regression overwrites the synthetic identity.
            password = $w2UserPass
            name = 'Duplicate SQL Probe'
            role = 'admin'
        }
        Check ((Invoke-Sql $db 'SELECT Role FROM dbo.Users WHERE Uid=@uid;' @{ '@uid' = $createdUser.uid }) -ceq 'user') 'SQL duplicate attempt mutated existing user role.'

        Check ((Invoke-Sql $db 'DELETE FROM dbo.Users WHERE Uid=@uid; SELECT @@ROWCOUNT;' @{ '@uid' = $createdUser.uid }) -eq 1) 'Could not remove provisioned user SQL row for Firebase-only duplicate check.'
        Invoke-Api POST $adminUsers 409 'duplicate email in Firebase only' -Token $actorToken -Body @{
            email = $w2UserEmail
            password = $w2UserPass
            name = 'Firebase Conflict'
            role = 'admin'
        }
        Check ((Invoke-Sql $db 'SELECT COUNT(*) FROM dbo.Users WHERE Email=@email;' @{ '@email' = $w2UserEmail }) -eq 0) 'Firebase-only duplicate inserted a SQL row.'
        $stillInFb = Invoke-Firebase lookup @{ idToken = $uToken }
        Check ($stillInFb.users.Count -eq 1 -and $stillInFb.users[0].localId -ceq $createdUser.uid) 'Firebase-only duplicate check unexpectedly affected pre-existing Firebase user.'
        Write-Host '[PASS] Duplicate email rejected with 409 for both SQL and Firebase-only conflicts without mutation or deletion.'

        # 4. Controlled SQL insert failure -> confirmed Firebase compensating rollback.
        $rollbackEmail = "tm.w2.rollback.$run@example.com"
        $rollbackPass = "Tm9!$([Guid]::NewGuid().ToString('N'))"
        Check ($rollbackEmail -cmatch '\A[a-z0-9.@]+\z') 'Unexpected rollback email characters.'
        $rollbackTrack = Register-TrackedAccount 'rollback-probe' $rollbackEmail $rollbackPass
        $null = Invoke-Sql $db "ALTER TABLE dbo.Users ADD CONSTRAINT CK_Smoke_RejectRollback CHECK (Email <> N'$rollbackEmail');"
        try {
            $raw503 = Invoke-Api POST $adminUsers 503 'controlled SQL insert failure rollback' -Token $actorToken -Body @{
                email = $rollbackEmail
                password = $rollbackPass
                name = 'Rollback Probe'
                role = 'user'
            } -ReturnRawBody
        } finally {
            $null = Invoke-Sql $db "IF OBJECT_ID(N'dbo.CK_Smoke_RejectRollback', N'C') IS NOT NULL ALTER TABLE dbo.Users DROP CONSTRAINT CK_Smoke_RejectRollback;"
        }
        Check ($raw503 -notmatch 'provisioning_recovery_required') 'Rollback probe returned recovery_required instead of confirmed rollback.'
        Check (-not $raw503.Contains($rollbackPass) -and $raw503.IndexOf($rollbackEmail, [StringComparison]::OrdinalIgnoreCase) -lt 0) '503 error body leaked rollback probe credentials or email.'
        $sawRollbackWarning = $false
        $logTimer = [Diagnostics.Stopwatch]::StartNew()
        while ($logTimer.ElapsedMilliseconds -lt 3000) {
            $logRead = $api.StandardOutput.ReadLineAsync()
            if (-not $logRead.Wait([int][Math]::Max(1, 3000 - $logTimer.ElapsedMilliseconds)) -or $null -eq $logRead.Result) { break }
            if ($logRead.Result -like '*Admin provision rolled back after SQL insert failed.*') {
                $sawRollbackWarning = $true
                break
            }
        }
        Check $sawRollbackWarning 'Did not observe confirmed SQL-failure rollback warning from AdminUserService (503 may have occurred before SQL insert).'
        Check ((Invoke-Sql $db 'SELECT COUNT(*) FROM dbo.Users WHERE Email=@email;' @{ '@email' = $rollbackEmail }) -eq 0) 'Rollback probe persisted a SQL row.'
        $probeSignIn = Invoke-Firebase signInWithPassword @{ email = $rollbackEmail; password = $rollbackPass; returnSecureToken = $true } -ExpectRejected
        if (-not $probeSignIn.Rejected) {
            if ($null -ne $probeSignIn.Json -and $probeSignIn.Json.idToken) { $rollbackTrack.IdToken = [string]$probeSignIn.Json.idToken }
            throw 'Controlled SQL insert failure left an orphan Firebase account (signInWithPassword succeeded).'
        }
        $rollbackTrack.Active = $false
        Write-Host '[PASS] Controlled SQL insert failure triggered confirmed Firebase rollback (503, rollback warning confirmed, no SQL row, Firebase sign-in rejected).'
    }

    if ($VerifyPlaces) { Invoke-PlacesSmoke -Token $actorToken }

    $roleParams['@old'] = 'admin'
    $roleParams['@new'] = 'user'
    Check ((Invoke-Sql $db $changeRole $roleParams) -eq 1) 'Expected to revoke exactly one admin role.'
    Invoke-Api GET $overview 403 'same token after SQL role revocation' -Token $actorToken
    if ($VerifyProvisioning) {
        Invoke-Api POST $adminUsers 403 'same token create after SQL role revocation' -Token $actorToken -Body @{}
    }
} finally {
    # Cleanup steps are independent: a failed live delete must not prevent local teardown (or silently pass).
    $failures = @()
    $deletedCount = 0
    foreach ($acct in $trackedAccounts) {
        if (-not $acct.Active) { continue }
        try {
            $tok = [string]$acct.IdToken
            if ([string]::IsNullOrWhiteSpace($tok)) {
                $recovered = Invoke-Firebase signInWithPassword @{ email = $acct.Email; password = $acct.Password; returnSecureToken = $true } -ExpectRejected
                # Generic invalid credentials cannot prove an ambiguous create left no account.
                Check (-not $recovered.Rejected) 'Could not confirm ownership for self-deletion.'
                $tok = [string]$recovered.Json.idToken
            }
            Check (-not [string]::IsNullOrWhiteSpace($tok)) 'Missing self-delete token.'
            Invoke-Firebase delete @{ idToken = $tok }
            $deletedCount++
            Write-Host "[CLEANUP] Firebase confirmed accounts:delete for synthetic account ($($acct.Label))."
        } catch {
            $failures += "Firebase self-deletion unconfirmed ($($acct.Label))"
        }
    }
    if ($publicClient) { $publicClient.Dispose() }
    if ($client) { $client.Dispose() }
    if ($api) {
        try {
            if (-not $api.HasExited) { $api.Kill(); Check ($api.WaitForExit(10000)) 'API shutdown timeout.' }
        } catch { $failures += 'API shutdown' } finally { $api.Dispose() }
    }
    if ($ownsInstance) {
        try {
            $null = Invoke-Sql master "IF DB_ID(N'$db') IS NOT NULL BEGIN ALTER DATABASE [$db] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE [$db]; END;"
        } catch { $failures += 'database drop' }
        try {
            & $localDb stop $instance -k | Out-Null
            & $localDb delete $instance | Out-Null
            Check ($LASTEXITCODE -eq 0) 'Instance deletion failed.'
        } catch { $failures += 'LocalDB deletion' }
    }
    try { if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force } }
    catch { $failures += 'temporary build removal' }
    if ($failures.Count) { throw "Cleanup incomplete: $($failures -join ', '). Run: $run." }
}
if ($VerifyPlaces) {
    $waves = if ($VerifyProvisioning) { 'Wave 1 + Wave 2 provisioning + Wave 3 places' } else { 'Wave 1 + Wave 3 places' }
    Write-Host "PASS: live $waves smoke (create/edit/hide/restore and anonymous visibility verified; self-deleted Firebase accounts: $deletedCount); disposable API, SQL database, instance and build removed."
} elseif ($VerifyProvisioning) {
    Write-Host "PASS: live Wave 1 + Wave 2 provisioning smoke ($deletedCount synthetic Firebase accounts self-deleted); disposable API, SQL database, instance and build removed."
} else {
    Write-Host "PASS: live Wave 1 authorization and overview counts ($deletedCount synthetic Firebase account self-deleted); disposable API, SQL database, instance and build removed."
}
