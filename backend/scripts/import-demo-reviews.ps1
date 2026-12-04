#requires -Version 5.1
<# Insert missing SQL-only demo authors and place reviews into an already migrated, catalog-seeded local SQL Server demo database. #>
[CmdletBinding(PositionalBinding=$false)]
param([Parameter(Mandatory)][ValidateNotNullOrEmpty()][string]$ConnectionString)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Data

# Accept a narrow grammar, not arbitrary SqlClient options. Parsing a builder first loses duplicate
# and aliased keys (including overridden credentials). Never open/log the supplied connection string.
$shape = '\AServer=localhost;Database=(?<db>TravelMateDemoDb|TMDemo_[0-9a-f]{32});Integrated Security=True;TrustServerCertificate=True;Pooling=False\z'
$m = [regex]::Match($ConnectionString, $shape)
if (-not $m.Success) {
    throw 'Refusing connection: use the exact local SQL Server demo connection documented in catalog/demo/README.md.'
}
$db = $m.Groups['db'].Value
$target = [Data.SqlClient.SqlConnectionStringBuilder]::new()
$target['Data Source'] = 'localhost'
$target['Initial Catalog'] = $db
$target['Integrated Security'] = $true
$target['TrustServerCertificate'] = $true
$target['Pooling'] = $false
$target['Enlist'] = $false

$catalogDir = Join-Path (Split-Path -Parent $PSScriptRoot) 'catalog'
. (Join-Path $PSScriptRoot 'Read-DemoReviewFixture.ps1')
$dataset = Read-DemoReviewFixture $catalogDir
$fixture = $dataset.Fixture
$regions = $dataset.Regions

$connection = [Data.SqlClient.SqlConnection]::new($target.ConnectionString)
$tx = $null
$cmd = $null
try {
    $connection.Open()
    . (Join-Path $PSScriptRoot 'Confirm-LocalSqlTarget.ps1')
    Confirm-LocalSqlTarget $connection $db
    $cmd = $connection.CreateCommand()
    $tx = $connection.BeginTransaction([Data.IsolationLevel]::Serializable)
    $cmd.Transaction = $tx
    $cmd.CommandText = @'
SELECT COUNT(*) FROM sys.foreign_keys fk
JOIN sys.foreign_key_columns col ON col.constraint_object_id = fk.object_id
WHERE fk.parent_object_id = OBJECT_ID(N'dbo.PlaceReviews', N'U') AND fk.is_disabled = 0 AND fk.is_not_trusted = 0
AND ((COL_NAME(col.parent_object_id, col.parent_column_id) = N'OwnerUid' AND col.referenced_object_id = OBJECT_ID(N'dbo.Users', N'U') AND COL_NAME(col.referenced_object_id, col.referenced_column_id) = N'Uid')
  OR (COL_NAME(col.parent_object_id, col.parent_column_id) = N'PlaceId' AND col.referenced_object_id = OBJECT_ID(N'dbo.Places', N'U') AND COL_NAME(col.referenced_object_id, col.referenced_column_id) = N'Id'));
'@
    if ($cmd.ExecuteScalar() -ne 2) { throw 'Expected both trusted PlaceReviews foreign keys. Apply the EF migrations first.' }

    $null = $cmd.Parameters.Add('@place', [Data.SqlDbType]::NVarChar, 120)
    $null = $cmd.Parameters.Add('@region', [Data.SqlDbType]::NVarChar, 100)
    $cmd.CommandText = @'
SELECT COUNT(*) FROM dbo.Places WHERE Id = @place
AND CONVERT(varbinary(max),Id) = CONVERT(varbinary(max),@place)
AND CONVERT(varbinary(max),RegionId) = CONVERT(varbinary(max),@region);
'@
    foreach ($group in $fixture.places) {
        $cmd.Parameters['@place'].Value = $group.placeId
        $cmd.Parameters['@region'].Value = $regions[$group.placeId]
        if ($cmd.ExecuteScalar() -ne 1) { throw "Missing required demo venue '$($group.placeId)' in its catalog region. Import the default catalog first." }
    }

    $null = $cmd.Parameters.Add('@uid', [Data.SqlDbType]::NVarChar, 128)
    $null = $cmd.Parameters.Add('@email', [Data.SqlDbType]::NVarChar, 256)
    $null = $cmd.Parameters.Add('@name', [Data.SqlDbType]::NVarChar, 150)
    $null = $cmd.Parameters.Add('@legacyName', [Data.SqlDbType]::NVarChar, 150)
    $legacyNames = @{
        'tm-demo-review-phuong-thao' = 'Ph??ng Th?o'
        'tm-demo-review-quang-hai'   = 'Quang H?i'
        'tm-demo-review-yen-chi'     = 'Y?n Chi'
        'tm-demo-review-duc-an'      = '??c An'
    }
    # Check ownership before considering the one legacy-name repair. The update lock is held
    # until commit. An exact name is not proof of ownership; never adopt an elevated account.
    $cmd.CommandText = @'
DECLARE @created datetime2 = '2025-01-01T00:00:00.0000167';
IF EXISTS (SELECT 1 FROM dbo.Users WITH (UPDLOCK) WHERE Email = @email AND CONVERT(varbinary(max),Uid) <> CONVERT(varbinary(max),@uid))
    THROW 51001, 'Reserved demo email collision. No changes committed.', 1;
IF EXISTS (SELECT 1 FROM dbo.Users WITH (UPDLOCK) WHERE Uid = @uid)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM dbo.Users WHERE Uid = @uid
        AND CONVERT(varbinary(max),Uid) = CONVERT(varbinary(max),@uid)
        AND CONVERT(varbinary(max),Email) = CONVERT(varbinary(max),@email)
        AND CONVERT(varbinary(max),Role) = CONVERT(varbinary(max),N'user') AND CreatedAt = @created)
        THROW 51002, 'Reserved demo UID collision. No changes committed.', 1;

    -- The check above established exact UID, email, role and CreatedAt for this locked row.
    -- BIN2 plus byte length excludes lookalikes and SQL Server's trailing-space padding.
    IF @legacyName IS NOT NULL
    BEGIN
        UPDATE dbo.Users SET Name = @name
        WHERE Uid = @uid
          AND Name COLLATE Latin1_General_100_BIN2 = @legacyName
          AND DATALENGTH(Name) = DATALENGTH(@legacyName)
          AND UpdatedAt = @created AND IsLocked = 0 AND DeletedAt IS NULL
          AND Location IS NULL AND AvatarUrl IS NULL;
        IF @@ROWCOUNT = 1
        BEGIN
            SELECT 2;
            RETURN;
        END;
    END;
    SELECT 0;
