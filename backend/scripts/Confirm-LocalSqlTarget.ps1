# Dot-source in SQL importers. Use the actual open session, not SqlConnection.DataSource
# (which is just the supplied client-side name). Share the predicate with EF bootstrap.
function Confirm-LocalSqlTarget([Data.SqlClient.SqlConnection]$Connection, [string]$Database) {
    $command = $Connection.CreateCommand()
    try {
        $command.CommandText = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'confirm-local-sql-target.sql'))
        $null = $command.Parameters.Add('@database', [Data.SqlDbType]::NVarChar, 128)
        $command.Parameters['@database'].Value = $Database
        $null = $command.Parameters.Add('@machine', [Data.SqlDbType]::NVarChar, 128)
        $command.Parameters['@machine'].Value = [Environment]::MachineName
        if ($command.ExecuteScalar() -ne 1) {
            throw 'Refusing SQL connection: the session did not confirm Windows authentication and the expected database on the default SQL Server instance of this computer.'
        }
    } finally { $command.Dispose() }
}
