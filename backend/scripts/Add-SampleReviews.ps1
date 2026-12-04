#requires -Version 5.1
# Internal to official initialization: caller validates the catalog, confirms the local SQL session,
# owns the exclusive application lock, and commits or rolls back ALL initialization work together.
function Add-SampleReviews([System.Data.SqlClient.SqlTransaction]$Transaction, $Dataset) {
    Set-StrictMode -Version Latest
    $ErrorActionPreference = 'Stop'
    if ($null -eq $Transaction -or $null -eq $Transaction.Connection) { throw 'An active official initialization transaction is required.' }
    $cmd = $Transaction.Connection.CreateCommand()
    try {
        $cmd.Transaction = $Transaction
        # Use the same server-side target predicate as Confirm-LocalSqlTarget. Never open another connection.
        $cmd.CommandText = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'confirm-local-sql-target.sql'))
        $cmd.Parameters.Add('@database', [Data.SqlDbType]::NVarChar, 128).Value = 'TravelMateDb'
        $cmd.Parameters.Add('@machine', [Data.SqlDbType]::NVarChar, 128).Value = [Environment]::MachineName
        if ($cmd.ExecuteScalar() -ne 1) { throw 'Refusing sample review initialization outside the verified local TravelMateDb session.' }
        $cmd.Parameters.Clear()
        $cmd.CommandText = "SELECT APPLOCK_MODE(N'public', N'TravelMate.OfficialInitialData', N'Transaction');"
        if ($cmd.ExecuteScalar() -cne 'Exclusive') { throw 'The official initialization transaction lock is required.' }

        $cmd.Parameters.Add('@marker', [Data.SqlDbType]::NVarChar, 128).Value = 'TravelMate.SampleReviews'
        $cmd.CommandText = @'
SELECT CASE WHEN SQL_VARIANT_PROPERTY(value, 'BaseType') = N'int' AND TRY_CONVERT(int, value) = 1 THEN 1 ELSE -1 END
FROM sys.extended_properties
WHERE class = 1 AND major_id = OBJECT_ID(N'dbo.PlaceReviews', N'U') AND minor_id = 0 AND name = @marker;
'@
        $version = $cmd.ExecuteScalar()
        if ($null -ne $version) {
            if ($version -ne 1) { throw 'Unrecognized sample review marker on dbo.PlaceReviews; refusing to reseed.' }
            return [pscustomobject]@{ AuthorsInserted = 0; ReviewsInserted = 0; AlreadyApplied = $true }
        }

        # Revalidate the actual object supplied to the writer before binding any values, even when dot-sourced.
        $fixture = $Dataset.Fixture
        Assert-SampleReviewDataset $fixture $Dataset.Catalog
        $id = $cmd.Parameters.Add('@place', [Data.SqlDbType]::NVarChar, 120)
        $region = $cmd.Parameters.Add('@region', [Data.SqlDbType]::NVarChar, 100)
        $cmd.CommandText = @'
SELECT CASE WHEN IsHidden = 0 THEN 1 ELSE 0 END
FROM dbo.Places WITH (HOLDLOCK) WHERE Id = @place
  AND CONVERT(varbinary(max), Id) = CONVERT(varbinary(max), @place)
  AND CONVERT(varbinary(max), RegionId) = CONVERT(varbinary(max), @region);
'@
        $eligible = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($group in $fixture.places) {
            $id.Value = $group.placeId; $region.Value = $group.regionId
            $state = $cmd.ExecuteScalar()
            if ($null -eq $state) { throw "Missing canonical venue '$($group.placeId)' in its exact catalog region. No sample data applied." }
            if ($state -eq 1) { $null = $eligible.Add($group.placeId) }
        }

        # Identify all collisions before inserting even the first row. The historical seed used this
        # creation timestamp; the UID prefix or reserved email domain alone never proves ownership.
        $uid = $cmd.Parameters.Add('@uid', [Data.SqlDbType]::NVarChar, 128)
        $email = $cmd.Parameters.Add('@email', [Data.SqlDbType]::NVarChar, 256)
        $name = $cmd.Parameters.Add('@name', [Data.SqlDbType]::NVarChar, 150)
        $created = $cmd.Parameters.Add('@created', [Data.SqlDbType]::DateTime2)
        $created.Scale = 7
        $created.Value = [DateTime]::ParseExact('2025-01-01T00:00:00.0000167', 'yyyy-MM-ddTHH:mm:ss.fffffff', [Globalization.CultureInfo]::InvariantCulture)
        $cmd.CommandText = @'
