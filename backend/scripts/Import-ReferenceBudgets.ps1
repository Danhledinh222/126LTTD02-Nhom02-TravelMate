#requires -Version 5.1
# Internal: caller has already validated the canonical sidecar, checked the SQL target and locked the place rows.
# Reuse its transaction (including dry-run rollback); this command never opens its own connection.
function Add-MissingReferenceBudgets([System.Data.SqlClient.SqlTransaction]$Transaction, [object[]]$Rows, [switch]$NewBudgetTable) {
    $cmd = $Transaction.Connection.CreateCommand()
    try {
        $cmd.Transaction = $Transaction
        $cmd.CommandText = "SELECT OBJECT_ID(N'dbo.PlaceReferenceBudgets', N'U');"
        if ($cmd.ExecuteScalar() -is [DBNull]) { throw 'Missing dbo.PlaceReferenceBudgets. Apply the current EF migrations before importing the default catalog.' }
        $cmd.CommandText = @'
SET NOCOUNT ON;
INSERT dbo.PlaceReferenceBudgets (PlaceId, MinVndPerPerson, MaxVndPerPerson, Includes)
SELECT Id, @min, @max, @includes FROM dbo.Places
WHERE Id = @id AND (@newTable = 1 OR IsAdminManaged = 0) AND NOT EXISTS (
    SELECT 1 FROM dbo.PlaceReferenceBudgets WITH (UPDLOCK, HOLDLOCK) WHERE PlaceId = @id);
SELECT @@ROWCOUNT;
'@
        $id = $cmd.Parameters.Add('@id', [Data.SqlDbType]::NVarChar, 120)
        $min = $cmd.Parameters.Add('@min', [Data.SqlDbType]::Int)
        $max = $cmd.Parameters.Add('@max', [Data.SqlDbType]::Int)
        $scope = $cmd.Parameters.Add('@includes', [Data.SqlDbType]::NVarChar, 360)
        $cmd.Parameters.Add('@newTable', [Data.SqlDbType]::Bit).Value = $NewBudgetTable.IsPresent
        $count = 0
        foreach ($row in ($Rows | Sort-Object placeId)) {
            if ($null -eq $row.minVndPerPerson) { continue }
            $id.Value = $row.placeId; $min.Value = $row.minVndPerPerson
            $max.Value = $row.maxVndPerPerson; $scope.Value = $row.includes
            $count += [int]$cmd.ExecuteScalar()
        }
        return $count
    } finally { $cmd.Dispose() }
}
