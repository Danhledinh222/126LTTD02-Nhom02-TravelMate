#requires -Version 5.1
[CmdletBinding()]
param(
    [string]$BudgetPath,
    [string]$CatalogPath,
    [switch]$PassThru
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (!$CatalogPath) { $CatalogPath = Join-Path (Split-Path -Parent $PSScriptRoot) 'catalog\places.json' }
if (!$BudgetPath) { $BudgetPath = Join-Path (Split-Path -Parent $PSScriptRoot) 'catalog\reference-budgets.json' }
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$catalog = ConvertFrom-Json ([IO.File]::ReadAllText((Resolve-Path -LiteralPath $CatalogPath).ProviderPath, $utf8))
$budgets = ConvertFrom-Json ([IO.File]::ReadAllText((Resolve-Path -LiteralPath $BudgetPath).ProviderPath, $utf8))
if ($budgets.schemaVersion -ne 1 -or $budgets.estimates -isnot [array]) { throw 'Expected a schemaVersion 1 estimates array.' }
$ids = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
foreach ($place in $catalog.places) { if (-not $ids.Add($place.id)) { throw "Duplicate place: $($place.id)" } }
foreach ($row in $budgets.estimates) {
    if ($row.placeId -isnot [string] -or -not $ids.Remove($row.placeId)) { throw "Unknown or duplicate budget ID: $($row.placeId)" }
    if (@($row.PSObject.Properties.Name | Where-Object { $_ -cnotin @('placeId','minVndPerPerson','maxVndPerPerson','includes') }).Count -gt 0) {
        throw "Unexpected budget field: $($row.placeId)"
    }
    # All-null is a deliberate unknown, not a zero price. Require an explicit decision for each seed ID.
    if ($null -eq $row.minVndPerPerson -and $null -eq $row.maxVndPerPerson -and $null -eq $row.includes) { continue }
    foreach ($n in @($row.minVndPerPerson, $row.maxVndPerPerson)) {
        if (($n -isnot [int] -and $n -isnot [long]) -or $n -lt 0 -or $n -gt 100000000) { throw "Invalid VND amount: $($row.placeId)" }
    }
    if ($row.minVndPerPerson -gt $row.maxVndPerPerson -or $row.includes -isnot [string] -or
        [string]::IsNullOrWhiteSpace($row.includes) -or $row.includes.Length -gt 360 -or $row.includes -cne $row.includes.Trim()) {
        throw "Invalid range or scope: $($row.placeId)"
    }
}
if ($ids.Count -gt 0) { throw "Missing budget decisions for: $($ids -join ', ')" }
if ($PassThru) { $budgets.estimates } else { Write-Host "Validated $($budgets.estimates.Count) per-place budget decisions." }
