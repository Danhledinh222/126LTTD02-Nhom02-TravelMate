#requires -Version 5.1
<#
.SYNOPSIS
Imports validated catalog rows into an already migrated dbo.Places table.
#>
[CmdletBinding()]
param(
    [string]$ConnectionString = $env:ConnectionStrings__TravelMate,
    [string]$CatalogPath,
    [switch]$PruneMissing,
    [switch]$DryRun,
    [switch]$InitializeOfficial
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ($PruneMissing) {
    throw '-PruneMissing is disabled: dbo.Places has no immutable catalog origin. Remove -PruneMissing and rerun; review retired places individually in the admin UI.'
}
Add-Type -AssemblyName System.Data

if (-not $PSBoundParameters.ContainsKey('ConnectionString') -and [string]::IsNullOrEmpty($ConnectionString)) {
    $ConnectionString = 'Server=localhost;Database=TravelMateDb;Integrated Security=True;TrustServerCertificate=True;Pooling=False'
}
$places = @(& (Join-Path $PSScriptRoot 'validate-catalog.ps1') -CatalogPath $CatalogPath -PassThru -RequireImportReady)

# Never attach editorial sidecars to an alternate fixture or an ID collision in a non-canonical file.
$canonicalPath = (Resolve-Path -LiteralPath (Join-Path (Split-Path -Parent $PSScriptRoot) 'catalog\places.json')).ProviderPath
$isCanonicalCatalog = [string]::IsNullOrWhiteSpace($CatalogPath) -or
    [string]::Equals((Resolve-Path -LiteralPath $CatalogPath).ProviderPath, $canonicalPath, [StringComparison]::OrdinalIgnoreCase)
$budgetRows = @()
$guidance = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
if ($isCanonicalCatalog) {
    foreach ($guide in (& (Join-Path $PSScriptRoot 'validate-visit-guidance.ps1') -PassThru)) {
        $guidance.Add($guide.placeId, $guide)
    }
    $budgetRows = @(& (Join-Path $PSScriptRoot 'validate-reference-budgets.ps1') -PassThru)
    . (Join-Path $PSScriptRoot 'Import-ReferenceBudgets.ps1')
}
if ($InitializeOfficial) {
    if (-not $isCanonicalCatalog) { throw '-InitializeOfficial requires the canonical TravelMate catalog.' }
    . (Join-Path $PSScriptRoot 'Initialize-OfficialSchema.ps1')
    . (Join-Path $PSScriptRoot 'Read-SampleReviews.ps1')
    . (Join-Path $PSScriptRoot 'Add-SampleReviews.ps1')
    $sampleDataset = Read-SampleReviews (Split-Path -Parent $canonicalPath)
}

function ConvertTo-NormalizedPlaceText([string]$Value) {
    # Match the API's PlaceSearchText normalization for Vietnamese catalog text.
    $text = $Value.Normalize([Text.NormalizationForm]::FormD) -replace '\p{M}', ''
    $text = ($text -creplace '[\u0110\u0111]', 'd' -replace '\s+', ' ').Trim()
    return $text.ToLowerInvariant().Normalize([Text.NormalizationForm]::FormC)
}

$required = [ordered]@{
    Id = 'nvarchar'; Name = 'nvarchar'; Description = 'nvarchar'; Category = 'nvarchar'
    RegionId = 'nvarchar'; RegionName = 'nvarchar'; CountryCode = 'nvarchar'
    Latitude = 'float'; Longitude = 'float'; SourceUrl = 'nvarchar'; VerifiedOn = 'date'
}
$images = @('ImageUrl', 'ImageSourceUrl', 'ImageCredit', 'ImageLicense')
$normalized = @('NormalizedName', 'NormalizedRegionName', 'NormalizedDescription')
$managedNames = @($required.Keys) + $images + $normalized
$guidanceColumns = [ordered]@{ SuggestedVisitTime = 120; SuggestedDuration = 80 }
# Alternate catalogs neither seed these columns on insert nor clear them on update.
if ($isCanonicalCatalog) { $managedNames += @($guidanceColumns.Keys) }
# Match raw text before SqlClient can normalize away aliases, duplicate keys or extra options.
$shape = '\AServer=localhost;Database=(?<db>TravelMateDb|(?:TMAndroid|TMWave1)_[0-9a-f]{32}|TravelMatePlacesSmoke_[0-9a-f]{32}(?:_SchemaProbe)?);Integrated Security=True;TrustServerCertificate=True;Pooling=False\z'
$match = [regex]::Match($ConnectionString, $shape)
$normalApiTarget = 'Server=localhost;Database=TravelMateDb;Integrated Security=True;TrustServerCertificate=True;MultipleActiveResultSets=true'
if ($match.Success) { $db = $match.Groups['db'].Value }
elseif ([string]::Equals($ConnectionString, $normalApiTarget, [StringComparison]::Ordinal)) { $db = 'TravelMateDb' }
else { throw 'Refusing connection: expected a canonical local TravelMate catalog or disposable SQL Server test connection.' }
if ($InitializeOfficial -and $db -cne 'TravelMateDb') { throw 'Official data initialization supports only localhost / TravelMateDb.' }
$connection = [System.Data.SqlClient.SqlConnection]::new("Server=localhost;Database=$db;Integrated Security=True;TrustServerCertificate=True;Pooling=False;Enlist=False")
$transaction = $null
$command = $null

try {
    . (Join-Path $PSScriptRoot 'Confirm-LocalSqlTarget.ps1')
    $connection.Open()
    Confirm-LocalSqlTarget $connection $db
    $transaction = if ($InitializeOfficial) { $connection.BeginTransaction([Data.IsolationLevel]::Serializable) } else { $connection.BeginTransaction() }
    $command = $connection.CreateCommand()
    $command.Transaction = $transaction
    $schema = $null
    if ($InitializeOfficial) {
        $command.CommandText = "DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=N'TravelMate.OfficialInitialData', @LockMode=N'Exclusive', @LockOwner=N'Transaction', @LockTimeout=10000; SELECT @r;"
        if ([int]$command.ExecuteScalar() -lt 0) { throw 'Another initializer is active; retry later.' }
        $schema = Initialize-OfficialSchema $transaction (Split-Path -Parent $PSScriptRoot)
    }
    $command.CommandText = @'
SELECT c.COLUMN_NAME, c.DATA_TYPE, c.IS_NULLABLE, c.CHARACTER_MAXIMUM_LENGTH,
       c.COLUMN_DEFAULT, sc.is_identity, sc.is_computed, sc.generated_always_type, sc.scale
FROM INFORMATION_SCHEMA.COLUMNS c
JOIN sys.columns sc ON sc.object_id = OBJECT_ID(N'dbo.Places', N'U') AND sc.name = c.COLUMN_NAME
WHERE c.TABLE_SCHEMA = N'dbo' AND c.TABLE_NAME = N'Places';
'@
    $columns = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
    $reader = $command.ExecuteReader()
    try {
        while ($reader.Read()) {
            $columns.Add($reader.GetString(0), @{
                Type = $reader.GetString(1)
                Nullable = $reader.GetString(2) -eq 'YES'
                Length = if ($reader.IsDBNull(3)) { 0 } else { $reader.GetInt32(3) }
                HasDefault = -not $reader.IsDBNull(4)
                Scale = $reader.GetByte(8)
                Generated = $reader.GetBoolean(5) -or $reader.GetBoolean(6) -or
                            $reader.GetByte(7) -ne 0 -or $reader.GetString(1) -in @('rowversion', 'timestamp')
            })
        }
    } finally {
        $reader.Dispose()
    }
    if ($columns.Count -eq 0) { throw 'dbo.Places is missing or inaccessible. Apply the EF migration to the target database first.' }
    if (-not $columns.ContainsKey('IsAdminManaged') -or $columns['IsAdminManaged'].Type -ne 'bit' -or
        $columns['IsAdminManaged'].Nullable -or $columns['IsAdminManaged'].Generated) {
        throw 'Cannot protect admin edits without dbo.Places.IsAdminManaged (bit NOT NULL). Apply the ProtectAdminManagedPlaces EF migration before importing.'
    }
    foreach ($name in $required.Keys) {
        if (-not $columns.ContainsKey($name) -or $columns[$name].Generated) {
            throw "dbo.Places requires writable column '$name'."
        }
    }
    if ($isCanonicalCatalog) {
        foreach ($name in $guidanceColumns.Keys) {
            if (-not $columns.ContainsKey($name) -or $columns[$name].Generated -or
                $columns[$name].Type -ne 'nvarchar' -or -not $columns[$name].Nullable -or
                $columns[$name].Length -ne $guidanceColumns[$name]) {
                throw "The default catalog requires writable dbo.Places.$name nvarchar($($guidanceColumns[$name])) NULL. Apply the current EF migrations before importing."
            }
        }
    }
    foreach ($name in $columns.Keys) {
        $meta = $columns[$name]
        if ($name -cne 'IsAdminManaged' -and $name -cnotin $managedNames -and -not ($meta.Generated -or $meta.Nullable -or $meta.HasDefault)) {
            throw "Unmapped required column '$name' in dbo.Places has no SQL default. Update the importer before retrying."
        }
    }
    if (@($images | Where-Object { $columns.ContainsKey($_) -and -not $columns[$_].Generated }).Count -ne $images.Count) {
        throw 'dbo.Places requires all four writable image columns to preserve attribution.'
    }
    $managed = @($managedNames | Where-Object { $columns.ContainsKey($_) -and -not $columns[$_].Generated })
    foreach ($name in $managed) {
        $expected = if ($name -in $required.Keys) { $required[$name] } else { 'nvarchar' }
        if ($columns[$name].Type -ne $expected) { throw "dbo.Places.$name must have SQL type $expected." }
    }

    # Prepare every row before writes so oversized parameters are never truncated.
    $rows = @(foreach ($place in $places) {
        $row = @{}
        foreach ($name in $managed) {
            switch ($name) {
                VerifiedOn { $value = [DateTime]::ParseExact($place.verifiedOn, 'yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture) }
                Latitude { $value = [double]$place.latitude }
                Longitude { $value = [double]$place.longitude }
                NormalizedName { $value = ConvertTo-NormalizedPlaceText $place.name }
                NormalizedRegionName { $value = ConvertTo-NormalizedPlaceText $place.regionName }
                NormalizedDescription { $value = ConvertTo-NormalizedPlaceText $place.description }
                SuggestedVisitTime { $value = $guidance[$place.id].suggestedVisitTime }
                SuggestedDuration { $value = $guidance[$place.id].suggestedDuration }
                default { $value = $place.$name }
            }
            $meta = $columns[$name]
            if ($null -eq $value -and -not $meta.Nullable) { throw "Place '$($place.id)' needs a nullable $name column." }
            if ($value -is [string] -and $meta.Length -gt 0 -and $value.Length -gt $meta.Length) {
                throw "Place '$($place.id)' exceeds dbo.Places.$name length $($meta.Length)."
            }
            $row[$name] = $value
        }
        $row
    })

    $columnList = ($managed | ForEach-Object { "[$_]" }) -join ', '
    $parameters = ($managed | ForEach-Object { "@$_" }) -join ', '
    $assignments = ($managed | Where-Object { $_ -ne 'Id' } | ForEach-Object { "[$_] = @$_" }) -join ', '
    $nextVersion = ''
    $insertFeatureColumn = ''
    $insertFeatureValue = ''
    if ($isCanonicalCatalog -and $columns.ContainsKey('IsHomeFeatured')) {
        # Migrations run before the first catalog import on a clean database. Match the one-time
        # migration selection for new canonical rows only; reimports never write this column.
        $insertFeatureColumn = ', IsHomeFeatured'
        $insertFeatureValue = ", CASE WHEN @CountryCode = N'VN' AND ((@Id = N'hoan_kiem' AND @RegionId = N'ha_noi') OR (@Id = N'my_khe' AND @RegionId = N'da_nang') OR (@Id = N'ben_ninh_kieu' AND @RegionId = N'can_tho')) THEN 1 ELSE 0 END"
    }
    # Visibility and Home curation belong to admins. Advance the version only for real content changes.
    if ($columns.ContainsKey('UpdatedAt') -and -not $columns['UpdatedAt'].Generated) {
        # One datetime2(7) tick is 100 ns. A coarser column could round the increment away.
        if ($columns['UpdatedAt'].Type -ne 'datetime2' -or $columns['UpdatedAt'].Scale -ne 7) {
            throw 'dbo.Places.UpdatedAt must be datetime2(7) to advance a version by one tick.'
        }
        $nextVersion = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'place-next-version.sql')).Trim()
        $assignments += ", [UpdatedAt] = $nextVersion"
    }
    # Backfill guide columns only when this transaction creates them. On the first upgrade, also
    # fill the seven known legacy image gaps, but only if the entire image bundle is still null.
    $backfillGuidance = ''
    if ($InitializeOfficial -and $schema.AddedVisitSchema) {
        $versionUpdate = if ($nextVersion) { ", [UpdatedAt] = $nextVersion" } else { '' }
        $backfillGuidance = @"
IF @adminManaged IS NOT NULL
BEGIN
    UPDATE dbo.Places SET SuggestedVisitTime = @SuggestedVisitTime, SuggestedDuration = @SuggestedDuration$versionUpdate
    WHERE Id = @Id AND CONVERT(varbinary(max), Id) = CONVERT(varbinary(max), @Id)
        AND CONVERT(varbinary(max), RegionId) = CONVERT(varbinary(max), @RegionId)
        AND SuggestedVisitTime IS NULL AND SuggestedDuration IS NULL
        AND (@SuggestedVisitTime IS NOT NULL OR @SuggestedDuration IS NOT NULL);

    UPDATE dbo.Places SET ImageUrl = @ImageUrl, ImageSourceUrl = @ImageSourceUrl,
        ImageCredit = @ImageCredit, ImageLicense = @ImageLicense$versionUpdate
    WHERE Id = @Id AND CONVERT(varbinary(max), Id) = CONVERT(varbinary(max), @Id)
        AND CONVERT(varbinary(max), RegionId) = CONVERT(varbinary(max), @RegionId)
        AND Id IN (N'banh_xeo_7_toi', N'bun_cha_dac_kim', N'cho_dem', N'cho_dem_ninh_kieu',
                   N'my_khanh', N'nem_nuong_thanh_van', N'pho_gia_truyen_bat_dan')
        AND ImageUrl IS NULL AND ImageSourceUrl IS NULL AND ImageCredit IS NULL AND ImageLicense IS NULL
        AND @ImageUrl IS NOT NULL;
END;
"@
    }
    # Compare exact text even on accent-insensitive collations; EXCEPT also handles NULLs.
    $compare = @($managed | Where-Object { $_ -ne 'Id' })
    $left = ($compare | ForEach-Object { if ($columns[$_].Type -eq 'nvarchar') { "CONVERT(varbinary(max), [$_])" } else { "[$_]" } }) -join ', '
    $right = ($compare | ForEach-Object { if ($columns[$_].Type -eq 'nvarchar') { "CONVERT(varbinary(max), @$_)" } else { "@$_" } }) -join ', '
    $command.CommandText = @"
SET NOCOUNT ON;
DECLARE @adminManaged bit, @now datetime2(7) = SYSUTCDATETIME();
SELECT @adminManaged = IsAdminManaged FROM dbo.Places WITH (UPDLOCK, HOLDLOCK) WHERE Id = @Id;
$backfillGuidance
IF @adminManaged IS NULL -- no row; IsAdminManaged is NOT NULL
BEGIN
    INSERT INTO dbo.Places ($columnList, IsAdminManaged$insertFeatureColumn) VALUES ($parameters, 0$insertFeatureValue);
    SELECT 1;
END
ELSE IF @adminManaged = 1
    SELECT 3;
ELSE IF @insertOnly = 1
    SELECT 0;
ELSE
BEGIN
    UPDATE dbo.Places SET $assignments WHERE Id = @Id AND IsAdminManaged = 0
        AND EXISTS (SELECT $left EXCEPT SELECT $right);
    SELECT CASE WHEN @@ROWCOUNT = 0 THEN 0 ELSE 2 END;
END;
"@
    foreach ($name in $managed) {
        switch ($columns[$name].Type) {
            nvarchar { $null = $command.Parameters.Add("@$name", [Data.SqlDbType]::NVarChar, $columns[$name].Length) }
            float { $null = $command.Parameters.Add("@$name", [Data.SqlDbType]::Float) }
            date { $null = $command.Parameters.Add("@$name", [Data.SqlDbType]::Date) }
        }
    }
    $command.Parameters.Add('@insertOnly', [Data.SqlDbType]::Bit).Value = $InitializeOfficial.IsPresent
    $counts = @(0, 0, 0, 0) # unchanged, inserted, updated, skipped admin-managed
    foreach ($row in ($rows | Sort-Object { $_.Id })) {
        foreach ($name in $managed) {
            $command.Parameters["@$name"].Value = if ($null -eq $row[$name]) { [DBNull]::Value } else { $row[$name] }
        }
        $counts[[int]$command.ExecuteScalar()]++
    }

    $newBudgetTable = $InitializeOfficial -and $schema.AddedBudgetSchema
    $budgetsInserted = if ($isCanonicalCatalog) { Add-MissingReferenceBudgets $transaction $budgetRows -NewBudgetTable:$newBudgetTable } else { 0 }
    $samples = if ($InitializeOfficial) { Add-SampleReviews $transaction $sampleDataset } else { $null }
    if ($DryRun) { $transaction.Rollback() } else { $transaction.Commit() }
    $result = [pscustomobject]@{
        Inserted = $counts[1]; Updated = $counts[2]; Unchanged = $counts[0]; SkippedAdminManaged = $counts[3]
        ReferenceBudgetsInserted = $budgetsInserted; Pruned = 0; DryRun = $DryRun.IsPresent
    }
    if ($InitializeOfficial) {
        $result | Add-Member -NotePropertyMembers @{
            MigrationsApplied = $schema.MigrationsApplied
            SampleAuthorsInserted = $samples.AuthorsInserted
            SampleReviewsInserted = $samples.ReviewsInserted
            SampleReviewsAlreadyApplied = $samples.AlreadyApplied
        }
    }
    $mode = if ($DryRun) { 'Rolled back dry run' } else { 'Imported catalog' }
    Write-Host "$mode (localhost / $db): $($result.Inserted) inserted, $($result.Updated) updated, $($result.Unchanged) unchanged, $($result.SkippedAdminManaged) admin-managed skipped, $($result.ReferenceBudgetsInserted) reference budgets added."
    $result
} catch {
    if ($null -ne $transaction -and $null -ne $transaction.Connection) {
        try { $transaction.Rollback() } catch { }
    }
    # Provider messages can expose Windows login names, local paths or stored values.
    $cause = $_.Exception
    while ($null -ne $cause -and $cause -isnot [Data.SqlClient.SqlException]) { $cause = $cause.InnerException }
    if ($null -ne $cause) { throw "Catalog import failed (SQL Server error $($cause.Number)). Check the local SQL connection, schema and catalog before retrying." }
    throw
} finally {
    if ($null -ne $command) { $command.Dispose() }
    if ($null -ne $transaction) { $transaction.Dispose() }
    $connection.Dispose()
}
