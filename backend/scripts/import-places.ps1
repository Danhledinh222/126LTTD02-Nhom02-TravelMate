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
    [switch]$DryRun
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ($PruneMissing) {
    throw '-PruneMissing is disabled: dbo.Places has no immutable catalog origin. Remove -PruneMissing and rerun; review retired places individually in the admin UI.'
}
Add-Type -AssemblyName System.Data

if ([string]::IsNullOrWhiteSpace($ConnectionString)) {
    $ConnectionString = 'Server=(localdb)\MSSQLLocalDB;Database=TravelMateDb;Integrated Security=True;TrustServerCertificate=True'
}
$places = @(& (Join-Path $PSScriptRoot 'validate-catalog.ps1') -CatalogPath $CatalogPath -PassThru)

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
$target = [System.Data.SqlClient.SqlConnectionStringBuilder]::new($ConnectionString)
if ([string]::IsNullOrWhiteSpace($target.InitialCatalog)) { throw 'Specify a target database in the connection string.' }
$target.Pooling = $false
$connection = [System.Data.SqlClient.SqlConnection]::new($target.ConnectionString)
$transaction = $null
$command = $null

try {
    $connection.Open()
    $transaction = $connection.BeginTransaction()
    $command = $connection.CreateCommand()
    $command.Transaction = $transaction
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
    # Visibility belongs to admins, not the catalog. Advance the version only for real content changes.
    if ($columns.ContainsKey('UpdatedAt') -and -not $columns['UpdatedAt'].Generated) {
        # One datetime2(7) tick is 100 ns. A coarser column could round the increment away.
        if ($columns['UpdatedAt'].Type -ne 'datetime2' -or $columns['UpdatedAt'].Scale -ne 7) {
            throw 'dbo.Places.UpdatedAt must be datetime2(7) to advance a version by one tick.'
        }
        $nextVersion = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'place-next-version.sql')).Trim()
        $assignments += ", [UpdatedAt] = $nextVersion"
    }
    # Compare exact text even on accent-insensitive collations; EXCEPT also handles NULLs.
    $compare = @($managed | Where-Object { $_ -ne 'Id' })
    $left = ($compare | ForEach-Object { if ($columns[$_].Type -eq 'nvarchar') { "CONVERT(varbinary(max), [$_])" } else { "[$_]" } }) -join ', '
    $right = ($compare | ForEach-Object { if ($columns[$_].Type -eq 'nvarchar') { "CONVERT(varbinary(max), @$_)" } else { "@$_" } }) -join ', '
    $command.CommandText = @"
SET NOCOUNT ON;
DECLARE @adminManaged bit;
SELECT @adminManaged = IsAdminManaged FROM dbo.Places WITH (UPDLOCK, HOLDLOCK) WHERE Id = @Id;
IF @adminManaged IS NULL -- no row; IsAdminManaged is NOT NULL
BEGIN
    INSERT INTO dbo.Places ($columnList, IsAdminManaged) VALUES ($parameters, 0);
    SELECT 1;
END
ELSE IF @adminManaged = 1
    SELECT 3;
ELSE
BEGIN
    DECLARE @now datetime2(7) = SYSUTCDATETIME();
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
    $counts = @(0, 0, 0, 0) # unchanged, inserted, updated, skipped admin-managed
    foreach ($row in ($rows | Sort-Object { $_.Id })) {
        foreach ($name in $managed) {
            $command.Parameters["@$name"].Value = if ($null -eq $row[$name]) { [DBNull]::Value } else { $row[$name] }
        }
        $counts[[int]$command.ExecuteScalar()]++
    }

    if ($DryRun) { $transaction.Rollback() } else { $transaction.Commit() }
    $result = [pscustomobject]@{
        Inserted = $counts[1]; Updated = $counts[2]; Unchanged = $counts[0]; SkippedAdminManaged = $counts[3]
        Pruned = 0; DryRun = $DryRun.IsPresent
    }
    $mode = if ($DryRun) { 'Rolled back dry run' } else { 'Imported catalog' }
    Write-Host "$mode ($($target.DataSource) / $($target.InitialCatalog)): $($result.Inserted) inserted, $($result.Updated) updated, $($result.Unchanged) unchanged, $($result.SkippedAdminManaged) admin-managed skipped."
    $result
} catch {
    if ($null -ne $transaction -and $null -ne $transaction.Connection) {
        try { $transaction.Rollback() } catch { }
    }
    throw
} finally {
    if ($null -ne $command) { $command.Dispose() }
    if ($null -ne $transaction) { $transaction.Dispose() }
    $connection.Dispose()
}
