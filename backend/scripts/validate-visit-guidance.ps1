#requires -Version 5.1
[CmdletBinding()]
param(
    [string]$GuidancePath,
    [string]$CatalogPath,
    [switch]$PassThru
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$catalogDir = Join-Path (Split-Path -Parent $PSScriptRoot) 'catalog'
if ([string]::IsNullOrWhiteSpace($CatalogPath)) { $CatalogPath = Join-Path $catalogDir 'places.json' }
if ([string]::IsNullOrWhiteSpace($GuidancePath)) { $GuidancePath = Join-Path $catalogDir 'visit-guidance.json' }

# Keep the script ASCII for Windows PowerShell 5.1; decode the Vietnamese JSON explicitly.
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$jsonOptions = @{}
if ((Get-Command ConvertFrom-Json).Parameters.ContainsKey('DateKind')) { $jsonOptions.DateKind = 'String' }
$catalog = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText((Resolve-Path -LiteralPath $CatalogPath).ProviderPath, $utf8)) @jsonOptions
$guidance = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText((Resolve-Path -LiteralPath $GuidancePath).ProviderPath, $utf8)) @jsonOptions
if ($guidance -isnot [pscustomobject] -or
    $null -eq $guidance.PSObject.Properties['schemaVersion'] -or $guidance.schemaVersion -ne 1 -or
    $null -eq $guidance.PSObject.Properties['places'] -or $guidance.places -isnot [array] -or
    @($guidance.PSObject.Properties.Name | Where-Object { $_ -cnotin @('schemaVersion', 'places') }).Count -gt 0) {
    throw 'Expected a schemaVersion 1 visit-guidance object with a places array.'
}

$ids = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
foreach ($place in $catalog.places) {
    if ($place.id -isnot [string] -or $place.id -cnotmatch '\A[a-z0-9]+(?:_[a-z0-9]+)*\z' -or -not $ids.Add($place.id)) {
        throw "Invalid or duplicate catalog ID: '$($place.id)'."
    }
}
if ($ids.Count -eq 0) { throw 'Expected at least one catalog ID.' }

$limits = [ordered]@{ suggestedVisitTime = 120; suggestedDuration = 80 }
$fields = @('placeId') + @($limits.Keys)
for ($i = 0; $i -lt $guidance.places.Length; $i++) {
    $row = $guidance.places[$i]
    if ($row -isnot [pscustomobject] -or $null -eq $row.PSObject.Properties['placeId'] -or
        @($row.PSObject.Properties.Name | Where-Object { $_ -cnotin $fields }).Count -gt 0) {
        throw "Visit-guidance row $($i + 1) has missing or unexpected fields."
    }
    if ($row.placeId -isnot [string] -or -not $ids.Remove($row.placeId)) {
        throw "Unknown or duplicate visit-guidance ID: '$($row.placeId)'."
    }
    foreach ($field in $limits.Keys) {
        $prop = $row.PSObject.Properties[$field]
        $value = if ($null -eq $prop) { $null } else { $prop.Value }
        if ($value -isnot [string] -or [string]::IsNullOrWhiteSpace($value) -or $value -cne $value.Trim() -or
            $value.Length -gt $limits[$field] -or $value -match '[\p{Cc}\p{Zl}\p{Zp}\uFFFD]') {
            throw "Visit-guidance '$($row.placeId)': '$field' must be trimmed, single-line text of at most $($limits[$field]) characters."
        }
    }
}
if ($ids.Count -gt 0) { throw "Missing visit guidance for: $($ids -join ', ')." }
if ($PassThru) { $guidance.places } else { Write-Host "[PASS] Validated visit guidance for $($guidance.places.Length) places." }