SELECT CASE WHEN COUNT(*) = 0 THEN 0
            WHEN COUNT(*) = 1 AND MIN(CASE WHEN
                CONVERT(varbinary(max), Uid) = CONVERT(varbinary(max), @uid) AND
                CONVERT(varbinary(max), Email) = CONVERT(varbinary(max), @email) AND
                CONVERT(varbinary(max), Name) = CONVERT(varbinary(max), @name) AND
                CONVERT(varbinary(max), Role) = CONVERT(varbinary(max), N'user') AND CreatedAt = @created
                THEN 1 ELSE 0 END) = 1 THEN 1 ELSE -1 END
FROM dbo.Users WITH (UPDLOCK, HOLDLOCK) WHERE Uid = @uid OR Email = @email;
'@
        $existing = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($author in $fixture.authors) {
            $uid.Value = $author.uid; $email.Value = $author.email; $name.Value = $author.name
            $state = $cmd.ExecuteScalar()
            if ($state -eq 1) { $null = $existing.Add($author.uid) }
            elseif ($state -ne 0) { throw "Reserved sample identity collision for '$($author.uid)' (including unmarked names). No accounts adopted or changed." }
        }

        # A previously seeded installation may have had authors/reviews removed. If ANY approved
        # author survives, do not fill any gaps. Still reject non-exact review keys/orphaned owners.
        # For an exact collision leave text, rating, version and moderation alone, even if edited.
        $cmd.CommandText = @'
SELECT CASE WHEN CONVERT(varbinary(max), PlaceId) = CONVERT(varbinary(max), @place)
             AND CONVERT(varbinary(max), OwnerUid) = CONVERT(varbinary(max), @uid) THEN 1 ELSE -1 END
FROM dbo.PlaceReviews WITH (UPDLOCK, HOLDLOCK) WHERE PlaceId = @place AND OwnerUid = @uid;
'@
        foreach ($group in $fixture.places) {
            $id.Value = $group.placeId
            foreach ($row in $group.reviews) {
                $uid.Value = $row.authorUid
                $state = $cmd.ExecuteScalar()
                if ($null -ne $state -and ($state -ne 1 -or !$existing.Contains($row.authorUid))) {
                    throw "Reserved review key collision for '$($group.placeId)' / '$($row.authorUid)'. No sample data applied."
                }
            }
        }

        $authorsInserted = 0
        $reviewsInserted = 0
        if ($existing.Count -eq 0) {
            $cmd.CommandText = @'
INSERT INTO dbo.Users (Uid, Email, Name, Role, CreatedAt, UpdatedAt, IsLocked)
VALUES (@uid, @email, @name, N'user', @created, @created, 0);
'@
            foreach ($author in $fixture.authors) {
                $uid.Value = $author.uid; $email.Value = $author.email; $name.Value = $author.name
                $null = $cmd.ExecuteNonQuery()
                $authorsInserted++
            }
            $stars = $cmd.Parameters.Add('@stars', [Data.SqlDbType]::Int)
            $text = $cmd.Parameters.Add('@text', [Data.SqlDbType]::NVarChar, 2000)
            $date = $cmd.Parameters.Add('@date', [Data.SqlDbType]::DateTime2)
            $date.Scale = 7
            $cmd.CommandText = @'
INSERT INTO dbo.PlaceReviews (PlaceId, OwnerUid, Stars, [Text], UpdatedAt)
VALUES (@place, @uid, @stars, @text, @date);
'@
            foreach ($group in $fixture.places) {
                if (!$eligible.Contains($group.placeId)) { continue }
                $id.Value = $group.placeId
                foreach ($row in $group.reviews) {
                    $uid.Value = $row.authorUid; $stars.Value = $row.stars; $text.Value = $row.text
                    $date.Value = [DateTime]::ParseExact($row.date, 'yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture)
                    $null = $cmd.ExecuteNonQuery()
                    $reviewsInserted++
                }
            }
        }

        # A dry-run rollback also rolls back this marker. Never recreate removed or hidden rows on repeat runs.
        $cmd.CommandText = @'
DECLARE @r int;
EXEC @r = sys.sp_addextendedproperty @name = @marker, @value = 1,
    @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'PlaceReviews';
SELECT @r;
'@
        if ($cmd.ExecuteScalar() -ne 0) { throw 'Could not mark the sample review initialization. Roll back the transaction.' }
        [pscustomobject]@{ AuthorsInserted = $authorsInserted; ReviewsInserted = $reviewsInserted; AlreadyApplied = $false }
    } finally { $cmd.Dispose() }
}
