#requires -Version 5.1
<#
.SYNOPSIS
Runs catalog validation, idempotent SQL import, schema adaptation, and API smoke checks
using a disposable SQL Server LocalDB instance and an isolated temporary TravelMate.Api process.
.DESCRIPTION
Does not touch TravelMateDb, (localdb)\MSSQLLocalDB, or port 5118.
Requires Windows, .NET 10 SDK, and SqlLocalDB.exe.
Run from the repository root:
    powershell -NoProfile -ExecutionPolicy Bypass -File backend/scripts/smoke-places-catalog.ps1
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
$catalogPath = Join-Path $backendDir 'catalog\places.json'
$validateScript = Join-Path $PSScriptRoot 'validate-catalog.ps1'
$importScript = Join-Path $PSScriptRoot 'import-places.ps1'

$instance = 'TravelMatePlacesSmoke_' + [Guid]::NewGuid().ToString('N')
$workDir = Join-Path ([IO.Path]::GetTempPath()) $instance
$projectDir = Join-Path $workDir 'TravelMate.Api'
# LocalDB instances share the default database file directory; isolate database names too.
$db = $instance
$schemaDb = $instance + '_SchemaProbe'
$server = "(localdb)\$instance"
$connectionString = "Server=$server;Database=$db;Integrated Security=True;TrustServerCertificate=True"
$schemaConnectionString = "Server=$server;Database=$schemaDb;Integrated Security=True;TrustServerCertificate=True"

$api = $null
$client = $null
$ownsInstance = $false
$assertions = 0

function Assert-Smoke {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) { throw $Message }
    $script:assertions++
}

function Invoke-SmokeSql {
    param([string]$Database, [string]$Query)
    $connection = [System.Data.SqlClient.SqlConnection]::new("Server=$server;Database=$Database;Integrated Security=True;TrustServerCertificate=True;Pooling=False;Connect Timeout=15")
    try {
        $connection.Open()
        $command = $connection.CreateCommand()
        try {
            $command.CommandText = $Query
            return $command.ExecuteScalar()
        } finally {
            $command.Dispose()
        }
    } finally {
        $connection.Dispose()
    }
}