END
ELSE
BEGIN
    INSERT dbo.Users (Uid, Email, Name, Role, CreatedAt, UpdatedAt, IsLocked)
    VALUES (@uid, @email, @name, N'user', @created, @created, 0);
    SELECT 1;
END;
'@
    $authorsInserted = 0
    $authorsRepaired = 0
    foreach ($author in $fixture.authors) {
        $cmd.Parameters['@uid'].Value = $author.uid
        $cmd.Parameters['@email'].Value = $author.email
        $cmd.Parameters['@name'].Value = $author.name
        $cmd.Parameters['@legacyName'].Value = if ($legacyNames.ContainsKey($author.uid)) { $legacyNames[$author.uid] } else { [DBNull]::Value }
        switch ([int]$cmd.ExecuteScalar()) {
            1 { $authorsInserted++ }
            2 { $authorsRepaired++ }
        }
    }

    $null = $cmd.Parameters.Add('@stars', [Data.SqlDbType]::Int)
    $null = $cmd.Parameters.Add('@body', [Data.SqlDbType]::NVarChar, 2000)
    $null = $cmd.Parameters.Add('@date', [Data.SqlDbType]::DateTime2)
    $cmd.CommandText = @'
INSERT dbo.PlaceReviews (PlaceId, OwnerUid, Stars, [Text], UpdatedAt)
SELECT @place, @uid, @stars, @body, @date
WHERE NOT EXISTS (SELECT 1 FROM dbo.PlaceReviews WITH (UPDLOCK) WHERE PlaceId = @place AND OwnerUid = @uid);
SELECT @@ROWCOUNT;
'@
    $reviewsInserted = 0
    $reviewsCount = 0
    foreach ($group in $fixture.places) {
        $cmd.Parameters['@place'].Value = $group.placeId
        foreach ($row in $group.reviews) {
            $cmd.Parameters['@uid'].Value = $row.authorUid
            $cmd.Parameters['@stars'].Value = $row.stars
            $cmd.Parameters['@body'].Value = $row.text
            $cmd.Parameters['@date'].Value = [DateTime]::ParseExact($row.date, 'yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture)
            $reviewsInserted += [int]$cmd.ExecuteScalar()
            $reviewsCount++
        }
    }
    $tx.Commit()
    [pscustomobject]@{
        AuthorsInserted = $authorsInserted; AuthorsRepaired = $authorsRepaired
        AuthorsPreserved = $fixture.authors.Count - $authorsInserted - $authorsRepaired
        ReviewsInserted = $reviewsInserted; ReviewsPreserved = $reviewsCount - $reviewsInserted
    }
} catch {
    if ($null -ne $tx -and $null -ne $tx.Connection) { try { $tx.Rollback() } catch { } }
    # Provider text can contain local account names or stored values. Surface only a safe diagnostic.
    $cause = $_.Exception
    while ($null -ne $cause -and $cause -isnot [Data.SqlClient.SqlException]) { $cause = $cause.InnerException }
    if ($null -ne $cause) {
        switch ($cause.Number) {
            51001 { throw 'Reserved demo email collision. No changes committed.' }
            51002 { throw 'Reserved demo UID collision. No changes committed.' }
            default { throw "Demo review import failed (SQL Server error $($cause.Number)). Check the local SQL Server connection and migrations before retrying." }
        }
    }
    throw
} finally {
    if ($cmd) { $cmd.Dispose() }
    if ($tx) { $tx.Dispose() }
    $connection.Dispose()
}
