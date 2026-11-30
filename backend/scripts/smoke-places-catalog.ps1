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
    param([string]$Method, [string]$Path, [int]$Expected, [hashtable]$Payload = $null, [string]$Note = '')
    $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::new($Method), $Path)
    try {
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
                return (ConvertFrom-Json -InputObject $body)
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
        & $dotnet ef database update --project $projectDir --no-build --connection $connectionString --no-color
        if ($LASTEXITCODE -ne 0) { throw 'Could not apply EF migrations to disposable LocalDB.' }
    } finally {
        Pop-Location
    }

    # 1. Dry-run leaves table empty
    $dryResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath -DryRun
    Assert-Smoke ($dryResult.DryRun -and $dryResult.Inserted -eq $expectedCount) 'Dry-run did not report planned inserts.'
    $countAfterDryRun = [int](Invoke-SmokeSql $db 'SELECT COUNT(*) FROM dbo.Places;')
    Assert-Smoke ($countAfterDryRun -eq 0) "Dry-run modified dbo.Places (count=$countAfterDryRun)."
    Write-Host '[PASS] Dry-run verified 0 persisted rows.'

    # 2. First import inserts all curated rows
    $firstResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath
    Assert-Smoke ($firstResult.Inserted -eq $expectedCount -and $firstResult.Updated -eq 0 -and $firstResult.Unchanged -eq 0) 'Unexpected first import counts.'
    $countAfterImport = [int](Invoke-SmokeSql $db 'SELECT COUNT(*) FROM dbo.Places;')
    Assert-Smoke ($countAfterImport -eq $expectedCount) "Expected $expectedCount rows after import, got $countAfterImport."
    Write-Host "[PASS] Initial import persisted $countAfterImport rows."

    # 3. Second import is idempotent
    $secondResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath
    Assert-Smoke ($secondResult.Inserted -eq 0 -and $secondResult.Updated -eq 0 -and $secondResult.Unchanged -eq $expectedCount) 'Second import was not idempotent.'
    Write-Host '[PASS] Second import reported 0 inserted, 0 updated.'

    # 4. Modified row is updated and normalized columns are refreshed (including accent/case drift)
    $null = Invoke-SmokeSql $db "UPDATE dbo.Places SET Name = N'Ho Hoan Kiem', NormalizedName = N'stale place' WHERE Id = N'hoan_kiem';"
    $updateResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath
    Assert-Smoke ($updateResult.Inserted -eq 0 -and $updateResult.Updated -eq 1 -and $updateResult.Unchanged -eq ($expectedCount - 1)) 'Expected 1 updated row after drift.'
    $restoredNorm = [string](Invoke-SmokeSql $db "SELECT NormalizedName FROM dbo.Places WHERE Id = N'hoan_kiem';")
    Assert-Smoke ($restoredNorm -ceq 'ho hoan kiem') "NormalizedName mismatch after restore: '$restoredNorm'."
    Write-Host '[PASS] Drifted row restored and NormalizedName verified.'

    # 5. Non-catalog rows are preserved safely during import
    $null = Invoke-SmokeSql $db @"
INSERT INTO dbo.Places (Id, Name, Description, Category, RegionId, RegionName, CountryCode, Latitude, Longitude, SourceUrl, VerifiedOn, NormalizedName, NormalizedRegionName, NormalizedDescription)
VALUES (N'custom_smoke_place', N'Custom', N'Temp row', N'culture', N'ha_noi', N'Ha Noi', N'VN', 21.0, 105.8, N'https://example.org', '2026-11-29', N'custom', N'ha noi', N'temp row');
"@
    $preserveResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath
    Assert-Smoke ($preserveResult.Inserted -eq 0 -and $preserveResult.Updated -eq 0 -and $preserveResult.Unchanged -eq $expectedCount) 'Unexpected counts when extra row exists.'
    $countWithExtra = [int](Invoke-SmokeSql $db 'SELECT COUNT(*) FROM dbo.Places;')
    Assert-Smoke ($countWithExtra -eq ($expectedCount + 1)) 'Importer unexpectedly removed pre-existing row.'
    $previewPrune = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath -PruneMissing -DryRun
    $countAfterPreview = [int](Invoke-SmokeSql $db 'SELECT COUNT(*) FROM dbo.Places;')
    Assert-Smoke ($previewPrune.Pruned -eq 1 -and $countAfterPreview -eq $countWithExtra) 'Prune dry-run did not preview and roll back the deletion.'
    $pruneResult = & $importScript -ConnectionString $connectionString -CatalogPath $catalogPath -PruneMissing
    $countAfterPrune = [int](Invoke-SmokeSql $db 'SELECT COUNT(*) FROM dbo.Places;')
    Assert-Smoke ($pruneResult.Pruned -eq 1 -and $countAfterPrune -eq $expectedCount) 'Prune did not remove the non-catalog row.'
    Write-Host '[PASS] Default import preserved the extra row; prune preview rolled back, and explicit prune removed it.'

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
    Assert-Smoke ($regionIds.Count -eq 3 -and 'ha_noi' -in $regionIds -and 'da_nang' -in $regionIds -and 'can_tho' -in $regionIds) 'Unexpected regions list.'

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