function Invoke-SmokeApi {
    param([string]$Method, [string]$Path, [int]$Expected, [hashtable]$Payload = $null, [string]$Note = '', [string]$DevUid = '')
    $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::new($Method), $Path)
    try {
        if ($DevUid) { $request.Headers.Add('X-Dev-Uid', $DevUid) }
        if ($null -ne $Payload) {
            $request.Content = [System.Net.Http.StringContent]::new(($Payload | ConvertTo-Json -Depth 8 -Compress), [Text.Encoding]::UTF8, 'application/json')
        }
        $response = $client.SendAsync($request).GetAwaiter().GetResult()
        try {
            $status = [int]$response.StatusCode
            $label = "$Method $Path $Note".Trim()
            Assert-Smoke ($status -eq $Expected) "$label returned $status; expected $Expected."
            Write-Host "[PASS] $label -> $status"
            if ($status -in @(200, 201)) {
                $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
                return (& (Join-Path $PSScriptRoot 'ConvertFrom-SmokeApiJson.ps1') $body)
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
    $validatedPlaces = @(& $validateScript -CatalogPath $catalogPath -PassThru)
    $expectedCount = $validatedPlaces.Count
    Assert-Smoke ($expectedCount -gt 0) 'Catalog count must be > 0.'

    $null = New-Item -ItemType Directory -Path $projectDir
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
        if ($LASTEXITCODE -ne 0) { throw 'Could not restore local dotnet-ef tool.' }
        & $dotnet build (Join-Path $projectDir 'TravelMate.Api.csproj') -c Debug --nologo --verbosity quiet
        if ($LASTEXITCODE -ne 0) { throw 'Could not build temporary API copy.' }
        & $dotnet ef database update AddPlaceVisibilityAndConcurrency --project $projectDir --no-build --connection $connectionString --no-color
        if ($LASTEXITCODE -ne 0) { throw 'Could not prepare the pre-ownership schema.' }
        # No trustworthy ownership evidence for legacy rows, even with a catalog-looking ID.
        $null = Invoke-SmokeSql $db @'
INSERT dbo.Places (Id, Name, Description, Category, RegionId, RegionName, CountryCode, Latitude, Longitude, SourceUrl, VerifiedOn, NormalizedName, NormalizedRegionName, NormalizedDescription, UpdatedAt)
VALUES (N'custom_smoke_place', N'Custom', N'Temp row', N'culture', N'smoke_region', N'Smoke Region', N'VN', 21.0, 105.8, N'https://example.org', '2026-11-29', N'custom', N'smoke region', N'temp row', '2001-01-01');
'@
        & $dotnet ef database update --project $projectDir --no-build --connection $connectionString --no-color
        if ($LASTEXITCODE -ne 0) { throw 'Could not apply EF migrations to disposable LocalDB.' }
    } finally {
        Pop-Location
    }

    # 1. Migration conservatively protects existing data; dry-run leaves that data alone.
    $legacyQuery = "SELECT COUNT(*) FROM dbo.Places WHERE Id = N'custom_smoke_place' AND Name = N'Custom' AND IsAdminManaged = 1 AND IsHidden = 0 AND UpdatedAt = '2001-01-01';"
    Assert-Smoke ((Invoke-SmokeSql $db $legacyQuery) -eq 1) 'Migration did not protect the existing row.'
    $dryResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath -DryRun
    Assert-Smoke ($dryResult.DryRun -and $dryResult.Inserted -eq $expectedCount) 'Dry-run did not report planned inserts.'
    $countAfterDryRun = [int](Invoke-SmokeSql $db 'SELECT COUNT(*) FROM dbo.Places;')
    Assert-Smoke ($countAfterDryRun -eq 1 -and (Invoke-SmokeSql $db $legacyQuery) -eq 1) "Dry-run modified dbo.Places (count=$countAfterDryRun)."
    Write-Host '[PASS] Dry-run inserted no rows and preserved the legacy row.'

    # 2. First import inserts all curated rows
    $firstResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath
    Assert-Smoke ($firstResult.Inserted -eq $expectedCount -and $firstResult.Updated -eq 0 -and $firstResult.Unchanged -eq 0) 'Unexpected first import counts.'
    $countAfterImport = [int](Invoke-SmokeSql $db 'SELECT COUNT(*) FROM dbo.Places WHERE IsAdminManaged = 0;')
    Assert-Smoke ($countAfterImport -eq $expectedCount) "Expected $expectedCount file-managed rows, got $countAfterImport."
    Write-Host "[PASS] Initial import persisted $countAfterImport rows."

    # 3. Second import is idempotent, including a place hidden by an admin.
    $null = Invoke-SmokeSql $db "UPDATE dbo.Places SET IsHidden = 1, UpdatedAt = '2001-01-01' WHERE Id = N'hoan_kiem';"
    $secondResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath
    Assert-Smoke ($secondResult.Inserted -eq 0 -and $secondResult.Updated -eq 0 -and $secondResult.Unchanged -eq $expectedCount) 'Second import was not idempotent.'
    $unchangedHidden = Invoke-SmokeSql $db "SELECT COUNT(*) FROM dbo.Places WHERE Id = N'hoan_kiem' AND IsHidden = 1 AND UpdatedAt = '2001-01-01';"
    Assert-Smoke ($unchangedHidden -eq 1) 'Unchanged catalog import altered visibility or version.'
    Write-Host '[PASS] Second import reported 0 inserted, 0 updated; hidden flag and version preserved.'

    # 4. Modified row is updated and normalized columns are refreshed (including accent/case drift)
    $null = Invoke-SmokeSql $db "UPDATE dbo.Places SET Name = N'Ho Hoan Kiem', NormalizedName = N'stale place' WHERE Id = N'hoan_kiem';"
    $updateResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath
    Assert-Smoke ($updateResult.Inserted -eq 0 -and $updateResult.Updated -eq 1 -and $updateResult.Unchanged -eq ($expectedCount - 1)) 'Expected 1 updated row after drift.'
    $restoredNorm = [string](Invoke-SmokeSql $db "SELECT NormalizedName FROM dbo.Places WHERE Id = N'hoan_kiem';")
    Assert-Smoke ($restoredNorm -ceq 'ho hoan kiem') "NormalizedName mismatch after restore: '$restoredNorm'."
    $updatedHidden = Invoke-SmokeSql $db "SELECT COUNT(*) FROM dbo.Places WHERE Id = N'hoan_kiem' AND IsHidden = 1 AND UpdatedAt > '2001-01-01';"
    Assert-Smoke ($updatedHidden -eq 1) 'Updating catalog content must preserve visibility and advance the version.'
    Write-Host '[PASS] Drifted row restored and NormalizedName verified; hidden flag preserved and version advanced.'
    # Exercise equality against the importer's actual SQL expression with a fixed clock;
    # trying to arrange equal readings of the system clock would make this test flaky.
    $nextVersion = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'place-next-version.sql')).Trim()
    $equalAdvance = Invoke-SmokeSql $db @"
