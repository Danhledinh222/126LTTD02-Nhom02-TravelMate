#requires -Version 5.1
[CmdletBinding()]
param(
    [string]$CatalogPath,
    [switch]$PassThru,
    [switch]$RequireImportReady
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
    imageOriginalUrl = 500
}
$imageFields = @('imageUrl', 'imageSourceUrl', 'imageCredit', 'imageLicense')
$optionalImageFields = @($imageFields) + @('imageOriginalUrl')
$requiredFields = @($textLengths.Keys | Where-Object { $_ -cne 'imageOriginalUrl' }) + @('latitude', 'longitude')
$fields = @($textLengths.Keys) + @('latitude', 'longitude')
$cloudinaryCatalogPattern = '\Ahttps://res\.cloudinary\.com/kcjavcwx/image/upload/v[1-9][0-9]*/travelmate/catalog/[a-z0-9]+(?:_[a-z0-9]+)*-[0-9a-f]{64}\.jpg\z'
$categories = @('beach', 'nature', 'food', 'culture')
$regions = @{
    ha_noi = @("H$([char]0xE0) N$([char]0x1ED9)i", 20.5, 21.4, 105.2, 106.1)
    da_nang = @("$([char]0x110)$([char]0xE0) N$([char]0x1EB5)ng", 15.8, 16.3, 107.8, 108.5)
    can_tho = @("C$([char]0x1EA7)n Th$([char]0x1A1)", 9.8, 10.3, 105.4, 106.0)
    hoi_an = @("H$([char]0x1ED9)i An", 15.81, 16.02, 108.21, 108.57)
    da_lat = @("$([char]0x110)$([char]0xE0) L$([char]0x1EA1)t", 11.67, 12.11, 108.21, 108.58)
    nha_trang = @('Nha Trang', 12.04, 12.59, 108.90, 109.32)
    phu_quoc = @("Ph$([char]0xFA) Qu$([char]0x1ED1)c", 9.88, 10.47, 103.80, 104.12)
    sa_pa = @('Sa Pa', 22.22, 22.42, 103.70, 103.94)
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
        foreach ($field in $requiredFields) {
            if ($null -eq $place.PSObject.Properties[$field]) { throw "Missing field '$field'." }
        }
        foreach ($field in $textLengths.Keys) {
            $prop = $place.PSObject.Properties[$field]
            $value = if ($null -eq $prop) { $null } else { $prop.Value }
            if ($null -eq $value -and $field -in $optionalImageFields) { continue }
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
            throw 'Expected countryCode VN and a supported catalog region ID.'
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
            throw "Coordinates fall outside the destination bounds for '$($place.regionId)'."
        }
        $null = Get-HttpsUri $place.sourceUrl
        $date = [DateTime]::ParseExact($place.verifiedOn, 'yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture)
        if ($date -gt [DateTime]::UtcNow.Date) { throw 'verifiedOn cannot be a future UTC date.' }

        $imageOriginalProp = $place.PSObject.Properties['imageOriginalUrl']
        $imageOriginalUrl = if ($null -eq $imageOriginalProp) { $null } else { $imageOriginalProp.Value }
        $imageCount = @($imageFields | Where-Object { $null -ne $place.$_ }).Count
        # Private attachment: there is no public source page or original URL. Only the
        # exact pinned contributor tuple can omit those links on a published row.
        if ($place.id -ceq 'banh_xeo_7_toi' -and $null -ne $place.imageUrl) {
            if (-not (& (Join-Path $PSScriptRoot 'Test-VenuePhotoProvenance.ps1') -Place $place)) {
                throw 'Contributor photo does not match the scoped review manifest.'
            }
            continue
        }
        if ($imageCount -notin @(0, 4)) { throw 'Image metadata must be all populated or all null.' }
        if ($imageCount -eq 0 -and $null -ne $imageOriginalUrl) {
            throw 'imageOriginalUrl must be null or omitted when image metadata is null.'
        }
        if ($imageCount -eq 4) {
            $commonsUrl = $place.imageUrl
            if ($null -ne $imageOriginalUrl) {
                $null = Get-HttpsUri $place.imageUrl
                if ($place.imageUrl -cnotmatch $cloudinaryCatalogPattern -or
                    $place.imageUrl -cnotmatch ('/travelmate/catalog/' + [regex]::Escape($place.id) + '-[0-9a-f]{64}\.jpg\z')) {
                    throw 'Expected a versioned Cloudinary catalog URL with the same place ID when imageOriginalUrl is set.'
                }
                $commonsUrl = $imageOriginalUrl
            } elseif ($RequireImportReady) {
                throw 'Staged Commons photo cannot be imported as photo-ready; publish approved assets and verify CDN delivery first.'
            }
            $asset = Get-HttpsUri $commonsUrl
            $file = Get-HttpsUri $place.imageSourceUrl
            if ($null -ne $imageOriginalUrl -and $asset.Host -ne 'upload.wikimedia.org') {
                # No raw third-party delivery URL, general host exception, or caller-supplied allowlist.
                # Match the specific venue ID, original, source page, attribution and reviewed JPEG hash.
                if (-not (& (Join-Path $PSScriptRoot 'Test-VenuePhotoProvenance.ps1') -Place $place)) {
                    throw 'Unexpected non-Commons provenance or delivery hash for this place.'
                }
            } else {
                if ($asset.Host -ne 'upload.wikimedia.org' -or $asset.AbsolutePath -cnotmatch '^/wikipedia/commons/[^/]+/[^/]+/[^/]+$' -or
                    $asset.Query -or $asset.Fragment -or
                    $file.Host -ne 'commons.wikimedia.org' -or $file.AbsolutePath -cnotlike '/wiki/File:?*' -or
                    $file.Query -or $file.Fragment) {
                    throw 'Expected an original Commons asset and its Commons File: page.'
                }
                $assetName = [Uri]::UnescapeDataString($asset.Segments[-1])
                $fileName = [Uri]::UnescapeDataString($file.AbsolutePath.Substring('/wiki/File:'.Length))
                if (-not [string]::Equals($assetName, $fileName, [StringComparison]::Ordinal)) {
                    throw 'The Commons asset and File: page reference different files.'
                }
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
