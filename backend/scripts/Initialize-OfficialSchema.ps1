#requires -Version 5.1
# Internal: the caller confirms the local SQL target and holds the transaction-owned app lock.
# Only the caller may commit, roll back, or dispose the transaction.

function Read-OfficialMigrationBatches([string]$Sql, [string[]]$Pending, [string]$ProductVersion) {
    # The pinned EF SQL Server generator emits plain GO lines, not SQLCMD directives or repeat counts.
    $batches = @([regex]::Split($Sql, '(?im)^[ \t]*GO[ \t]*\r?$') | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
    if ($Sql -match '(?im)^[ \t]*(?::|!!|USE\b|BEGIN\s+(?:DISTRIBUTED\s+)?TRAN|COMMIT\b|ROLLBACK\b)' -or
        ($batches -match '(?im)^[ \t]*GO\b')) {
        throw 'Unexpected batch directive or transaction control in the EF migration script.'
    }

    $historyPattern = "INSERT INTO \[__EFMigrationsHistory\] \(\[MigrationId\], \[ProductVersion\]\)\s+VALUES \(N'([^']+)', N'([^']+)'\);"
    $entries = [regex]::Matches($Sql, $historyPattern)
    if ($entries.Count -ne $Pending.Count) { throw 'The generated EF script does not record the expected migrations.' }
    for ($i = 0; $i -lt $Pending.Count; $i++) {
        if (-not [string]::Equals($entries[$i].Groups[1].Value, $Pending[$i], [StringComparison]::Ordinal) -or
            -not [string]::Equals($entries[$i].Groups[2].Value, $ProductVersion, [StringComparison]::Ordinal)) {
            throw 'The generated EF script does not match the expected migration IDs and EF version.'
        }
    }
    return $batches
}

function New-OfficialMigrationSql([string]$BackendDir, [string]$From, [string]$To) {
    $dotnet = (Get-Command dotnet -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
    $sqlPath = Join-Path ([IO.Path]::GetTempPath()) ('TravelMate-schema-' + [guid]::NewGuid().ToString('N') + '.sql')
    $originalConnection = $env:ConnectionStrings__TravelMate
    Push-Location -LiteralPath $BackendDir -ErrorAction Stop
    try {
        # Design-time host configuration only. Do not give the tool the live connection or use database update.
        $env:ConnectionStrings__TravelMate = 'Server=tcp:127.0.0.1,1;Database=TravelMateDesignTimeOnly;Integrated Security=True;Connect Timeout=1;TrustServerCertificate=True'
        $toolOutput = & {
            # Windows PowerShell 5.1 wraps redirected native stderr as ErrorRecords. Check the exit code instead.
            $ErrorActionPreference = 'Continue'
            & $dotnet tool run dotnet-ef migrations script $From $To --no-transactions --project src/TravelMate.Api --output $sqlPath 2>&1
        }
        if ($LASTEXITCODE -ne 0 -or -not [IO.File]::Exists($sqlPath)) {
            throw "Could not generate the local EF migration script (exit $LASTEXITCODE).`n$($toolOutput -join "`n")"
        }
        return [IO.File]::ReadAllText($sqlPath, [Text.UTF8Encoding]::new($false, $true))
    } finally {
        $env:ConnectionStrings__TravelMate = $originalConnection
        Remove-Item -LiteralPath $sqlPath -Force -ErrorAction SilentlyContinue
        Pop-Location
    }
}

function Get-OfficialSchemaState([Data.SqlClient.SqlCommand]$Command, [string[]]$Local, [string]$ProductVersion) {
    $Command.CommandText = @'
IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'VIEW DEFINITION'), 0) <> 1
    THROW 51000, 'Cannot verify the official schema without database-wide metadata visibility.', 1;
IF CONVERT(varbinary(256), SCHEMA_NAME()) <> CONVERT(varbinary(256), N'dbo')
    THROW 51000, 'The official schema initializer requires dbo as the effective default schema.', 1;
-- SSMS can install these stock objects independently of application migrations.
DECLARE @diagramObjects TABLE (object_id int PRIMARY KEY);
INSERT @diagramObjects (object_id)
SELECT o.object_id FROM sys.objects AS o
JOIN sys.schemas AS s ON s.schema_id = o.schema_id
JOIN (VALUES (N'U', N'sysdiagrams'), (N'FN', N'fn_diagramobjects'),
    (N'P', N'sp_alterdiagram'), (N'P', N'sp_creatediagram'), (N'P', N'sp_dropdiagram'),
    (N'P', N'sp_helpdiagramdefinition'), (N'P', N'sp_helpdiagrams'),
    (N'P', N'sp_renamediagram'), (N'P', N'sp_upgraddiagrams')) AS stock(type, name)
  ON o.type = stock.type AND CONVERT(varbinary(256), o.name) = CONVERT(varbinary(256), stock.name)
WHERE CONVERT(varbinary(256), s.name) = CONVERT(varbinary(256), N'dbo');
IF EXISTS (SELECT 1 FROM sys.objects WHERE is_ms_shipped = 0
           AND type NOT IN (N'U', N'C', N'D', N'F', N'PK', N'UQ', N'IT')
           AND object_id NOT IN (SELECT object_id FROM @diagramObjects))
   OR EXISTS (SELECT 1 FROM sys.triggers WHERE is_ms_shipped = 0)
    THROW 51000, 'Unrecognized user objects or triggers in the official database.', 1;

SELECT s.name, t.name, c.name,
       TYPE_NAME(c.user_type_id) + CASE WHEN c.system_type_id = TYPE_ID(N'nvarchar')
           THEN CASE WHEN c.max_length = -1 THEN N'(max)' ELSE CONCAT(N'(', c.max_length / 2, N')') END
           WHEN c.system_type_id = TYPE_ID(N'datetime2') THEN CONCAT(N'(', c.scale, N')') ELSE N'' END
           + CASE WHEN c.is_nullable = 1 THEN N'?' ELSE N'' END,
       CONVERT(bit, CASE WHEN c.is_identity = 1 OR c.is_computed = 1 OR c.generated_always_type <> 0 THEN 1 ELSE 0 END)
FROM sys.tables AS t
JOIN sys.schemas AS s ON s.schema_id = t.schema_id
JOIN sys.columns AS c ON c.object_id = t.object_id
WHERE t.is_ms_shipped = 0
  AND t.object_id NOT IN (SELECT object_id FROM @diagramObjects);
'@
    $columns = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    $reader = $Command.ExecuteReader()
    try {
        while ($reader.Read()) {
            if (-not [string]::Equals($reader.GetString(0), 'dbo', [StringComparison]::Ordinal) -or $reader.GetBoolean(4)) {
                throw 'Unrecognized schema or generated column in the official database.'
            }
            $columns.Add(($reader.GetString(1) + '.' + $reader.GetString(2)), $reader.GetString(3))
        }
    } finally { $reader.Dispose() }

    $applied = [Collections.Generic.List[string]]::new()
    if ($columns.ContainsKey('__EFMigrationsHistory.MigrationId') -or $columns.ContainsKey('__EFMigrationsHistory.ProductVersion')) {
        if (-not $columns.ContainsKey('__EFMigrationsHistory.MigrationId') -or $columns['__EFMigrationsHistory.MigrationId'] -cne 'nvarchar(150)' -or
            -not $columns.ContainsKey('__EFMigrationsHistory.ProductVersion') -or $columns['__EFMigrationsHistory.ProductVersion'] -cne 'nvarchar(32)') {
            throw 'Unrecognized dbo.__EFMigrationsHistory schema.'
        }
        $Command.CommandText = 'SELECT [MigrationId], [ProductVersion] FROM dbo.[__EFMigrationsHistory] WITH (UPDLOCK, HOLDLOCK) ORDER BY [MigrationId] COLLATE Latin1_General_100_BIN2;'
        $reader = $Command.ExecuteReader()
        try {
            while ($reader.Read()) {
                if ($applied.Count -ge $Local.Count -or
                    -not [string]::Equals($reader.GetString(0), $Local[$applied.Count], [StringComparison]::Ordinal) -or
                    -not [string]::Equals($reader.GetString(1), $ProductVersion, [StringComparison]::Ordinal)) {
                    throw 'The database EF migration history is not an exact prefix of the supported local migration list and version.'
                }
                $applied.Add($reader.GetString(0))
            }
        } finally { $reader.Dispose() }
    }
    return [pscustomobject]@{ Applied = $applied.ToArray(); Columns = $columns }
}

function Assert-OfficialSchemaShape($State, [Collections.Specialized.OrderedDictionary]$Schema) {
    $expected = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    if ($State.Applied.Count -eq 0) {
        if ($State.Columns.Count -ne 0) { throw 'Refusing to initialize a database with user tables but no applied TravelMate migrations.' }
        return
    }
    $expected.Add('__EFMigrationsHistory.MigrationId', 'nvarchar(150)')
    $expected.Add('__EFMigrationsHistory.ProductVersion', 'nvarchar(32)')
    foreach ($id in $State.Applied) {
        foreach ($table in $Schema[$id].Keys) {
            foreach ($column in ($Schema[$id][$table] -split ' ')) {
                $name, $type = $column.Split(':')
                $expected.Add("$table.$name", $type)
            }
        }
    }
    foreach ($column in $expected.Keys) {
        if (-not $State.Columns.ContainsKey($column) -or
            -not [string]::Equals($State.Columns[$column], $expected[$column], [StringComparison]::Ordinal)) {
            throw "The official database does not match its EF history: dbo.$column is missing or has an unexpected shape."
        }
    }
    if ($State.Columns.Count -ne $expected.Count) { throw 'The official database contains tables or columns not expected for its EF history.' }
}

function Initialize-OfficialSchema([Data.SqlClient.SqlTransaction]$Transaction, [string]$BackendDir) {
    if ($null -eq $Transaction -or $null -eq $Transaction.Connection) { throw 'An active SQL transaction is required.' }

    # Safety fingerprint of the reviewed release. Each entry lists the columns introduced by that migration.
    # Extend this map and review the generated script before allowing a new local migration to run here.
    $productVersion = '10.0.15'
    $budgetMigration = '20261203040008_CatalogCategoriesModerationAndBudgets'
    $visitMigration = '20261203144816_AddPlaceVisitSuggestions'
    $schema = [ordered]@{
        '20261128115745_InitialCreate' = @{
            Users = 'Uid:nvarchar(128) Email:nvarchar(256) Name:nvarchar(150) Role:nvarchar(32) IsLocked:bit AvatarUrl:nvarchar(500)? CreatedAt:datetime2(7) UpdatedAt:datetime2(7)'
            Trips = 'Id:uniqueidentifier OwnerUid:nvarchar(128) Name:nvarchar(200) DestinationId:nvarchar(100) DestinationName:nvarchar(200) StartDate:nvarchar(20) EndDate:nvarchar(20) EndedOn:nvarchar(20)? CoverImageUrl:nvarchar(500)? Budget:bigint People:int TravelType:nvarchar(80) InterestsJson:nvarchar(max) Pace:nvarchar(60) CreatedAt:datetime2(7) UpdatedAt:datetime2(7)'
            TripExpenses = 'Id:uniqueidentifier TripId:uniqueidentifier Position:int Title:nvarchar(200) Amount:bigint Date:nvarchar(20) StopId:uniqueidentifier? Note:nvarchar(1000)'
            TripStops = 'Id:uniqueidentifier TripId:uniqueidentifier Position:int Title:nvarchar(200) Category:nvarchar(80) ImageName:nvarchar(120)? ImageUrl:nvarchar(500)? Cost:bigint Day:int Time:nvarchar(20) Description:nvarchar(2000) PlaceId:nvarchar(120)?'
        }
        '20261129062817_AddUserLocationAndClearGoogleAvatars' = @{ Users = 'Location:nvarchar(200)?' }
        '20261129140815_AddPlacesCatalog' = @{
            Places = 'Id:nvarchar(120) Name:nvarchar(200) Description:nvarchar(4000) Category:nvarchar(64) RegionId:nvarchar(100) RegionName:nvarchar(200) CountryCode:nvarchar(8) Latitude:float Longitude:float SourceUrl:nvarchar(500) VerifiedOn:date ImageUrl:nvarchar(500)? ImageSourceUrl:nvarchar(500)? ImageCredit:nvarchar(300)? ImageLicense:nvarchar(200)? NormalizedName:nvarchar(200) NormalizedRegionName:nvarchar(200) NormalizedDescription:nvarchar(4000)'
        }
        '20261130041957_AddTripStopCoordinates' = @{ TripStops = 'Latitude:float? Longitude:float?' }
        '20261130132139_AddPlaceVisibilityAndConcurrency' = @{ Places = 'IsHidden:bit UpdatedAt:datetime2(7)' }
        '20261130140209_ProtectAdminManagedPlaces' = @{ Places = 'IsAdminManaged:bit' }
        '20261201053840_AddUserSoftDeletion' = @{ Users = 'DeletedAt:datetime2(7)?' }
        '20261201143125_AddPlaceReviews' = @{ PlaceReviews = 'PlaceId:nvarchar(120) OwnerUid:nvarchar(128) Stars:int Text:nvarchar(2000) UpdatedAt:datetime2(7)' }
        $budgetMigration = @{
            PlaceReviews = 'ModerationRevision:uniqueidentifier? ReportReason:nvarchar(500)? Status:int'
            PlaceCategories = 'Code:nvarchar(64) Name:nvarchar(80) NormalizedName:nvarchar(100) Description:nvarchar(500) Icon:nvarchar(16) IsHidden:bit Version:uniqueidentifier'
            PlaceReferenceBudgets = 'PlaceId:nvarchar(120) MinVndPerPerson:int? MaxVndPerPerson:int? Includes:nvarchar(360)?'
        }
        '20261203041447_AddHomeFeaturedPlaces' = @{ Places = 'IsHomeFeatured:bit' }
        $visitMigration = @{ Places = 'SuggestedDuration:nvarchar(80)? SuggestedVisitTime:nvarchar(120)?' }
    }

    $migrationDir = Join-Path $BackendDir 'src/TravelMate.Api/Data/Migrations'
    $sourceFiles = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($file in (Get-ChildItem -LiteralPath $migrationDir -File -Filter '*.cs' -ErrorAction Stop)) {
        $null = $sourceFiles.Add($file.Name)
    }
    $local = [string[]]@($sourceFiles | Where-Object { $_ -cmatch '\A[0-9]{14}_[A-Za-z0-9_]+\.cs\z' } | ForEach-Object { [IO.Path]::GetFileNameWithoutExtension($_) })
    [Array]::Sort($local, [StringComparer]::Ordinal)
    if ($local.Count -ne $schema.Count -or $sourceFiles.Count -ne (2 * $local.Count + 1) -or
        -not $sourceFiles.Contains('TravelMateDbContextModelSnapshot.cs')) {
        throw 'The local migration source set does not match the reviewed official schema version.'
    }
    $reviewedIds = @($schema.Keys)
    for ($i = 0; $i -lt $local.Count; $i++) {
        if (-not [string]::Equals($local[$i], $reviewedIds[$i], [StringComparison]::Ordinal) -or
            -not $sourceFiles.Contains($local[$i] + '.Designer.cs')) {
            throw 'The local migration source set does not match the reviewed official schema version.'
        }
    }

    $command = $Transaction.Connection.CreateCommand()
    try {
        $command.Transaction = $Transaction
        $command.CommandTimeout = 120
        $before = Get-OfficialSchemaState $command $local $productVersion
        Assert-OfficialSchemaShape $before $schema
        $pending = @($local | Select-Object -Skip $before.Applied.Count)
        if ($pending.Count -gt 0) {
            $from = if ($before.Applied.Count -eq 0) { '0' } else { $before.Applied[-1] }
            $sql = New-OfficialMigrationSql $BackendDir $from $local[-1]
            $batches = @(Read-OfficialMigrationBatches $sql $pending $productVersion)
            for ($i = 0; $i -lt $batches.Count; $i++) {
                $command.CommandText = $batches[$i]
                try { $null = $command.ExecuteNonQuery() }
                catch { throw [InvalidOperationException]::new("Official EF migration batch $($i + 1) of $($batches.Count) failed.", $_.Exception) }
            }
            $after = Get-OfficialSchemaState $command $local $productVersion
            if ($after.Applied.Count -ne $local.Count) { throw 'The EF script did not advance the official schema to the expected migration.' }
            Assert-OfficialSchemaShape $after $schema
        }
        return [pscustomobject]@{
            MigrationsApplied = $pending.Count
            AddedVisitSchema = $pending -ccontains $visitMigration
            AddedBudgetSchema = $pending -ccontains $budgetMigration
        }
    } finally { $command.Dispose() }
}