DECLARE @now datetime2(7) = '2100-01-01T00:00:00.1234567';
SELECT DATEDIFF_BIG(nanosecond, [UpdatedAt], $nextVersion) FROM (VALUES (@now)) p([UpdatedAt]);
"@
    Assert-Smoke ($equalAdvance -eq 100) 'An equal clock reading must advance the version by one 100 ns tick.'

    # Now run the entire importer with a prior version ahead of the real clock.
    $null = Invoke-SmokeSql $db "UPDATE dbo.Places SET Name = N'Drift', UpdatedAt = '2100-01-01T00:00:00.1234567' WHERE Id = N'hoan_kiem';"
    $skewResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath
    $skewQuery = "SELECT COUNT(*) FROM dbo.Places WHERE Id = N'hoan_kiem' AND IsHidden = 1 AND Name <> N'Drift' AND UpdatedAt = '2100-01-01T00:00:00.1234568';"
    Assert-Smoke ($skewResult.Updated -eq 1 -and (Invoke-SmokeSql $db $skewQuery) -eq 1) 'Clock skew must not rewind the version or change visibility on a content update.'
    Write-Host '[PASS] Equal/backward clock: version advanced by exactly one tick.'
    $null = Invoke-SmokeSql $db "UPDATE dbo.Places SET IsHidden = 0 WHERE Id = N'hoan_kiem';"

    # 5. Normal import never touches non-file rows. Legacy prune calls must refuse, even in dry-run.
    Assert-Smoke ((Invoke-SmokeSql $db $legacyQuery) -eq 1) 'Import removed, hid or changed a SQL-only row.'
    foreach ($preview in @($true, $false)) {
        $blocked = $false
        try {
            $null = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath -PruneMissing -DryRun:$preview
        } catch {
            if ($_.Exception.Message -notmatch 'Remove -PruneMissing') { throw }
            $blocked = $true
        }
        Assert-Smoke $blocked 'Importer did not refuse unsafe -PruneMissing.'
        Assert-Smoke ((Invoke-SmokeSql $db $legacyQuery) -eq 1) 'Refused prune altered the SQL-only row.'
    }
    Write-Host '[PASS] SQL-only row preserved; legacy prune refused with and without -DryRun.'

    # 6. Dynamic schema adaptation checks on separate disposable DB
    $null = Invoke-SmokeSql 'master' "CREATE DATABASE [$schemaDb];"
    $null = Invoke-SmokeSql $schemaDb @'
