#requires -Version 5.1
[CmdletBinding()]
param(
    [string]$CatalogPath,
    [switch]$PassThru
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Use strict UTF-8 and keep this script ASCII for Windows PowerShell 5.1.
if ([string]::IsNullOrWhiteSpace($CatalogPath)) {
    $CatalogPath = Join-Path (Split-Path -Parent $PSScriptRoot) 'catalog\places.json'
}
$path = (Resolve-Path -LiteralPath $CatalogPath).ProviderPath
$json = [IO.File]::ReadAllText($path, [Text.UTF8Encoding]::new($false, $true))
# PowerShell 7.5+ otherwise converts ISO strings to DateTime while parsing JSON.
$jsonOptions = @{}
if ((Get-Command ConvertFrom-Json).Parameters.ContainsKey('DateKind')) { $jsonOptions.DateKind = 'String' }
$catalog = ConvertFrom-Json -InputObject $json @jsonOptions
if ($catalog -isnot [pscustomobject] -or @($catalog.PSObject.Properties).Count -eq 0 -or
    $null -eq $catalog.PSObject.Properties['schemaVersion'] -or
    $catalog.PSObject.Properties['schemaVersion'].Value -ne 1 -or
    $null -eq $catalog.PSObject.Properties['places'] -or
    $catalog.PSObject.Properties['places'].Value -isnot [array] -or @($catalog.places).Count -eq 0) {
    throw 'Expected a schemaVersion 1 object with a non-empty places array.'
}

$textLengths = [ordered]@{
    id = 120; name = 200; description = 4000; category = 64; regionId = 100; regionName = 200
    countryCode = 8; sourceUrl = 500; verifiedOn = 10
    imageUrl = 500; imageSourceUrl = 500; imageCredit = 300; imageLicense = 200
}
$imageFields = @('imageUrl', 'imageSourceUrl', 'imageCredit', 'imageLicense')
$fields = @($textLengths.Keys) + @('latitude', 'longitude')
$categories = @('beach', 'nature', 'food', 'culture')
$regions = @{
    ha_noi = @("H$([char]0xE0) N$([char]0x1ED9)i", 20.5, 21.4, 105.2, 106.1)
    da_nang = @("$([char]0x110)$([char]0xE0) N$([char]0x1EB5)ng", 15.8, 16.3, 107.8, 108.5)
    can_tho = @("C$([char]0x1EA7)n Th$([char]0x1A1)", 9.8, 10.3, 105.4, 106.0)
}
$ids = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)

function Get-HttpsUri([string]$Value) {
    $uri = $null
    if (-not [Uri]::TryCreate($Value, [UriKind]::Absolute, [ref]$uri) -or
        $uri.Scheme -ne 'https' -or $uri.HostNameType -ne [UriHostNameType]::Dns -or
        $uri.UserInfo -or -not $uri.IsDefaultPort -or $Value -match '\s') {
        throw "Expected an HTTPS URL without credentials or a custom port: '$Value'."
    }
    return $uri
}

for ($i = 0; $i -lt $catalog.places.Length; $i++) {
    $place = $catalog.places[$i]
    try {
        if ($place -isnot [pscustomobject]) { throw 'Expected a JSON object.' }
        foreach ($prop in $place.PSObject.Properties) {
            if ($prop.Name -cnotin $fields) { throw "Unknown field '$($prop.Name)'." }
        }
        foreach ($field in $fields) {
            if ($null -eq $place.PSObject.Properties[$field]) { throw "Missing field '$field'." }
        }
        foreach ($field in $textLengths.Keys) {
            $value = $place.$field
            if ($null -eq $value -and $field -in $imageFields) { continue }
            if ($value -isnot [string] -or [string]::IsNullOrWhiteSpace($value) -or
                $value -cne $value.Trim() -or $value.Length -gt $textLengths[$field]) {
                throw "'$field' must be trimmed, nonblank text of at most $($textLengths[$field]) characters."
            }
        }
        if ($place.id -cnotmatch '\A[a-z0-9]+(?:_[a-z0-9]+)*\z' -or -not $ids.Add($place.id)) {
            throw "Invalid or duplicate snake_case ID '$($place.id)'."
        }
        if ($place.category -cnotin $categories) { throw "Unknown category '$($place.category)'." }
        if ($place.countryCode -cne 'VN' -or $place.regionId -cnotin $regions.Keys) {
            throw 'Expected countryCode VN and a Wave 1 region ID.'
        }
        $region = $regions[$place.regionId]
        if (-not [string]::Equals($place.regionName, $region[0], [StringComparison]::Ordinal)) {
            throw "Wrong regionName for '$($place.regionId)'."
        }
        foreach ($axis in @('latitude', 'longitude')) {
            $value = $place.$axis
            if (($value -isnot [double] -and $value -isnot [int] -and $value -isnot [long] -and $value -isnot [decimal]) -or
                [double]::IsNaN($value) -or [double]::IsInfinity($value)) { throw "'$axis' must be a finite JSON number." }
        }
        if ($place.latitude -lt $region[1] -or $place.latitude -gt $region[2] -or
            $place.longitude -lt $region[3] -or $place.longitude -gt $region[4]) {
            throw "Coordinates fall outside the Wave 1 bounds for '$($place.regionId)'."
        }
        $null = Get-HttpsUri $place.sourceUrl
        $date = [DateTime]::ParseExact($place.verifiedOn, 'yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture)
        if ($date -gt [DateTime]::UtcNow.Date) { throw 'verifiedOn cannot be a future UTC date.' }

        $imageCount = @($imageFields | Where-Object { $null -ne $place.$_ }).Count
        if ($imageCount -notin @(0, 4)) { throw 'Image metadata must be all populated or all null.' }
        if ($imageCount -eq 4) {
            $asset = Get-HttpsUri $place.imageUrl
            $file = Get-HttpsUri $place.imageSourceUrl
            if ($asset.Host -ne 'upload.wikimedia.org' -or $asset.AbsolutePath -cnotmatch '^/wikipedia/commons/[^/]+/[^/]+/[^/]+$' -or
                $file.Host -ne 'commons.wikimedia.org' -or $file.AbsolutePath -cnotlike '/wiki/File:?*') {
                throw 'Expected an original Commons asset and its Commons File: page.'
            }
            $assetName = [Uri]::UnescapeDataString($asset.Segments[-1])
            $fileName = [Uri]::UnescapeDataString($file.AbsolutePath.Substring('/wiki/File:'.Length))
            if (-not [string]::Equals($assetName, $fileName, [StringComparison]::Ordinal)) {
                throw 'The Commons asset and File: page reference different files.'
            }
            if ($place.imageLicense -cnotmatch '\A(?:CC BY(?:-SA)? [1-4]\.0|CC0|Public domain)\z') {
                throw 'Unexpected Commons license label; review its reuse terms before extending the allowlist.'
            }
        }
    } catch {
        throw "Catalog row $($i + 1): $($_.Exception.Message)"
    }
}

$summary = ($catalog.places | Group-Object regionId | ForEach-Object { "$($_.Name)=$($_.Count)" }) -join ', '
Write-Host "[PASS] Validated $($catalog.places.Length) places ($summary)."
if ($PassThru) { $catalog.places }
