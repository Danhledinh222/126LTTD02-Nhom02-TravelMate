#requires -Version 5.1
# Parse a smoke API response. A place detail/write response's top-level version is an
# opaque JSON string: never reformat it as a date before sending it back to the API.
param([Parameter(Mandatory)][string]$Json)

if ((Get-Command ConvertFrom-Json).Parameters.ContainsKey('DateKind')) {
    return (ConvertFrom-Json -InputObject $Json -DateKind String)
}

$result = ConvertFrom-Json -InputObject $Json
# Windows PowerShell 5.1 already preserves ISO strings. PowerShell 7.0-7.4 does
# not, and has no -DateKind. Recover the original string from the JSON document.
if ($result -is [pscustomobject] -and $null -ne $result.PSObject.Properties['version'] -and $result.version -is [datetime]) {
    $document = [System.Text.Json.JsonDocument]::Parse($Json)
    try { $result.version = $document.RootElement.GetProperty('version').GetString() }
    finally { $document.Dispose() }
}
return $result