CREATE TABLE dbo.Places (
    Id nvarchar(120) NOT NULL PRIMARY KEY,
    Name nvarchar(200) NOT NULL,
    Description nvarchar(4000) NOT NULL,
    Category nvarchar(64) NOT NULL,
    RegionId nvarchar(100) NOT NULL,
    RegionName nvarchar(200) NOT NULL,
    CountryCode nvarchar(8) NOT NULL,
    Latitude float NOT NULL,
    Longitude float NOT NULL,
    SourceUrl nvarchar(500) NOT NULL,
    VerifiedOn date NOT NULL,
    ImageUrl nvarchar(500) NULL,
    ImageSourceUrl nvarchar(500) NULL,
    ImageCredit nvarchar(300) NULL,
    ImageLicense nvarchar(200) NULL
);
'@
    $blocked = $false
    try {
        $null = & $importScript -ConnectionString $schemaConnectionString -CatalogPath $catalogPath
    } catch {
        if ($_.Exception.Message -notmatch 'Apply the ProtectAdminManagedPlaces EF migration') { throw }
        $blocked = $true
    }
    Assert-Smoke ($blocked -and (Invoke-SmokeSql $schemaDb 'SELECT COUNT(*) FROM dbo.Places;') -eq 0) 'Importer did not refuse an unmigrated table before writing.'
    $null = Invoke-SmokeSql $schemaDb 'ALTER TABLE dbo.Places ADD IsAdminManaged bit NOT NULL DEFAULT 1;'
    $null = Invoke-SmokeSql $schemaDb 'ALTER TABLE dbo.Places ADD UpdatedAt datetime2(3) NULL;'
    $blocked = $false
    try {
        $null = & $importScript -ConnectionString $schemaConnectionString -CatalogPath $catalogPath
    } catch {
        if ($_.Exception.Message -notlike '*UpdatedAt must be datetime2(7)*') { throw }
        $blocked = $true
    }
    Assert-Smoke ($blocked -and (Invoke-SmokeSql $schemaDb 'SELECT COUNT(*) FROM dbo.Places;') -eq 0) 'Importer accepted a version column that rounds off a tick.'
    $null = Invoke-SmokeSql $schemaDb 'ALTER TABLE dbo.Places DROP COLUMN UpdatedAt;'
    $probeResult1 = & $importScript -ConnectionString $schemaConnectionString -CatalogPath $catalogPath
    Assert-Smoke ($probeResult1.Inserted -eq $expectedCount) 'Schema without Normalized* columns failed import.'
    Write-Host '[PASS] Importer adapted to schema without Normalized* columns.'

    $null = Invoke-SmokeSql $schemaDb @'
ALTER TABLE dbo.Places ADD
    Notes nvarchar(100) NULL,
    UpdatedAtUtc datetime2 NOT NULL CONSTRAINT DF_Places_UpdatedAtUtc DEFAULT SYSUTCDATETIME();
'@
    $probeResult2 = & $importScript -ConnectionString $schemaConnectionString -CatalogPath $catalogPath
    Assert-Smoke ($probeResult2.Unchanged -eq $expectedCount) 'Schema with extra nullable/defaulted columns failed import.'
    $defaultCount = [int](Invoke-SmokeSql $schemaDb 'SELECT COUNT(*) FROM dbo.Places WHERE UpdatedAtUtc IS NOT NULL;')
    Assert-Smoke ($defaultCount -eq $expectedCount) 'Default constraint on extra column was not populated.'
    Write-Host '[PASS] Importer adapted to extra nullable/defaulted columns.'

    $null = Invoke-SmokeSql $schemaDb 'TRUNCATE TABLE dbo.Places; ALTER TABLE dbo.Places ADD RequiredExtra nvarchar(50) NOT NULL;'
    $blockedExtra = $false
    try {
        $null = & $importScript -ConnectionString $schemaConnectionString -CatalogPath $catalogPath
    } catch {
        if ($_.Exception.Message -match 'RequiredExtra') {
            $blockedExtra = $true
        } else {
            throw
        }
    }
    Assert-Smoke $blockedExtra 'Importer did not fail fast with diagnostic error on unmapped NOT NULL column without default.'
    Write-Host '[PASS] Importer detected unmapped NOT NULL column lacking a default.'

    # 6b. Mid-batch SQL constraint failure rolls back earlier inserts atomically
    $null = Invoke-SmokeSql $schemaDb @'
ALTER TABLE dbo.Places DROP COLUMN RequiredExtra;
DELETE FROM dbo.Places;
ALTER TABLE dbo.Places ADD CONSTRAINT CK_Places_TestRollback CHECK (Id <> N'my_khe');
'@
    $rolledBack = $false
    try {
        & $importScript -ConnectionString $schemaConnectionString -CatalogPath $catalogPath
    } catch {
        if ($_.Exception.Message -match 'CK_Places_TestRollback') {
            $rolledBack = $true
        } else {
            throw
        }
    }
    Assert-Smoke $rolledBack 'Importer did not surface mid-batch constraint error.'
    $countAfterRollback = [int](Invoke-SmokeSql $schemaDb 'SELECT COUNT(*) FROM dbo.Places;')
    Assert-Smoke ($countAfterRollback -eq 0) "Mid-batch failure was not rolled back atomically (count=$countAfterRollback)."
    Write-Host '[PASS] Mid-batch failure rolled back entire transaction atomically.'

    # 7. Start isolated TravelMate.Api and verify /api/places endpoints against imported data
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
    Assert-Smoke ($null -ne $baseUrl -and $baseUrl.Port -ne 5118) 'Could not find isolated loopback listener.'
    Write-Host "Isolated API: $baseUrl; LocalDB instance: $instance"

    $handler = [System.Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $handler.AllowAutoRedirect = $false
    $client = [System.Net.Http.HttpClient]::new($handler)
    $client.BaseAddress = $baseUrl
    $client.Timeout = [TimeSpan]::FromSeconds(20)

    $regions = @(Invoke-SmokeApi GET '/api/places/regions' 200)
    $regionIds = @($regions | ForEach-Object { $_.id })
    Assert-Smoke ($regionIds.Count -eq 4 -and 'ha_noi' -in $regionIds -and 'da_nang' -in $regionIds -and 'can_tho' -in $regionIds -and 'smoke_region' -in $regionIds) 'Expected the three file regions and the preserved SQL-only region.'

    $hnSearch = Invoke-SmokeApi GET '/api/places?regionId=ha_noi&q=hoan%20kiem' 200 -Note '(diacritic-insensitive search)'
    Assert-Smoke (@($hnSearch.items | Where-Object { $_.id -eq 'hoan_kiem' }).Count -eq 1) 'Diacritic-insensitive search failed for hoan kiem.'

    $dnSearch = Invoke-SmokeApi GET '/api/places?regionId=da_nang&q=dieu%20khac' 200 -Note '(Vietnamese D-with-stroke search parity)'
    Assert-Smoke (@($dnSearch.items | Where-Object { $_.id -eq 'cham' }).Count -eq 1) 'Search failed for Vietnamese D-with-stroke normalization (dieu khac).'

    $dnBeaches = Invoke-SmokeApi GET '/api/places?regionId=da_nang&category=beach&pageSize=10' 200 -Note '(beach filter)'
    $beachIds = @($dnBeaches.items | ForEach-Object { $_.id })
    Assert-Smoke ('my_khe' -in $beachIds -and 'non_nuoc' -in $beachIds) 'Missing expected Da Nang beaches.'

    $caiRang = Invoke-SmokeApi GET '/api/places/cho_noi_cai_rang' 200 -Note '(by id with attribution)'
    Assert-Smoke ($caiRang.regionId -eq 'can_tho' -and -not [string]::IsNullOrWhiteSpace($caiRang.imageCredit) -and -not [string]::IsNullOrWhiteSpace($caiRang.imageLicense)) 'Missing attribution on cho_noi_cai_rang.'

    $dacKim = Invoke-SmokeApi GET '/api/places/bun_cha_dac_kim' 200 -Note '(by id without image)'
    Assert-Smoke ($dacKim.regionId -eq 'ha_noi' -and $null -eq $dacKim.PSObject.Properties['imageUrl']) 'Expected null imageUrl to be omitted on bun_cha_dac_kim.'

    $nearbyDn = Invoke-SmokeApi POST '/api/places/nearby' 200 @{ latitude = 16.0606; longitude = 108.2470; radiusKm = 15; pageSize = 20 } '(Da Nang nearby)'
    Assert-Smoke (@($nearbyDn.items).Count -ge 5 -and $nearbyDn.items[0].regionId -eq 'da_nang') 'Unexpected Da Nang nearby results.'

    $nearbyCt = Invoke-SmokeApi POST '/api/places/nearby' 200 @{ latitude = 10.033; longitude = 105.788; radiusKm = 15; pageSize = 20 } '(Can Tho nearby)'
    Assert-Smoke (@($nearbyCt.items).Count -ge 5 -and $nearbyCt.items[0].regionId -eq 'can_tho') 'Unexpected Can Tho nearby results.'

    # Exercise actual admin writes (not just SQL-set flags), including a custom ID later added to a file.
    $null = Invoke-SmokeSql $db @'
INSERT dbo.Users (Uid, Email, Name, Role, IsLocked, CreatedAt, UpdatedAt)
VALUES (N'editor', N'editor@example.org', N'Catalog smoke', N'admin', 0, SYSUTCDATETIME(), SYSUTCDATETIME());
'@
    $adminPath = '/api/admin/places'
    $adminInput = @{
        id = 'city_park'; name = 'Name from editor'; description = 'Description from editor'; category = 'nature';
        regionId = 'ha_noi'; regionName = 'Ha Noi'; countryCode = 'VN'; latitude = 21.0; longitude = 105.8;
        sourceUrl = 'https://example.org/park'; verifiedOn = '2026-11-29'
    }
    $created = Invoke-SmokeApi POST $adminPath 201 $adminInput -DevUid editor
    $before = Invoke-SmokeApi GET "$adminPath/hoan_kiem" 200 -DevUid editor
    $adminInput.Remove('id')
    # Even with the SQL clock behind, the pre-import token must be stale and the new token usable.
    $adminInput.version = '2100-01-01T00:00:00.1234567Z'
    Invoke-SmokeApi PUT "$adminPath/hoan_kiem" 409 $adminInput -Note '(stale pre-import version)' -DevUid editor
    Assert-Smoke ($before.version -is [string] -and $before.version -ceq '2100-01-01T00:00:00.1234568Z') 'API did not expose the exact next catalog version.'
    $adminInput.version = $before.version
    $edited = Invoke-SmokeApi PUT "$adminPath/hoan_kiem" 200 $adminInput -DevUid editor

    # Add two entries to a temporary catalog only: one collides with an admin creation,
    # the other with a row that predates the migration. ID equality cannot establish ownership.
    $collisionRows = @(foreach ($id in @('city_park', 'custom_smoke_place')) {
        $copy = $validatedPlaces[0].PSObject.Copy()
        $copy.id = $id
        $copy
    })
    $collisionCatalog = Join-Path $workDir 'collisions.json'
    [IO.File]::WriteAllText($collisionCatalog, (@{ schemaVersion = 1; places = $validatedPlaces + $collisionRows } | ConvertTo-Json -Depth 5))
    foreach ($preview in @($true, $false)) {
        $protected = & $importScript -ConnectionString $connectionString -CatalogPath $collisionCatalog -DryRun:$preview
        Assert-Smoke ($protected.SkippedAdminManaged -eq 3 -and $protected.Unchanged -eq ($expectedCount - 1) -and $protected.Updated -eq 0 -and $protected.Inserted -eq 0) 'Unexpected protected re-import counts.'
        Assert-Smoke ((Invoke-SmokeSql $db $legacyQuery) -eq 1) 'Import overwrote a protected legacy row on ID collision.'
        foreach ($expected in @($created, $edited)) {
            $after = Invoke-SmokeApi GET "$adminPath/$($expected.id)" 200 -DevUid editor
            Assert-Smoke ($after.version -ceq $expected.version -and $after.name -ceq $expected.name -and -not $after.isHidden) 'Import modified an admin-owned place or its version.'
        }
    }
    Write-Host '[PASS] Re-import skipped admin-edited, admin-created and legacy rows even on exact ID matches.'
} finally {
    try {
        if ($null -ne $client) { $client.Dispose() }
        if ($null -ne $api) {
            if (-not $api.HasExited) {
                $api.Kill()
                $null = $api.WaitForExit(10000)
            }
            $api.Dispose()
            Write-Host '[CLEANUP] Isolated API process exited.'
        }
        if ($ownsInstance) {
            try {
                foreach ($targetDb in @($db, $schemaDb)) {
                    $null = Invoke-SmokeSql 'master' "IF DB_ID(N'$targetDb') IS NOT NULL BEGIN ALTER DATABASE [$targetDb] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE [$targetDb]; END;"
                }
                Write-Host '[CLEANUP] Disposable databases removed.'
            } finally {
                & $localDb stop $instance | Out-Null
                & $localDb delete $instance | Out-Null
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

Write-Host "PASS: $assertions catalog validation, idempotent import, schema adaptation, and API assertions succeeded."
